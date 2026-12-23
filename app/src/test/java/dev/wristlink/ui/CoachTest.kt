package dev.wristlink.ui

import dev.wristlink.health.HealthParser
import org.junit.Assert.assertEquals
import org.junit.Test

class CoachTest {
    private val t = 1_000_000L
    private fun slot(at: Long, steps: Int) = HealthParser.StepSlot(at, steps, 0, 0, 0)

    @Test fun highHeartRateGetsTheRightReason() {
        val session = listOf(t - 1800..t - 600)
        assertEquals(Coach.Around.EXERCISE, Coach.around(t, session, emptyList())) // still settling
        assertEquals(Coach.Around.STILL, Coach.around(t + 3600, session, emptyList()))
        assertEquals(Coach.Around.MOVING, Coach.around(t, emptyList(), listOf(slot(t - 900, 100), slot(t, 80))))
        assertEquals(Coach.Around.STILL, Coach.around(t, emptyList(), listOf(slot(t - 900, 40), slot(t - 7200, 900))))
    }

    @Test fun safeNoiseTimeHalvesEveryThreeDecibels() {
        assertEquals(480, Coach.safeNoiseMinutes(85))
        assertEquals(240, Coach.safeNoiseMinutes(88))
        assertEquals(15, Coach.safeNoiseMinutes(100))
    }
}
