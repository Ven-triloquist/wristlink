package dev.wristlink.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetProviderInfo
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.os.Build
import android.widget.RemoteViews
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.toArgb
import dev.wristlink.MainActivity
import dev.wristlink.Prefs
import dev.wristlink.R
import dev.wristlink.WatchLink
import dev.wristlink.health.HealthDb
import dev.wristlink.health.HealthSync
import dev.wristlink.health.Water
import dev.wristlink.ui.Coach
import dev.wristlink.ui.MetricColors
import dev.wristlink.ui.clock
import dev.wristlink.ui.duration
import dev.wristlink.ui.loadDay
import dev.wristlink.ui.loadExerciseWeek
import dev.wristlink.ui.shortDay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import java.util.concurrent.Executors

class TodayWidget : BaseWidget(Kind.TODAY)
class GoalsWidget : BaseWidget(Kind.GOALS)
class StepsWidget : BaseWidget(Kind.STEPS)
class WaterWidget : BaseWidget(Kind.WATER)
class QuickWidget : BaseWidget(Kind.QUICK)
class WatchWidget : BaseWidget(Kind.WATCH)

enum class Kind(val provider: Class<out AppWidgetProvider>, @StringRes val title: Int, @StringRes val about: Int, @DrawableRes val icon: Int) {
    TODAY(TodayWidget::class.java, R.string.widget_today, R.string.widget_today_about, R.drawable.ic_heart),
    GOALS(GoalsWidget::class.java, R.string.widget_goals, R.string.widget_goals_about, R.drawable.ic_fitness),
    STEPS(StepsWidget::class.java, R.string.widget_steps, R.string.widget_steps_about, R.drawable.ic_steps),
    WATER(WaterWidget::class.java, R.string.widget_water, R.string.widget_water_about, R.drawable.ic_glass),
    QUICK(QuickWidget::class.java, R.string.widget_quick, R.string.widget_quick_about, R.drawable.ic_timer),
    WATCH(WatchWidget::class.java, R.string.widget_watch, R.string.widget_watch_about, R.drawable.ic_watch),
}

abstract class BaseWidget(private val kind: Kind) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        Widgets.update(context.applicationContext, kind) { pending?.finish() }
    }
}

/** The buttons on the widgets. */
class WidgetActions : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ctx = context.applicationContext
        when (intent.action) {
            WATER -> { val pending = goAsync(); Water.tap(ctx) { pending?.finish() } }
            SYNC -> { val pending = goAsync(); WatchLink.connectAndSync(ctx) { pending?.finish() } }
        }
    }

    companion object {
        const val WATER = "dev.wristlink.WIDGET_WATER"
        const val SYNC = "dev.wristlink.WIDGET_SYNC"
    }
}

/**
 * Draws the home screen widgets. Texts are set here and not in the layouts, because the launcher would read those in
 * the phone's language instead of the app's. Heart rate, stress and blood oxygen stay off: others can see your home screen.
 */
object Widgets {
    private val io = Executors.newSingleThreadExecutor()

    private class Data(
        val synced: String, val advice: String,
        val steps: Int, val stepGoal: Int, val sleep: String?, val energy: Int?, val energyAt: String,
        val weekMin: Int, val weekGoal: Int, val water: Int, val waterGoal: Int,
        /** The last seven days, today last; null = nothing measured. */
        val week: List<Pair<LocalDate, Int?>>,
        val connected: Boolean, val status: String, val battery: Int?,
    )

    /** Any thread. Redraws the widgets on your home screen, or only the ones of one [kind]. */
    fun update(ctx: Context, kind: Kind? = null, done: () -> Unit = {}) = io.execute {
        try {
            val m = AppWidgetManager.getInstance(ctx)
            val placed = (if (kind != null) listOf(kind) else Kind.entries)
                .associateWith { m.getAppWidgetIds(ComponentName(ctx, it.provider)) }.filterValues { it.isNotEmpty() }
            if (placed.isNotEmpty()) {
                val d = load(ctx, placed.keys)
                placed.forEach { (k, ids) -> m.updateAppWidget(ids, views(ctx, k, d)) }
            }
        } catch (e: Exception) {
            WatchLink.log("Widgets not updated: ${e.message}")
        } finally {
            done()
        }
    }

    /** Real pictures in the widget picker (Android 15+), with made-up numbers. Once per version and language. */
    fun publishPreviews(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        io.execute {
            try {
                val now = "${ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode} ${Locale.getDefault().language}"
                val m = AppWidgetManager.getInstance(ctx)
                // Android 15 forgets the pictures when the phone restarts.
                val there = m.getInstalledProvidersForPackage(ctx.packageName, null).all { it.generatedPreviewCategories != 0 }
                if (there && Prefs.widgetPreviews(ctx) == now) return@execute
                val d = sample(ctx)
                val ok = Kind.entries.map { m.setWidgetPreview(ComponentName(ctx, it.provider), AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN, views(ctx, it, d)) }
                if (ok.all { it }) Prefs.setWidgetPreviews(ctx, now)
            } catch (e: Exception) {
                WatchLink.log("Widget previews failed: ${e.message}")
            }
        }
    }

    private fun load(ctx: Context, kinds: Set<Kind>): Data {
        val today = LocalDate.now()
        val z = ZoneId.systemDefault()
        val last = HealthSync.lastSync(ctx)
        val syncDay = Instant.ofEpochMilli(last).atZone(z).toLocalDate()
        val synced = when {
            last == 0L -> ctx.getString(R.string.not_synced)
            syncDay == today -> ctx.getString(R.string.widget_synced, clock(last / 1000))
            else -> ctx.getString(R.string.widget_synced, shortDay(syncDay))
        }
        val connected = WatchLink.state == WatchLink.State.CONNECTED
        val status = when {
            HealthSync.running -> ctx.getString(R.string.widget_syncing)
            connected -> synced
            WatchLink.state == WatchLink.State.CONNECTING -> ctx.getString(R.string.widget_looking)
            else -> ctx.getString(R.string.widget_offline)
        }
        // The watch's own widget changes often and needs none of the measurements.
        if (kinds.all { it == Kind.WATCH || it == Kind.QUICK })
            return Data(synced, "", 0, 0, null, null, "", 0, 0, 0, 0, emptyList(), connected, status, WatchLink.battery)

        val day = loadDay(ctx, today)
        val week = loadExerciseWeek(ctx)
        val advice = if (Kind.TODAY in kinds) {
            val all = Coach.now(ctx, day, week)
            when {
                all.any { it.urgent } -> ctx.getString(R.string.widget_look)
                else -> all.firstOrNull { !it.discreet }?.let { it.title ?: it.text } ?: ctx.getString(R.string.widget_no_advice)
            }
        } else ""
        val from = today.minusDays(6)
        val perDay = HealthDb.get(ctx).stepsBetween(from.atStartOfDay(z).toEpochSecond(), today.plusDays(1).atStartOfDay(z).toEpochSecond())
            .groupBy { Instant.ofEpochSecond(it.time).atZone(z).toLocalDate() }.mapValues { e -> e.value.sumOf { it.steps } }
        val energy = day.energy.lastOrNull()
        return Data(
            synced, advice, day.totalSteps, Prefs.stepGoal(ctx), day.sleep?.let { duration(it.totalMin) },
            energy?.value, energy?.let { clock(it.time) }.orEmpty(), week.weekMin, Prefs.exerciseGoal(ctx),
            day.water.sumOf { it.value }, Prefs.waterGoal(ctx), (0L..6L).map { from.plusDays(it).let { d -> d to perDay[d] } },
            connected, status, WatchLink.battery,
        )
    }

    private fun sample(ctx: Context): Data {
        val today = LocalDate.now()
        val steps = listOf(6240, 8410, 4930, 9120, 7350, 8060, 5480)
        val synced = ctx.getString(R.string.widget_synced, "14:10")
        return Data(synced, ctx.getString(R.string.now_walk_title, "20"), 5480, 8000, duration(438), 64, "14:00", 95, 150, 1000, 1500,
            steps.mapIndexed { i, n -> today.minusDays(6L - i) to n }, true, synced, 81)
    }

    private fun views(ctx: Context, k: Kind, d: Data): RemoteViews = when (k) {
        Kind.TODAY -> today(ctx, d)
        Kind.GOALS -> goals(ctx, d)
        Kind.STEPS -> steps(ctx, d)
        Kind.WATER -> water(ctx, d)
        Kind.QUICK -> quick(ctx)
        Kind.WATCH -> watch(ctx, d)
    }

    private fun layout(ctx: Context, id: Int, route: String?) = RemoteViews(ctx.packageName, id).apply {
        if (route != null) setOnClickPendingIntent(android.R.id.background, open(ctx, route))
    }

    private fun open(ctx: Context, route: String): PendingIntent = PendingIntent.getActivity(
        ctx, 100, Intent(ctx, MainActivity::class.java).setAction("widget:$route").putExtra(MainActivity.EXTRA_ROUTE, route)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun act(ctx: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
        ctx, 100, Intent(ctx, WidgetActions::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun n(v: Int) = "%,d".format(v)
    private fun litres(ctx: Context, ml: Int) = ctx.getString(R.string.litres_n, Water.litres(ml))

    private fun today(ctx: Context, d: Data) = layout(ctx, R.layout.widget_today, MainActivity.ROUTE_TODAY).apply {
        setTextViewText(R.id.title, ctx.getString(R.string.today_title))
        setTextViewText(R.id.synced, d.synced)
        setTextViewText(R.id.advice, d.advice)
        removeAllViews(R.id.cells)
        fun stat(icon: Int, color: Int, label: Int, value: String, detail: String, route: String) =
            addView(R.id.cells, RemoteViews(ctx.packageName, R.layout.widget_stat).apply {
                setImageViewResource(R.id.icon, icon)
                setInt(R.id.icon, "setColorFilter", color)
                setTextViewText(R.id.value, value)
                setTextViewText(R.id.label, ctx.getString(label))
                setTextViewText(R.id.detail, detail)
                setOnClickPendingIntent(R.id.cell, open(ctx, route))
            })
        stat(R.drawable.ic_steps, MetricColors.steps.toArgb(), R.string.steps, n(d.steps), ctx.getString(R.string.of_steps, n(d.stepGoal)), "metric/STEPS")
        stat(R.drawable.ic_moon, MetricColors.sleep.toArgb(), R.string.sleep, d.sleep ?: "–",
            ctx.getString(if (d.sleep != null) R.string.last_night else R.string.widget_none), "metric/SLEEP")
        stat(R.drawable.ic_battery, MetricColors.energy.toArgb(), R.string.energy, d.energy?.let { "$it%" } ?: "–",
            if (d.energy != null) ctx.getString(R.string.widget_at, d.energyAt) else ctx.getString(R.string.widget_none), "metric/ENERGY")
        stat(R.drawable.ic_fitness, MetricColors.exercise.toArgb(), R.string.widget_week, ctx.getString(R.string.minutes_n, d.weekMin),
            ctx.getString(R.string.of_steps, "${d.weekGoal}"), "activities")
    }

    private fun goals(ctx: Context, d: Data) = layout(ctx, R.layout.widget_cells, MainActivity.ROUTE_TODAY).apply {
        removeAllViews(R.id.cells)
        fun goal(icon: Int, color: Int, name: Int, now: Int, goal: Int, value: String, detail: String, route: String) =
            addView(R.id.cells, RemoteViews(ctx.packageName, R.layout.widget_goal).apply {
                setImageViewBitmap(R.id.ring, ring(ctx, now / goal.coerceAtLeast(1).toFloat(), color))
                setImageViewResource(R.id.icon, icon)
                setInt(R.id.icon, "setColorFilter", color)
                setTextViewText(R.id.value, value)
                setTextViewText(R.id.detail, detail)
                setContentDescription(R.id.cell, "${ctx.getString(name)}: $value $detail")
                setOnClickPendingIntent(R.id.cell, open(ctx, route))
            })
        goal(R.drawable.ic_steps, MetricColors.steps.toArgb(), R.string.steps, d.steps, d.stepGoal, n(d.steps),
            ctx.getString(R.string.widget_goal_steps, n(d.stepGoal)), "metric/STEPS")
        goal(R.drawable.ic_fitness, MetricColors.exercise.toArgb(), R.string.widget_week, d.weekMin, d.weekGoal, ctx.getString(R.string.minutes_n, d.weekMin),
            ctx.getString(R.string.widget_goal_week, d.weekGoal), "activities")
        goal(R.drawable.ic_glass, MetricColors.water.toArgb(), R.string.water, d.water, d.waterGoal, litres(ctx, d.water),
            ctx.getString(R.string.widget_goal_water, litres(ctx, d.waterGoal)), "metric/WATER")
    }

    private fun steps(ctx: Context, d: Data) = layout(ctx, R.layout.widget_steps, "metric/STEPS").apply {
        setTextViewText(R.id.title, ctx.getString(R.string.widget_steps_today))
        setTextViewText(R.id.value, "${n(d.steps)} ${ctx.getString(R.string.of_steps, n(d.stepGoal))}")
        setImageViewBitmap(R.id.bars, bars(d.week.map { it.second ?: 0 }, d.stepGoal, MetricColors.steps.toArgb()))
        removeAllViews(R.id.cells)
        d.week.forEach { (date, _) ->
            addView(R.id.cells, RemoteViews(ctx.packageName, R.layout.widget_day).apply {
                setTextViewText(R.id.label, date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).take(2))
            })
        }
        // Today isn't over yet, so it would pull the average down; it counts for the goal once that is reached.
        val full = d.week.dropLast(1).mapNotNull { it.second }
        val counted = full + listOfNotNull(d.week.lastOrNull()?.second?.takeIf { it >= d.stepGoal })
        setTextViewText(R.id.detail, if (full.isEmpty()) "" else
            ctx.getString(R.string.widget_steps_note, n(full.average().toInt()), counted.count { it >= d.stepGoal }, counted.size))
    }

    private fun water(ctx: Context, d: Data) = layout(ctx, R.layout.widget_water, "metric/WATER").apply {
        setTextViewText(R.id.label, ctx.getString(if (d.water >= d.waterGoal) R.string.widget_water_done else R.string.widget_water_today))
        setTextViewText(R.id.value, "${Water.litres(d.water)} / ${litres(ctx, d.waterGoal)}")
        setProgressBar(R.id.progress, d.waterGoal, d.water.coerceAtMost(d.waterGoal), false)
        setContentDescription(R.id.button, ctx.getString(R.string.water_add, Prefs.waterSize(ctx)))
        setOnClickPendingIntent(R.id.button, act(ctx, WidgetActions.WATER))
    }

    private fun quick(ctx: Context) = layout(ctx, R.layout.widget_cells, null).apply {
        removeAllViews(R.id.cells)
        fun button(icon: Int, color: Int, label: Int, route: String) = addView(R.id.cells, RemoteViews(ctx.packageName, R.layout.widget_quick).apply {
            setInt(R.id.ring, "setColorFilter", color)
            setImageViewResource(R.id.icon, icon)
            setTextViewText(R.id.label, ctx.getString(label))
            setOnClickPendingIntent(R.id.cell, open(ctx, route))
        })
        button(R.drawable.ic_steps, MetricColors.exercise.toArgb(), R.string.widget_walk, "start/$OUTDOOR_WALK")
        button(R.drawable.ic_air, MetricColors.water.toArgb(), R.string.widget_breathe, "breathe/sigh")
        button(R.drawable.ic_fitness, MetricColors.sleep.toArgb(), R.string.widget_break, "workout/desk_break")
    }

    private fun watch(ctx: Context, d: Data) = layout(ctx, R.layout.widget_watch, "tab/WATCH").apply {
        setTextViewText(R.id.label, ctx.getString(R.string.widget_battery))
        setTextViewText(R.id.value, d.battery?.takeIf { d.connected }?.let { "$it%" } ?: "–")
        setTextViewText(R.id.detail, d.status)
        setContentDescription(R.id.button, ctx.getString(R.string.sync_now))
        setOnClickPendingIntent(R.id.button, act(ctx, WidgetActions.SYNC))
    }

    /** IDO sport type; see WatchSetup. */
    private const val OUTDOOR_WALK = 52

    private fun ring(ctx: Context, fraction: Float, color: Int): Bitmap {
        val px = (56 * ctx.resources.displayMetrics.density).toInt()
        val w = px * 0.11f
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = w; strokeCap = Paint.Cap.ROUND }
        Canvas(b).apply {
            fun arc(sweep: Float) = drawArc(w / 2, w / 2, px - w / 2, px - w / 2, -90f, sweep, false, p)
            p.color = color; p.alpha = 0x33
            arc(360f)
            p.alpha = 0xFF
            if (fraction > 0) arc(360f * fraction.coerceIn(0.01f, 1f))
        }
        return b
    }

    /** Days that reached the goal (the dashed line) are filled, the others lighter. */
    private fun bars(days: List<Int>, goal: Int, color: Int): Bitmap {
        val w = 700; val h = 200
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val top = maxOf(days.maxOrNull() ?: 0, goal, 1) * 1.05f
        val slot = w / days.size.coerceAtLeast(1).toFloat()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        Canvas(b).apply {
            days.forEachIndexed { i, v ->
                p.color = color; p.alpha = if (v >= goal) 0xFF else 0x80
                if (v > 0) drawRoundRect(i * slot + slot * 0.22f, h - h * v / top, (i + 1) * slot - slot * 0.22f, h.toFloat(), 10f, 10f, p)
            }
            p.color = 0xFF888E9C.toInt(); p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f)
            val y = h - h * goal / top
            drawLine(0f, y, w.toFloat(), y, p)
        }
        return b
    }
}
