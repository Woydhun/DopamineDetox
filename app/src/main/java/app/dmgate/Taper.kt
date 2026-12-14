package app.dmgate

/**
 * A daily time allowance for the blocked content that shrinks every week until it is gone.
 * Gradual reduction rather than quitting at once: in studies, people who cut down kept to it and
 * felt better more often than people told to stop completely.
 */
data class TaperPlan(val startMinutes: Int, val weeks: Int) {
    init {
        require(startMinutes >= 0) { "startMinutes must be >= 0" }
        require(weeks >= 1) { "weeks must be >= 1" }
    }
}

object Taper {
    /** 0-based week of the plan; days before the start count as week 0. */
    fun week(startDay: Long, today: Long): Int = ((today - startDay).coerceAtLeast(0) / 7).toInt()

    /** Week 1 gets the full allowance, each later week a step less, and 0 from week `weeks + 1` on. */
    fun allowanceMinutes(plan: TaperPlan, startDay: Long, today: Long): Int {
        val week = week(startDay, today)
        return (plan.startMinutes - plan.startMinutes * week / plan.weeks).coerceAtLeast(0)
    }
}
