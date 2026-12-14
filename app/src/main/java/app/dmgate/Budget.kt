package app.dmgate

import android.content.Context
import java.time.LocalDate

/** Per-app taper progress on the phone: when the plan started and how much of today is used. */
object Budget {
    private fun prefs(c: Context) = c.getSharedPreferences("budget", Context.MODE_PRIVATE)
    private fun today() = LocalDate.now().toEpochDay()

    /** The plan starts the first time it is asked for, i.e. the first time the gate runs with it. */
    fun startDay(c: Context, pkg: String): Long {
        val p = prefs(c)
        val key = "start_$pkg"
        if (!p.contains(key)) p.edit().putLong(key, today()).apply()
        return p.getLong(key, today())
    }

    fun usedMs(c: Context, pkg: String): Long {
        val p = prefs(c)
        return if (p.getLong("day_$pkg", -1) == today()) p.getLong("used_$pkg", 0) else 0
    }

    fun addUsed(c: Context, pkg: String, ms: Long) {
        prefs(c).edit().putLong("day_$pkg", today()).putLong("used_$pkg", usedMs(c, pkg) + ms).apply()
    }

    fun week(c: Context, pkg: String): Int = Taper.week(startDay(c, pkg), today()) + 1

    fun allowanceMinutes(c: Context, pkg: String, plan: TaperPlan) =
        Taper.allowanceMinutes(plan, startDay(c, pkg), today())

    fun remainingMs(c: Context, pkg: String, plan: TaperPlan): Long =
        (allowanceMinutes(c, pkg, plan) * 60_000L - usedMs(c, pkg)).coerceAtLeast(0)

    /** Every app's rules, keyed by file name ("instagram", "tiktok"). */
    fun loadRules(c: Context): Map<String, Rules> = c.assets.list("rules").orEmpty().associate { file ->
        file.removeSuffix(".json") to Rules.parse(c.assets.open("rules/$file").bufferedReader().use { it.readText() })
    }
}
