package dev.wristlink

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import dev.wristlink.health.HealthDb
import java.util.concurrent.Executors

/**
 * Phone GPS for outdoor workouts started on the watch. The watch asks for phone GPS when you pick
 * "outdoor"; WristLink then records the route here, sends its distance to the watch while the
 * workout runs, and saves the walk when the watch ends it. Everything stays on the phone.
 */
@SuppressLint("StaticFieldLeak")
object WorkoutGps {
    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    private var recording = false
    private var paused = false
    private var startedAt = 0L
    private var startedElapsedNs = 0L
    private var distanceM = 0.0
    private var last: Location? = null
    private val points = StringBuilder()
    private var pointCount = 0

    /** Points less accurate than this are skipped (metres). */
    private const val MAX_ACCURACY_M = 30f
    /** A new point is kept once you moved at least this far (metres). */
    private const val MIN_STEP_M = 5f
    /** Safety stop in case the watch's "workout ended" never arrives. */
    private const val MAX_DURATION_MS = 4 * 3_600_000L

    fun hasPermission(c: Context) =
        c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** "Allow all the time": needed because WristLink records while it runs in the background. */
    fun hasBackgroundPermission(c: Context) = hasPermission(c) &&
        c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    private val listener = LocationListener { loc -> onLocation(loc) }

    @SuppressLint("MissingPermission")
    fun start(ctx: Context) {
        app = ctx.applicationContext
        if (recording) return
        if (!hasPermission(app)) {
            WatchLink.log("Phone GPS: no location permission, so the watch uses its own distance (Settings → Phone GPS for outdoor workouts)")
            return
        }
        if (!hasBackgroundPermission(app)) WatchLink.log("Phone GPS: location isn't set to “Allow all the time”, recording may stop while WristLink is in the background")
        val lm = app.getSystemService(LocationManager::class.java) ?: return
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            WatchLink.log("Phone GPS: location is switched off on the phone, so the watch uses its own distance")
            return
        }
        recording = true
        paused = false
        startedAt = System.currentTimeMillis()
        startedElapsedNs = android.os.SystemClock.elapsedRealtimeNanos()
        distanceM = 0.0
        last = null
        points.setLength(0)
        pointCount = 0
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2_000L, 0f, listener, Looper.getMainLooper())
            WatchLink.log("Phone GPS: recording the route")
        } catch (e: Exception) {
            recording = false
            WatchLink.log("Phone GPS: couldn’t start (${e.javaClass.simpleName}: ${e.message})")
            return
        }
        main.removeCallbacks(safetyStop)
        main.postDelayed(safetyStop, MAX_DURATION_MS)
    }

    private val safetyStop = Runnable {
        WatchLink.log("Phone GPS: no “workout ended” from the watch after 4 hours, saving the route")
        stop(app)
    }

    private fun onLocation(loc: Location) {
        if (!recording || paused) return
        if (loc.hasAccuracy() && loc.accuracy > MAX_ACCURACY_M) return
        val prev = last
        if (prev != null) {
            val step = prev.distanceTo(loc)
            if (step < MIN_STEP_M) return
            // A jump faster than 50 km/h on foot is a GPS glitch.
            val seconds = (loc.time - prev.time) / 1000.0
            if (seconds > 0 && step / seconds > 14) return
            distanceM += step
        }
        last = loc
        if (points.isNotEmpty()) points.append(';')
        // Seconds since the start, from the fix's own clock, so splits and speed can be worked out.
        val t = ((loc.elapsedRealtimeNanos - startedElapsedNs) / 1_000_000_000L).coerceAtLeast(0)
        points.append("%.5f,%.5f,%d".format(java.util.Locale.ROOT, loc.latitude, loc.longitude, t))
        pointCount++
    }

    /** The phone's distance so far, or null when not recording (or no fix yet). */
    fun distanceIfRecording(): Int? = if (recording && last != null) distanceM.toInt() else null

    fun pause() {
        if (!recording) return
        paused = true
        last = null // don't count the distance covered during the pause
    }

    fun resume() {
        if (recording) paused = false
    }

    fun stop(ctx: Context) {
        app = ctx.applicationContext
        if (!recording) return
        recording = false
        main.removeCallbacks(safetyStop)
        try { app.getSystemService(LocationManager::class.java)?.removeUpdates(listener) } catch (e: Exception) { }
        val start = startedAt
        val end = System.currentTimeMillis()
        val meters = distanceM.toInt()
        val route = points.toString()
        val count = pointCount
        if (count < 2) {
            WatchLink.log("Phone GPS: stopped, too few points to save a route")
            return
        }
        io.execute {
            HealthDb.get(app).addRoute(start / 1000, end / 1000, meters, route)
            main.post { WatchLink.log("Phone GPS: walk saved, %.2f km, %d points".format(meters / 1000.0, count)) }
        }
    }
}
