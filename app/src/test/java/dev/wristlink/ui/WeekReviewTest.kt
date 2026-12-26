package dev.wristlink.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class WeekReviewTest {
    @Test fun theMostImportantTipWins() {
        assertEquals(WeekTip.REST, weekTip(0, 150, 300, 7, 5, 3000, 10000))
        assertEquals(WeekTip.SLEEP, weekTip(0, 150, 300, 7, 1, 3000, 10000))
        assertEquals(WeekTip.EXERCISE, weekTip(100, 150, 300, 2, null, 3000, 10000)) // two nights say too little
        assertEquals(WeekTip.STEPS, weekTip(160, 150, 450, 7, 0, 7000, 10000))
        assertEquals(WeekTip.WEAR, weekTip(160, 150, null, 0, null, 9000, 10000))
        assertEquals(WeekTip.KEEP, weekTip(160, 150, 450, 6, 0, 9000, 10000))
    }
}
