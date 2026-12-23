package dev.wristlink.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CardioTest {
    @Test fun levelsMatchThePublishedTable() {
        // Men 30–34: very poor under 29, poor 29–34, fair 35–40, average 41–45, good 46–51, very good 52–56, excellent over 56.
        val want = mapOf(28 to Cardio.Level.VERY_LOW, 29 to Cardio.Level.LOW, 35 to Cardio.Level.BELOW_AVERAGE, 41 to Cardio.Level.AVERAGE,
            45 to Cardio.Level.AVERAGE, 46 to Cardio.Level.GOOD, 52 to Cardio.Level.VERY_GOOD, 57 to Cardio.Level.EXCELLENT)
        want.forEach { (v, l) -> assertEquals("$v", l, Cardio.level(v, 32, false)) }
        assertEquals(Cardio.Level.AVERAGE, Cardio.level(22, 80, true))
    }

    @Test fun everyAgeGroupRises() {
        for (f in listOf(true, false)) for (age in 15..90) {
            val b = Cardio.bounds(age, f).toList()
            assertEquals(b.sorted().distinct(), b)
            assertEquals(6, b.size)
        }
    }

    @Test fun adviceFollowsWhatWasDone() {
        assertEquals(Cardio.Step.START, Cardio.nextStep(30, 0))
        assertEquals(Cardio.Step.BUILD, Cardio.nextStep(100, 0))
        assertEquals(Cardio.Step.ADD_HARD, Cardio.nextStep(160, 0))
        assertEquals(Cardio.Step.KEEP, Cardio.nextStep(110, 40))
    }

    @Test fun effortRangesDoNotOverlap() {
        val m = Cardio.moderateRange(185, 65); val h = Cardio.hardRange(185, 65)
        assertEquals(113..136, m)
        assertEquals(137..167, h)
        assertTrue(m.last < h.first)
    }
}
