package dev.wristlink.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnergyTest {
    private val hour = 3600L

    /** One reading per 15 min from 00:00: [night] bpm until 07:00, then [day] bpm; null = watch off. */
    private fun hr(night: Int?, day: Int) = (0 until 96).mapNotNull { i ->
        (if (i < 28) night else day)?.let { HealthParser.Sample(HealthParser.HEART_RATE, i * 900L, it) }
    }

    private fun run(hr: List<HealthParser.Sample>, stress: List<HealthParser.Sample> = emptyList(), rest: Int = 60) =
        Energy.simulate(hr, stress, rest = rest, hrMax = 180) { (it / hour % 24).toInt() }

    @Test fun sleepChargesAndTheDayDrains() {
        val e = run(hr(62, 80))
        val morning = e.first { it.time == 27 * 900L }.value
        assertTrue("morning $morning", morning > 85)
        assertTrue("evening ${e.last().value}", e.last().value in 5 until morning - 30)
    }

    @Test fun anOrdinaryDayEndsAboveTheLowEnergyAlert() {
        assertTrue("${run(hr(62, 80)).last().value}", run(hr(62, 80)).last().value in 38..50)
        assertTrue("${run(hr(55, 80), rest = 52).last().value}", run(hr(55, 80), rest = 52).last().value in 31..45)
    }

    @Test fun effortAndStressDrainFaster() {
        val calm = run(hr(62, 75)).last().value
        assertTrue(run(hr(62, 85)).last().value < calm)
        val tense = (0 until 96).map { HealthParser.Sample(HealthParser.STRESS, it * 900L, if (it < 50) 30 else 70) }
        assertTrue(run(hr(62, 75), tense).last().value < calm)
    }

    @Test fun staysInRangeAndSkipsHoursWithoutReadings() {
        assertTrue(run(hr(150, 170)).all { it.value in 5..100 })
        assertEquals(68, run(hr(null, 80)).size)
        assertTrue(run(emptyList()).isEmpty())
    }
}
