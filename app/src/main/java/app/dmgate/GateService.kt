package app.dmgate

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class GateService : AccessibilityService() {

    /** One rule set per app (one JSON file each in assets/rules), keyed by package name. */
    private lateinit var allRules: Map<String, Rules>
    /** The rule set of the app currently on screen. */
    private lateinit var rules: Rules
    private val handler = Handler(Looper.getMainLooper())
    private val check = Runnable { pending = false; evaluate() }
    private var pending = false

    private var reelKey: String? = null
    /** Name of the last allowed screen's rule, for ONE_REEL rules with `onlyAfter`. */
    private var lastScreenRule: String? = null
    private var blockStreak = 0
    private var blocksInRow = 0
    private var lastBlockAt = 0L
    private var lastSummary = ""
    private var lastRefreshAt = -REFRESH_WINDOW_MS
    private var lastFeedActionAt = 0L

    // Taper: after the pause screen's "Continue", blocked content is allowed while today's time lasts.
    private var sessionPkg: String? = null
    private var lastSpendAt = 0L
    private var lastUsedUpToastAt = -USED_UP_TOAST_GAP_MS
    private var pause: View? = null

    override fun onServiceConnected() {
        allRules = Budget.loadRules(this).values.associateBy { it.packageName }
        // Each app's taper starts counting weeks from the first time the gate runs with it.
        allRules.values.filter { it.taper != null }.forEach { Budget.startDay(this, it.packageName) }
        Watchdog.schedule(this)
    }

    /** Last activity/dialog class each app reported; more stable than TikTok's scrambled view IDs. */
    private val windowClass = HashMap<String, String>()

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!::allRules.isInitialized) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString()
            val cls = event.className?.toString()
            if (pkg != null && cls != null) windowClass[pkg] = cls
        }
        schedule(THROTTLE_MS)
    }

    override fun onInterrupt() = Unit

    /**
     * Throttle, not debounce: a playing video fires content events nonstop, and a debounce that
     * restarts on every event would never run while a reel plays.
     */
    private fun schedule(delayMs: Long) {
        if (pending) return
        pending = true
        handler.postDelayed(check, delayMs)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        hidePause()
        Watchdog.alertOff(this)
        return super.onUnbind(intent)
    }

    private fun evaluate() {
        val root = rootInActiveWindow ?: return
        val app = allRules[root.packageName?.toString()]
        if (app == null || !::rules.isInitialized || app !== rules) {
            // Left a watched app or switched to another one: start fresh.
            reelKey = null; blockStreak = 0; blocksInRow = 0; lastSummary = ""; lastScreenRule = null
            if (app == null) hidePause() // don't leave the pause screen over the home screen
        }
        rules = app ?: return
        val probe = LiveProbe(root)
        val verdict = ScreenClassifier.classify(probe, rules)

        if (BuildConfig.LEARN_MODE) {
            Log.i(
                TAG,
                "${rules.packageName} ${verdict.decision} rule=${verdict.rule?.name} " +
                    "class=${windowClass[rules.packageName]} selected=${selectedLabels(root)} ids=${probe.allIds()}",
            )
            return
        }
        act(verdict, root)

        // Logged after acting: listing every view walks the whole screen, which is slow on reels.
        val summary = "${verdict.decision} ${verdict.rule?.name ?: "unknown"}"
        if (summary != lastSummary) {
            // IDs only, never on-screen text: the log must not hold message contents or usernames.
            Log.i(TAG, "$summary ids=${probe.allIds()}")
            lastSummary = summary
        }
    }

    /**
     * Looks up exact IDs with one query each instead of walking the whole screen (hundreds of
     * cross-process calls on a reel). Only `*` patterns and logging fall back to the full walk.
     */
    private inner class LiveProbe(private val root: AccessibilityNodeInfo) : ScreenProbe {
        private val found = HashMap<String, AccessibilityNodeInfo?>()
        private var walked: List<Seen>? = null

        private fun find(id: String) = found.getOrPut(id) {
            root.findAccessibilityNodeInfosByViewId("${rules.packageName}:id/$id").firstOrNull { it.isVisibleToUser }
        }

        private fun walk() = walked ?: collect(root).also { walked = it }

        override fun has(pattern: String) =
            if (pattern.endsWith("*")) SeenProbe(walk()).has(pattern) else find(pattern) != null

        override fun text(pattern: String) =
            if (pattern.endsWith("*")) SeenProbe(walk()).text(pattern)
            else find(pattern)?.let { (it.text ?: it.contentDescription)?.toString() }

        fun allIds() = walk().map { it.id }.distinct().sorted()
    }

    private fun act(classified: Verdict, root: AccessibilityNodeInfo) {
        val verdict = ScreenClassifier.applyOnlyAfter(classified, reelKey, lastScreenRule)
        if (verdict.decision != Decision.BLOCK) {
            blockStreak = 0
            // The last block worked (we left the reel), so a new reel starts again at the gentlest action.
            blocksInRow = 0
        }
        when (verdict.decision) {
            Decision.ALLOW -> { reelKey = null; lastScreenRule = verdict.rule?.name }
            Decision.REFRESH -> {
                reelKey = null; lastScreenRule = verdict.rule?.name
                if (!spend()) handleFeedReel(verdict.rule!!, root)
            }
            Decision.ONE_REEL -> {
                val key = verdict.reelKey!!
                when (reelKey) {
                    null -> reelKey = key
                    key -> Unit
                    else -> if (verdict.rule?.allowSwipe == true || spend()) reelKey = key else block("swiped to another reel", root)
                }
            }
            Decision.BLOCK -> {
                if (spend()) { blockStreak = 0; return }
                // Screens are half-built mid-transition; act only if two checks in a row say BLOCK.
                if (++blockStreak >= (verdict.rule?.confirmChecks ?: rules.confirmChecks)) block("screen not allowed: ${verdict.rule?.name ?: "unknown"}", root)
                else schedule(RECHECK_MS)
            }
        }
    }

    /**
     * First try: tap the Home tab if this screen has one (the Reels tab), else Back (a reel opened
     * from a post, profile or Explore). Still blocked right after: open the DM inbox. Then leave Instagram.
     */
    private fun block(why: String, root: AccessibilityNodeInfo) {
        val now = SystemClock.uptimeMillis()
        if (now - lastBlockAt > ESCALATE_WINDOW_MS) blocksInRow = 0
        lastBlockAt = now
        blockStreak = 0
        reelKey = null
        lastScreenRule = null
        val action = when (blocksInRow++) {
            0 -> if (tapEscapeTab(root)) "tapped tab" else "Back".also { performGlobalAction(GLOBAL_ACTION_BACK) }
            1 -> "opened inbox".also { openInbox() }
            else -> "went home".also { performGlobalAction(GLOBAL_ACTION_HOME) }
        }
        Log.i(TAG, "block #${blocksInRow - 1} ($action): $why")
        schedule(RECHECK_MS)
        offerPause()
    }

    /**
     * In a session started from the pause screen, with time left today: count the time and let the
     * content stay. Ticks every second so time keeps counting while a video just plays.
     */
    private fun spend(): Boolean {
        val plan = rules.taper ?: return false
        val pkg = rules.packageName
        val now = SystemClock.uptimeMillis()
        if (sessionPkg != pkg || now - lastSpendAt > SESSION_GAP_MS) {
            sessionPkg = null
            return false
        }
        Budget.addUsed(this, pkg, (now - lastSpendAt).coerceAtMost(MAX_SPEND_TICK_MS))
        lastSpendAt = now
        if (Budget.remainingMs(this, pkg, plan) <= 0) {
            sessionPkg = null
            toastUsedUp()
            return false
        }
        schedule(SPEND_TICK_MS)
        return true
    }

    /** After a block: if there is time left today, offer it, behind a pause (one sec style friction). */
    private fun offerPause() {
        val plan = rules.taper ?: return
        val pkg = rules.packageName
        val left = Budget.remainingMs(this, pkg, plan)
        if (left <= 0) return toastUsedUp()
        if (pause == null) showPause(pkg, left, Budget.week(this, pkg), plan.weeks)
    }

    private fun toastUsedUp() {
        val now = SystemClock.uptimeMillis()
        if (now - lastUsedUpToastAt < USED_UP_TOAST_GAP_MS) return
        lastUsedUpToastAt = now
        Toast.makeText(this, "Today's time is used up. See you tomorrow.", Toast.LENGTH_LONG).show()
    }

    private fun showPause(pkg: String, leftMs: Long, week: Int, weeks: Int) {
        val minutesLeft = (leftMs + 59_999) / 60_000
        val pad = (24 * resources.displayMetrics.density).toInt()
        val continueButton = Button(this).apply { isEnabled = false }
        val view = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(Color.BLACK)
            addView(TextView(this@GateService).apply {
                text = "Pause.\n\nDo you really want this right now?\n\n" +
                    "$minutesLeft min left today · week $week of $weeks"
                setTextColor(Color.WHITE)
                textSize = 20f
                gravity = Gravity.CENTER
            })
            addView(Button(this@GateService).apply {
                text = "Close"
                setOnClickListener { hidePause() }
            })
            addView(continueButton)
        }
        // Not focusable: the app below stays the active window, so leaving it still hides the pause.
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.OPAQUE,
        )
        getSystemService(WindowManager::class.java).addView(view, lp)
        pause = view

        var seconds = PAUSE_SECONDS
        val countdown = object : Runnable {
            override fun run() {
                if (pause !== view) return
                if (seconds > 0) {
                    continueButton.text = "Continue in ${seconds--} s"
                    handler.postDelayed(this, 1000)
                } else {
                    continueButton.text = "Continue"
                    continueButton.isEnabled = true
                }
            }
        }
        countdown.run()
        continueButton.setOnClickListener {
            sessionPkg = pkg
            lastSpendAt = SystemClock.uptimeMillis()
            hidePause()
            Toast.makeText(this, "$minutesLeft min left today. Open it again.", Toast.LENGTH_LONG).show()
        }
    }

    private fun hidePause() {
        pause?.let { getSystemService(WindowManager::class.java).removeView(it) }
        pause = null
    }

    /**
     * A reel autoplaying in the feed: tap Home (scrolls to the top / refreshes). If a reel is still
     * there soon after a refresh (say the top post is one), scroll past it instead of refreshing again.
     */
    private fun handleFeedReel(rule: ScreenRule, root: AccessibilityNodeInfo) {
        val video = root.findAccessibilityNodeInfosByViewId("${rules.packageName}:id/${rule.measureId}")
            .filter { it.isVisibleToUser }
            .maxByOrNull { node -> Rect().also(node::getBoundsInScreen).height() }
            ?: return
        val height = Rect().also(video::getBoundsInScreen).height()
        // A reel just peeking in at the screen edge isn't being watched yet.
        if (height < resources.displayMetrics.heightPixels * FEED_REEL_MIN_FRACTION) return
        val now = SystemClock.uptimeMillis()
        if (now - lastFeedActionAt < FEED_ACTION_COOLDOWN_MS) {
            schedule(FEED_ACTION_COOLDOWN_MS) // let the last tap or scroll land, then look again
            return
        }
        lastFeedActionAt = now
        val action = when {
            now - lastRefreshAt > REFRESH_WINDOW_MS && tapEscapeTab(root) -> "refreshed feed".also { lastRefreshAt = now }
            scrollPast(video) -> "scrolled past"
            else -> "no action worked"
        }
        Log.i(TAG, "feed reel (${rule.name}): $action")
        schedule(FEED_ACTION_COOLDOWN_MS)
    }

    private fun scrollPast(node: AccessibilityNodeInfo): Boolean {
        var list: AccessibilityNodeInfo? = node
        while (list != null && !list.isScrollable) list = list.parent
        return list?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) == true
    }

    private fun tapEscapeTab(root: AccessibilityNodeInfo): Boolean {
        val byId = rules.escapeTabId?.let { id ->
            root.findAccessibilityNodeInfosByViewId("${rules.packageName}:id/$id")
        }.orEmpty()
        val byText = rules.escapeTabTexts.flatMap { root.findAccessibilityNodeInfosByText(it) }
        var node = (byId + byText).firstOrNull { it.isVisibleToUser }
        while (node != null && !node.isClickable) node = node.parent
        return node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    private fun openInbox() {
        val url = rules.inboxUrl ?: return run { performGlobalAction(GLOBAL_ACTION_HOME) }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .setPackage(rules.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(intent) }.onFailure { performGlobalAction(GLOBAL_ACTION_HOME) }
    }

    /** Labels of selected views, e.g. the active bottom tab. Learn build only. */
    private fun selectedLabels(root: AccessibilityNodeInfo): List<String> {
        val out = ArrayList<String>()
        val stack = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        var visited = 0
        while (stack.isNotEmpty() && visited++ < MAX_NODES) {
            val node = stack.removeLast()
            if (node.isSelected && node.isVisibleToUser) {
                (node.contentDescription ?: node.text)?.toString()?.let { out.add("${node.viewIdResourceName?.substringAfter(":id/")}=$it") }
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let(stack::add)
        }
        return out
    }

    private fun collect(root: AccessibilityNodeInfo): List<Seen> {
        val out = ArrayList<Seen>()
        val stack = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        var visited = 0
        while (stack.isNotEmpty() && visited++ < MAX_NODES) {
            val node = stack.removeLast()
            val id = node.viewIdResourceName
            if (id != null && node.isVisibleToUser) {
                val text = (node.text ?: node.contentDescription)?.toString()
                out.add(Seen(id.substringAfter(":id/"), text))
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let(stack::add)
        }
        return out
    }

    companion object {
        private const val TAG = "GateService"
        private const val THROTTLE_MS = 100L
        private const val RECHECK_MS = 100L
        private const val FEED_REEL_MIN_FRACTION = 0.35
        private const val FEED_ACTION_COOLDOWN_MS = 700L
        private const val REFRESH_WINDOW_MS = 4000L
        private const val ESCALATE_WINDOW_MS = 2000L
        private const val MAX_NODES = 3000
        /** one sec's delay length, from the PNAS 2023 study. */
        private const val PAUSE_SECONDS = 10
        private const val SPEND_TICK_MS = 1000L
        private const val MAX_SPEND_TICK_MS = 2000L
        /** Away from blocked content this long ends the session; coming back shows the pause again. */
        private const val SESSION_GAP_MS = 120_000L
        private const val USED_UP_TOAST_GAP_MS = 60_000L
    }
}
