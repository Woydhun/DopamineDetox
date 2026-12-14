package app.dmgate

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TaperTest {

    private val plan = TaperPlan(startMinutes = 120, weeks = 12)
    private val start = 20_000L

    private fun minutesOnDay(day: Int) = Taper.allowanceMinutes(plan, start, start + day)

    @Test fun firstWeekGetsFullAllowance() {
        assertEquals(120, minutesOnDay(0))
        assertEquals(120, minutesOnDay(6))
    }

    @Test fun dropsTenMinutesEachWeek() {
        assertEquals(110, minutesOnDay(7))
        assertEquals(60, minutesOnDay(6 * 7))
        assertEquals(10, minutesOnDay(11 * 7))
    }

    @Test fun zeroAfterThePlanEnds() {
        assertEquals(0, minutesOnDay(12 * 7))
        assertEquals(0, minutesOnDay(400))
    }

    @Test fun clockSetBackCountsAsWeekOne() = assertEquals(120, minutesOnDay(-30))

    @Test fun invalidPlansAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { TaperPlan(120, 0) }
        assertThrows(IllegalArgumentException::class.java) { TaperPlan(-1, 4) }
    }

    @Test fun bothAppsShipThe120MinuteTwelveWeekPlan() {
        for (name in listOf("instagram", "tiktok")) {
            val rules = Rules.parse(File("src/main/assets/rules/$name.json").readText())
            assertEquals(plan, rules.taper)
        }
    }
}
