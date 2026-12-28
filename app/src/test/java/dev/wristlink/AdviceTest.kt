package dev.wristlink

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class AdviceTest {
    private fun at(day: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 3, day, h, m)

    @Test fun morningRetriesUntilItIsSent() {
        assertEquals(at(3, 8), Advice.nextMorning(at(3, 6), 480, false))
        assertEquals(at(3, 8, 30), Advice.nextMorning(at(3, 8), 480, false))
        assertEquals(at(3, 13), Advice.nextMorning(at(3, 12, 40), 480, false))
        assertEquals(at(4, 8), Advice.nextMorning(at(3, 13), 480, false))
        assertEquals(at(4, 8), Advice.nextMorning(at(3, 9), 480, true))
    }

    @Test fun reviewComesOnSunday() { // 1 and 8 March 2026 are Sundays
        assertEquals(at(8, 19), Advice.nextWeek(at(3, 12), 1140, false))
        assertEquals(at(8, 19), Advice.nextWeek(at(8, 18), 1140, false))
        assertEquals(at(8, 19), Advice.nextWeek(at(1, 19), 1140, true))
        // Missed: still the same evening, or Monday from 8:00.
        assertEquals(at(1, 21, 2), Advice.nextWeek(at(1, 21), 1140, false))
        assertEquals(at(2, 8), Advice.nextWeek(at(2, 3), 1140, false))
        assertEquals(at(2, 12, 2), Advice.nextWeek(at(2, 12), 1140, false))
        assertEquals(at(8, 19), Advice.nextWeek(at(2, 12), 1140, true))
    }
}
