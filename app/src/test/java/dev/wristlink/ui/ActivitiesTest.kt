package dev.wristlink.ui

import dev.wristlink.health.WatchWorkouts
import org.junit.Assert.assertEquals
import org.junit.Test

class ActivitiesTest {
    private fun watch(from: Long, to: Long) =
        Activity(from, to, "Watch", false, null, WatchWorkouts.Workout(from, 9, (to - from).toInt(), 0, 0, 0, 0, 0, emptyList()))
    private fun app(from: Long, to: Long, breathing: Boolean = false) = Activity(from, to, "App", breathing, null, null)
    private fun names(recorded: List<Activity>, sessions: List<Activity>) = mergeSessions(recorded, sessions).map { it.title }

    @Test fun aWorkoutRecordedTwiceCountsOnce() {
        val one = mergeSessions(listOf(watch(100, 1000)), listOf(app(60, 960)))
        assertEquals(1, one.size)
        assertEquals("App", one[0].title)
        assertEquals(900, one[0].seconds)
        // Stopped and started again on the watch: two recordings, and the app's own doesn't come on top.
        assertEquals(listOf("App", "App"), names(listOf(watch(0, 600), watch(620, 1200)), listOf(app(0, 1200))))
    }

    @Test fun differentThingsStaySeparate() {
        assertEquals(listOf("Watch", "App"), names(listOf(watch(0, 600)), listOf(app(600, 1200))))
        assertEquals(listOf("Watch", "App"), names(listOf(watch(0, 600)), listOf(app(100, 200, breathing = true))))
        assertEquals(listOf("Watch"), names(listOf(watch(0, 3600)), listOf(app(600, 1200)))) // a short one within a long one
    }
}
