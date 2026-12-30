package dev.wristlink.health

import android.content.Context
import android.os.Handler
import android.os.Looper
import dev.wristlink.Prefs
import dev.wristlink.WatchLink
import dev.wristlink.widget.Widgets
import java.text.DecimalFormat
import java.time.LocalDate
import java.util.concurrent.Executors

/** What you drank, one entry per finished bottle or glass (in ml), kept with the other readings. */
object Water {
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val io = Executors.newSingleThreadExecutor()

    /** Any thread. Adds one bottle, or takes the last one of today back; then redraws the app and the widgets. */
    fun tap(ctx: Context, undo: Boolean = false, done: () -> Unit = {}) = io.execute {
        try {
            val db = HealthDb.get(ctx)
            val last = db.samples(HealthParser.WATER, LocalDate.now()).lastOrNull()
            if (undo) last?.let { db.deleteSample(it) }
            else {
                // Two taps in one second are two bottles: the time is the key, so the second one gets the next second.
                val t = maxOf(System.currentTimeMillis() / 1000, (last?.time ?: 0) + 1)
                db.store(HealthParser.Result(HealthParser.WATER, null, 1, listOf(HealthParser.Sample(HealthParser.WATER, t, Prefs.waterSize(ctx)))))
            }
        } catch (e: Exception) {
            WatchLink.log("Water not saved: ${e.message}")
        }
        changed(ctx, done)
    }

    fun changed(ctx: Context, done: () -> Unit = {}) {
        main.post { HealthSync.onUpdated?.invoke() }
        Widgets.update(ctx, done = done)
    }

    fun today(ctx: Context) = HealthDb.get(ctx).samples(HealthParser.WATER, LocalDate.now()).sumOf { it.value }

    /** 1500 → "1.5", 330 → "0.33". */
    fun litres(ml: Int): String = DecimalFormat("0.##").format(ml / 1000.0)

    enum class Nudge { NONE, PLAIN, SO_FAR, BEHIND }

    /** What the drink reminder says: nothing once the target is reached, plain when you don't track. Times in minutes. */
    fun nudge(ml: Int, goal: Int, start: Int, end: Int, now: Int): Nudge = when {
        ml >= goal -> Nudge.NONE
        ml == 0 -> Nudge.PLAIN
        end > start && ml < goal * (now - start) / (end - start) - goal / 4 -> Nudge.BEHIND
        else -> Nudge.SO_FAR
    }
}
