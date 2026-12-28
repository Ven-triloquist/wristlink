package dev.wristlink

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.wristlink.health.HealthDb
import dev.wristlink.health.HealthSync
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
    val isPaused get() = recording && paused

    /** Metres recorded so far, for the pages; null while no route is being recorded. */
    var recordedM by mutableStateOf<Int?>(null)
        private set

    /** Why the workout that runs now gets no route (a text); null when there is nothing wrong. */
    var problem: Int? = null
        private set

    /** Start (seconds) of the route being recorded, 0 when none; it is the route's key in the database. */
    val routeStart get() = if (recording) startedAt / 1000 else 0L

    private var savedAt = 0L
    /** When GPS last gave a position (elapsedRealtime), good or not. */
    private var fixAt = 0L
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
    private const val MISSING_ID = 21
    /** Safety stop in case the watch's "workout ended" never arrives. Still moving = another hour. */
    private const val MAX_DURATION_MS = 4 * 3_600_000L
    private const val EXTRA_MS = 3_600_000L
    private var safetyM = 0.0

    fun hasPermission(c: Context) =
        c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** "Allow all the time": needed because WristLink records while it runs in the background. */
    fun hasBackgroundPermission(c: Context) = hasPermission(c) &&
        c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    private val listener = LocationListener { loc -> onLocation(loc) }

    @SuppressLint("MissingPermission")
    /** [goOn]: the route to continue after a restart of the app (its [routeStart]), 0 for a new one. */
    fun start(ctx: Context, goOn: Long = 0) {
        app = ctx.applicationContext
        if (recording) return
        if (!hasPermission(app)) return fail(R.string.route_no_permission, "no location permission")
        if (problem == null && !hasBackgroundPermission(app)) WatchLink.log("Phone GPS: location isn't set to “Allow all the time”, recording may stop while WristLink is in the background")
        val lm = app.getSystemService(LocationManager::class.java) ?: return
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) return fail(R.string.route_location_off, "location is switched off on the phone")
        recording = true
        paused = false
        startedAt = System.currentTimeMillis()
        startedElapsedNs = android.os.SystemClock.elapsedRealtimeNanos()
        distanceM = 0.0
        last = null
        points.setLength(0)
        pointCount = 0
        val old = if (goOn > 0) try { HealthDb.get(app).routeText(goOn) } catch (e: Exception) { null } else null
        if (old != null && old.second.isNotEmpty()) {
            startedElapsedNs -= (startedAt - goOn * 1000) * 1_000_000
            startedAt = goOn * 1000
            distanceM = old.first.toDouble()
            points.append(old.second)
            pointCount = old.second.count { it == ';' } + 1
        }
        safetyM = distanceM
        savedAt = android.os.SystemClock.elapsedRealtime()
        fixAt = savedAt
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2_000L, 0f, listener, Looper.getMainLooper())
            WatchLink.log("Phone GPS: recording the route")
        } catch (e: Exception) {
            recording = false
            return fail(R.string.route_failed, "couldn’t start (${e.javaClass.simpleName}: ${e.message})")
        }
        if (problem != null) app.getSystemService(NotificationManager::class.java)?.cancel(MISSING_ID) // solved
        problem = null
        recordedM = distanceM.toInt()
        main.removeCallbacks(safetyStop)
        main.postDelayed(safetyStop, MAX_DURATION_MS)
    }

    /** Says once per workout, on the phone and the watch, why there is no route. */
    private fun fail(reason: Int, log: String) {
        if (problem == reason) return
        problem = reason
        WatchLink.log("Phone GPS: $log, so the watch uses its own distance")
        tellMissing(reason)
    }

    private fun tellMissing(reason: Int, titleId: Int = R.string.route_missing_title) {
        val title = app.getString(titleId); val text = app.getString(reason)
        PhoneNotify.show(app, PhoneNotify.CHANNEL_WALKS, MISSING_ID, title, text)
        if (!Prefs.isQuietNow(app)) WatchLink.forward(app.getString(R.string.app_name), title, text, Prefs.defaultIcon(app))
    }

    private val safetyStop = object : Runnable {
        override fun run() {
            if (distanceM - safetyM >= 200) {
                safetyM = distanceM
                main.postDelayed(this, EXTRA_MS)
                return
            }
            WatchLink.log("Phone GPS: no “workout ended” from the watch and not moving any more, saving the route")
            stop(app)
        }
    }

    private fun onLocation(loc: Location) {
        fixAt = android.os.SystemClock.elapsedRealtime()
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
            recordedM = distanceM.toInt()
        }
        last = loc
        if (points.isNotEmpty()) points.append(';')
        // Seconds since the start, from the fix's own clock, so splits and speed can be worked out.
        val t = ((loc.elapsedRealtimeNanos - startedElapsedNs) / 1_000_000_000L).coerceAtLeast(0)
        points.append("%.5f,%.5f,%d".format(java.util.Locale.ROOT, loc.latitude, loc.longitude, t))
        pointCount++
        // Now and then, so a crash or an update halfway doesn't lose the walk. Stopping overwrites it.
        if (android.os.SystemClock.elapsedRealtime() - savedAt > SAVE_EVERY_MS && pointCount >= 2) save(null)
    }

    private const val SAVE_EVERY_MS = 2 * 60_000L

    private fun save(done: String?) {
        savedAt = android.os.SystemClock.elapsedRealtime()
        val start = startedAt / 1000; val end = System.currentTimeMillis() / 1000
        val meters = distanceM.toInt(); val route = points.toString()
        io.execute {
            try {
                HealthDb.get(app).addRoute(start, end, meters, route)
                if (done != null) main.post {
                    WatchLink.log(done)
                    HealthSync.onUpdated?.invoke()
                    PhoneNotify.show(app, PhoneNotify.CHANNEL_WALKS, 20, app.getString(R.string.route_saved_title),
                        app.getString(R.string.route_saved_text, "%.2f".format(meters / 1000.0)), "activity/$start")
                }
            } catch (e: Exception) {
                WatchLink.log("Phone GPS: couldn’t save the route (${e.message})")
                if (done != null) main.post { tellMissing(R.string.route_not_saved) }
            }
        }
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
        problem = null
        if (!recording) return
        recording = false
        recordedM = null
        main.removeCallbacks(safetyStop)
        try { app.getSystemService(LocationManager::class.java)?.removeUpdates(listener) } catch (e: Exception) { }
        if (pointCount < 2) {
            WatchLink.log("Phone GPS: stopped, too few points to save a route")
            // Not for a workout started by accident.
            if (System.currentTimeMillis() - startedAt > 2 * 60_000L)
                tellMissing(if (hasBackgroundPermission(app)) R.string.route_no_signal else R.string.route_not_always)
            return
        }
        save("Phone GPS: route saved, %.2f km, %d points".format(distanceM / 1000.0, pointCount))
        // Android cuts off the GPS in the background without “Allow all the time”.
        if (!hasBackgroundPermission(app) && android.os.SystemClock.elapsedRealtime() - fixAt > 2 * 60_000L)
            tellMissing(R.string.route_not_always, R.string.route_cut_title)
    }
}
