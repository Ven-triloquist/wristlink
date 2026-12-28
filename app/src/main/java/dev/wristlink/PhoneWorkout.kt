package dev.wristlink

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.mutableStateOf
import java.time.LocalDateTime

/**
 * A workout started from the phone on the watch (IDO "exchange data" 10 01 start, 10 02 progress
 * every 2 s, 10 03 end, 10 04 / 10 05 pause / resume; the watch answers 10 02 with its steps and
 * heart rate, and sends 10 06 / 07 / 08 when it ends, pauses or resumes the workout itself).
 * Outdoor sports also record the route with phone GPS, like a walk started on the watch.
 */
@SuppressLint("StaticFieldLeak")
object PhoneWorkout {
    enum class Phase { IDLE, STARTING, RUNNING, PAUSED }

    class Status(val phase: Phase, val sport: Int, val seconds: Int, val heartRate: Int, val steps: Int)

    private val main = Handler(Looper.getMainLooper())
    private lateinit var app: Context
    private var session: Ido.Session? = null
    private var sport = 0
    private var startedAt = 0L
    private var pausedTotal = 0L
    private var pausedAt = 0L
    private var hr = 0
    private var steps = 0
    /** Progress messages in a row without an answer from the watch: 10 minutes' worth means its "ended" got lost. */
    private var unanswered = 0
    private const val MAX_UNANSWERED = 300
    private var heardM = 0

    private val statusValue = mutableStateOf(Status(Phase.IDLE, 0, 0, 0, 0))
    var status: Status
        get() = statusValue.value
        private set(v) { statusValue.value = v }

    val OUTDOOR = setOf(48, 50, 52, 4)

    private fun seconds(): Int {
        if (startedAt == 0L) return 0
        val now = if (status.phase == Phase.PAUSED) pausedAt else SystemClock.elapsedRealtime()
        return ((now - startedAt - pausedTotal) / 1000).toInt().coerceAtLeast(0)
    }

    private fun update(phase: Phase = status.phase) { status = Status(phase, sport, seconds(), hr, steps) }

    fun start(ctx: Context, type: Int): Boolean {
        app = ctx.applicationContext
        if (status.phase != Phase.IDLE) return false
        if (WatchLink.state != WatchLink.State.CONNECTED) { WatchLink.log("Workout not started: watch not connected"); return false }
        val t = LocalDateTime.now()
        session = Ido.Session(t.dayOfMonth, t.hour, t.minute, t.second)
        sport = type; hr = 0; steps = 0; pausedTotal = 0; startedAt = 0; unanswered = 0; heardM = 0
        update(Phase.STARTING)
        WatchLink.send(Ido.appWorkoutStart(session!!, type), "start workout on watch (type $type)")
        main.postDelayed(noStart, 6_000)
        return true
    }

    private val noStart = Runnable {
        if (status.phase == Phase.STARTING) { WatchLink.log("Watch didn't start the workout"); reset() }
    }

    private val tick = object : Runnable {
        override fun run() {
            val s = session ?: return
            if (status.phase == Phase.RUNNING) {
                if (WorkoutGps.problem != null) WorkoutGps.start(app) // location may be switched on by now
                val meters = WorkoutGps.distanceIfRecording() ?: 0
                WatchLink.sendQuiet(Ido.appWorkoutProgress(s, seconds(), 0, meters / 10))
                update()
                if (++unanswered >= MAX_UNANSWERED) {
                    if (meters - heardM !in WatchLink.STILL_GOING) {
                        WatchLink.log("Watch: no answer about the workout any more, ending it on the phone")
                        return finishLocal(true)
                    }
                    unanswered = 0; heardM = meters
                }
            }
            main.postDelayed(this, 2_000)
        }
    }

    fun pause() {
        val s = session ?: return
        if (status.phase != Phase.RUNNING) return
        val t = LocalDateTime.now()
        WatchLink.send(Ido.appWorkoutPause(s, t.hour, t.minute, t.second), "pause workout")
        onPaused()
    }

    fun resume() {
        val s = session ?: return
        if (status.phase != Phase.PAUSED) return
        WatchLink.send(Ido.appWorkoutResume(s), "resume workout")
        onResumed()
    }

    fun stop(save: Boolean = true) {
        val s = session ?: return
        val meters = WorkoutGps.distanceIfRecording() ?: 0
        WatchLink.send(Ido.appWorkoutEnd(s, seconds(), 0, meters / 10, sport, save), "end workout on watch")
        finishLocal(save)
    }

    private fun onPaused() { pausedAt = SystemClock.elapsedRealtime(); update(Phase.PAUSED); WorkoutGps.pause() }
    private fun onResumed() { pausedTotal += SystemClock.elapsedRealtime() - pausedAt; update(Phase.RUNNING); WorkoutGps.resume() }

    private fun finishLocal(save: Boolean) {
        // The watch stores the workout itself; it comes in with the next health sync.
        if (save) main.postDelayed({ WatchLink.syncIfStale(app, 0) }, 5_000)
        if (sport in OUTDOOR) WorkoutGps.stop(app)
        reset()
    }

    private fun reset() {
        main.removeCallbacks(tick); main.removeCallbacks(noStart)
        session = null; startedAt = 0
        update(Phase.IDLE)
    }

    /** Messages 10 01..08 from the watch; true when handled. */
    fun onWatch(v: ByteArray): Boolean {
        if (v.size < 3 || v[0] != 0x10.toByte()) return false
        val key = v[1].toInt() and 0xFF
        if (key !in 0x01..0x08 || !::app.isInitialized) return false
        when (key) {
            0x01 -> {
                main.removeCallbacks(noStart)
                val ret = v[2].toInt() and 0xFF
                if (ret == 0 && status.phase == Phase.STARTING) {
                    startedAt = SystemClock.elapsedRealtime()
                    update(Phase.RUNNING)
                    WatchLink.log("Watch: workout started from the phone")
                    if (sport in OUTDOOR) WorkoutGps.start(app)
                    main.postDelayed(tick, 2_000)
                } else if (status.phase == Phase.STARTING) {
                    WatchLink.log("Watch refused the workout: " + when (ret) {
                        1 -> "a workout is already running"; 2 -> "battery low"; 3 -> "charging"; else -> "code $ret"
                    })
                    reset()
                }
            }
            0x02 -> {
                unanswered = 0; heardM = WorkoutGps.distanceIfRecording() ?: heardM
                if (v.size >= 11) { steps = Ido.appWorkoutLiveSteps(v); hr = Ido.appWorkoutLiveHr(v); update() }
            }
            0x03 -> WatchLink.log("Watch: workout ended (summary received)")
            0x06 -> {
                WatchLink.send(Ido.appWorkoutEndReply(), "workout ended on watch OK")
                WatchLink.log("Watch: workout ended on the watch")
                if (session != null) finishLocal(true)
            }
            0x07 -> { WatchLink.send(Ido.appWorkoutOk(0x07), "workout paused on watch OK"); if (status.phase == Phase.RUNNING) onPaused() }
            0x08 -> { WatchLink.send(Ido.appWorkoutOk(0x08), "workout resumed on watch OK"); if (status.phase == Phase.PAUSED) onResumed() }
        }
        return true
    }
}
