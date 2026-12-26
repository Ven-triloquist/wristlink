package dev.wristlink.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WalkAnalysisTest {
    private val profile = WalkAnalysis.Profile(age = 32, weightKg = 80.0, female = false)

    /** 5 km in 30 minutes, 80 kg, no heart rate. */
    private fun fiveK(sport: Int?): WalkAnalysis.Result {
        val route = HealthDb.Route(0, 1800, 5000, listOf(52.0 to 5.0, 52.04 to 5.0))
        val w = sport?.let { WatchWorkouts.Workout(0, it, 1800, 0, 0, 0, 0, 0, emptyList()) }
        return WalkAnalysis.analyse(route, w, 0, 1800, profile)
    }

    @Test fun eachSportGetsItsOwnCalories() {
        assertEquals(442.0, fiveK(48).kcal!!.toDouble(), 3.0) // running: 36.8 ml/kg/min
        assertEquals(186.0, fiveK(52).kcal!!.toDouble(), 3.0) // walking, capped at a fast walk
        assertNull(fiveK(50).kcal) // riding: speed says too little without a heart rate
    }

    @Test fun onlyWalksGetAWalkScore() {
        assertEquals(WalkAnalysis.Kind.WALK, fiveK(null).kind)
        for (sport in listOf(48, 50, 99)) {
            val r = fiveK(sport)
            assertNull(r.score); assertNull(r.briskShare); assertNull(r.fitness)
        }
        assertEquals(30, fiveK(50).intensityMin)
    }

    @Test fun moderateStartsAtTheSameHeartRateEverywhere() {
        assertEquals(113 to 137, WalkAnalysis.effortFrom(185, 65))
        assertEquals(118 to 142, WalkAnalysis.effortFrom(185, null))
    }

    @Test fun stressAlertNeedsTwoHighReadingsWhileStill() {
        fun s(vararg v: Pair<Int, Int>) = v.map { (min, x) -> HealthParser.Sample(HealthParser.STRESS, min * 60L, x) }
        val still = { _: Long -> true }
        assertTrue(HealthAlerts.twiceHigh(s(0 to 40, 15 to 75, 30 to 40), 60, still).isEmpty())
        assertEquals(listOf(1800L), HealthAlerts.twiceHigh(s(0 to 40, 15 to 75, 30 to 70), 60, still).map { it.time })
        assertTrue(HealthAlerts.twiceHigh(s(0 to 75, 120 to 75), 60, still).isEmpty())
        assertTrue(HealthAlerts.twiceHigh(s(0 to 75, 15 to 75), 60) { it > 0 }.isEmpty())
    }
}
