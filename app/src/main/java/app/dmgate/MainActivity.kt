package app.dmgate

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var plan: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Watchdog.schedule(this)
        val pad = (24 * resources.displayMetrics.density).toInt()
        status = TextView(this).apply { textSize = 20f }
        plan = TextView(this).apply { textSize = 16f; setPadding(0, pad / 2, 0, pad / 2) }
        val steps = TextView(this).apply {
            text = """
                Instagram: reels are closed, except one a friend sent you in a DM.
                TikTok: only messages and videos friends send you.

                Each app has a daily allowance for the blocked stuff that shrinks every week.
                Opening it shows a 10-second pause first; you can close it or continue.

                Setup:
                1. Allow notifications, so you hear if the gate is turned off.
                2. Turn on DM Gate in Accessibility settings.
                   Android 13+ may say "Restricted setting": open App info for DM Gate,
                   tap ⋮ then "Allow restricted settings", and try again.
            """.trimIndent()
        }
        val notifications = Button(this).apply {
            text = "Allow notifications"
            setOnClickListener {
                if (Build.VERSION.SDK_INT >= 33) {
                    requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
                }
            }
        }
        val accessibility = Button(this).apply {
            text = "Open Accessibility settings"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(status)
            addView(plan)
            addView(steps)
            addView(notifications)
            addView(accessibility)
        })
    }

    override fun onResume() {
        super.onResume()
        val on = Watchdog.isEnabled(this)
        if (on) Watchdog.clearAlert(this)
        status.text = when {
            !on -> "Gate is OFF"
            BuildConfig.LEARN_MODE -> "Gate is ON (learn build: logging only, nothing blocked)"
            else -> "Gate is ON"
        }
        plan.text = Budget.loadRules(this).mapNotNull { (name, rules) ->
            val taper = rules.taper ?: return@mapNotNull null
            val pkg = rules.packageName
            val usedMin = Budget.usedMs(this, pkg) / 60_000
            "$name: week ${Budget.week(this, pkg)} of ${taper.weeks}, " +
                "${Budget.allowanceMinutes(this, pkg, taper)} min/day, $usedMin min used today"
        }.joinToString("\n")
    }
}
