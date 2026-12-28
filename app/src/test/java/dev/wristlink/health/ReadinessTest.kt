package dev.wristlink.health

import dev.wristlink.health.Readiness.Level
import dev.wristlink.health.Readiness.Night
import dev.wristlink.health.Readiness.Sign
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadinessTest {
    private val usual = List(5) { Night(60, 40.0) }
    private fun hr(hour: Int, value: Int) = HealthParser.Sample(HealthParser.HEART_RATE, hour.toLong(), value)

    @Test fun aNightNeedsReadingsAcrossTheNight() {
        assertNull(Readiness.night(listOf(hr(0, 60), hr(1, 60), hr(7, 60)), emptyList()) { it.toInt() })
        assertEquals(50, Readiness.night((0..5).map { hr(it, 50 + it) }, emptyList()) { it.toInt() }!!.rest)
    }

    @Test fun noAnswerWithoutEnoughNights() {
        assertEquals(Level.NO_NIGHT, Readiness.judge(null, usual, 420, false).level)
        val r = Readiness.judge(Night(60, 40.0), usual.take(1), 420, false)
        assertEquals(Level.LEARNING, r.level)
        assertEquals(2, r.nightsLeft)
    }

    @Test fun oneSignIsANormalDayTwoAreAnEasyOne() {
        assertEquals(Level.TRAIN, Readiness.judge(Night(61, 41.0), usual, 450, false).level)
        assertEquals(Level.TRAIN, Readiness.judge(Night(58, null), usual, 450, false).level)
        assertEquals(Level.NORMAL, Readiness.judge(Night(58, 40.0), usual, null, false).level)
        assertEquals(Level.NORMAL, Readiness.judge(Night(60, 40.0), usual, 450, true).level)
        assertEquals(Level.NORMAL, Readiness.judge(Night(60, 40.0), usual, 370, false).level)
        val tired = Readiness.judge(Night(60, 30.0), usual, 450, true)
        assertEquals(Level.EASY, tired.level)
        assertEquals(setOf(Sign.HRV_LOW, Sign.TRAINED), tired.signs)
        assertEquals(Level.EASY, Readiness.judge(Night(71, 40.0), usual, 450, false).level)
        assertEquals(Level.EASY, Readiness.judge(Night(60, 40.0), usual, 280, false).level)
    }
}
