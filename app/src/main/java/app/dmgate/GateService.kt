package app.dmgate

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class GateService : AccessibilityService() {

    private lateinit var rules: Rules
    private val handler = Handler(Looper.getMainLooper())
    private val check = Runnable { pending = false; evaluate() }
    private var pending = false

    private var reelKey: String? = null
    private var blockStreak = 0
    private var blocksInRow = 0
    private var lastBlockAt = 0L
    private var lastSummary = ""
    private var lastRefreshAt = -REFRESH_WINDOW_MS
    private var lastFeedActionAt = 0L

    override fun onServiceConnected() {
        rules = Rules.parse(assets.open("rules.json").bufferedReader().use { it.readText() })
        Watchdog.schedule(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!::rules.isInitialized) return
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
        Watchdog.alertOff(this)
        return super.onUnbind(intent)
    }

    private fun evaluate() {
        val root = rootInActiveWindow ?: return
        if (root.packageName != rules.packageName) {
            reelKey = null; blockStreak = 0; lastSummary = ""
            return
        }
        val probe = LiveProbe(root)
        val verdict = ScreenClassifier.classify(probe, rules)

        if (BuildConfig.LEARN_MODE) {
            Log.i(TAG, "${verdict.decision} rule=${verdict.rule?.name} ids=${probe.allIds()}")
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

    private fun act(verdict: Verdict, root: AccessibilityNodeInfo) {
        if (verdict.decision != Decision.BLOCK) {
            blockStreak = 0
            // The last block worked (we left the reel), so a new reel starts again at the gentlest action.
            blocksInRow = 0
        }
        when (verdict.decision) {
            Decision.ALLOW -> reelKey = null
            Decision.REFRESH -> { reelKey = null; handleFeedReel(verdict.rule!!, root) }
            Decision.ONE_REEL -> {
                val key = verdict.reelKey!!
                when (reelKey) {
                    null -> reelKey = key
                    key -> Unit
                    else -> block("swiped to another reel", root)
                }
            }
            Decision.BLOCK -> {
                // Screens are half-built mid-transition; act only if two checks in a row say BLOCK.
                if (++blockStreak >= 2) block("screen not allowed: ${verdict.rule?.name ?: "unknown"}", root)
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
        val action = when (blocksInRow++) {
            0 -> if (tapEscapeTab(root)) "tapped Home tab" else "Back".also { performGlobalAction(GLOBAL_ACTION_BACK) }
            1 -> "opened inbox".also { openInbox() }
            else -> "went home".also { performGlobalAction(GLOBAL_ACTION_HOME) }
        }
        Log.i(TAG, "block #${blocksInRow - 1} ($action): $why")
        schedule(RECHECK_MS)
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
        val id = rules.escapeTabId ?: return false
        var node = root.findAccessibilityNodeInfosByViewId("${rules.packageName}:id/$id")
            .firstOrNull { it.isVisibleToUser }
        while (node != null && !node.isClickable) node = node.parent
        return node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    private fun openInbox() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(rules.inboxUrl))
            .setPackage(rules.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(intent) }.onFailure { performGlobalAction(GLOBAL_ACTION_HOME) }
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
    }
}
