package dev.wristlink.health

import dev.wristlink.health.Water.Nudge
import org.junit.Assert.assertEquals
import org.junit.Test

class WaterTest {
    private fun at(ml: Int, hour: Int) = Water.nudge(ml, 1500, 8 * 60, 22 * 60, hour * 60)

    @Test fun theReminderKnowsHowFarYouAre() {
        assertEquals(Nudge.PLAIN, at(0, 20)) // not tracked: no nagging about being behind
        assertEquals(Nudge.SO_FAR, at(500, 12))
        assertEquals(Nudge.BEHIND, at(500, 18))
        assertEquals(Nudge.NONE, at(1500, 12))
        assertEquals(Nudge.NONE, at(2000, 21))
    }

    @Test fun aWindowPastMidnightNeverSaysBehind() =
        assertEquals(Nudge.SO_FAR, Water.nudge(250, 1500, 20 * 60, 2 * 60, 23 * 60))
}
