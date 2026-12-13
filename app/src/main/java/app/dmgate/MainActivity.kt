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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Watchdog.schedule(this)
        val pad = (24 * resources.displayMetrics.density).toInt()
        status = TextView(this).apply { textSize = 20f }
        val steps = TextView(this).apply {
            text = """
                Instagram works normally, except reels: any reel is closed right away,
                unless a friend sent it to you in a DM (that one reel only, no swiping on).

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
    }
}
