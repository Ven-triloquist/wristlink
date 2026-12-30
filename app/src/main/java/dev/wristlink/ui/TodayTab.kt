package dev.wristlink.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.wristlink.Advice
import dev.wristlink.Prefs
import dev.wristlink.WorkoutGps
import dev.wristlink.R
import dev.wristlink.Updater
import dev.wristlink.WatchLink
import dev.wristlink.health.HealthSync
import dev.wristlink.health.Water
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter


/** The cards the Today tab can show, in their default order and width. */
enum class TodayCard(val key: String, val defaultWide: Boolean) {
    ACTIVITY("activity", true), ENERGY("energy", false), HEART("heart", false), SLEEP("sleep", false), SPO2("spo2", false),
    STRESS("stress", false), HRV("hrv", false), BREATHING("breathing", false), NOISE("noise", false),
    WATER("water", true),
    EXERCISE("exercise", true),
}

data class CardSlot(val card: TodayCard, val wide: Boolean, val shown: Boolean)

/** Reads the saved order; cards missing from it (new in an update) go at the end. */
fun parseLayout(s: String): List<CardSlot> {
    val out = mutableListOf<CardSlot>()
    for (part in s.split(',')) {
        val hidden = part.startsWith("-")
        val bits = part.removePrefix("-").split(':')
        val c = TodayCard.entries.firstOrNull { it.key == bits[0] } ?: continue
        if (out.any { it.card == c }) continue
        out += CardSlot(c, bits.getOrNull(1)?.let { it == "w" } ?: c.defaultWide, !hidden)
    }
    TodayCard.entries.filter { c -> out.none { it.card == c } }.forEach { out += CardSlot(it, it.defaultWide, true) }
    return out
}

fun layoutString(l: List<CardSlot>) =
    l.joinToString(",") { (if (it.shown) "" else "-") + it.card.key + ":" + (if (it.wide) "w" else "h") }

/** Full-width cards get a row of their own; half-width cards pair up in reading order. */
private fun rows(slots: List<CardSlot>): List<List<CardSlot>> {
    val rows = mutableListOf<List<CardSlot>>()
    var pending: CardSlot? = null
    for (s in slots) {
        val p = pending
        when {
            s.wide -> { if (p != null) rows += listOf(p); pending = null; rows += listOf(s) }
            p == null -> pending = s
            else -> { rows += listOf(p, s); pending = null }
        }
    }
    pending?.let { rows += listOf(it) }
    return rows
}

/** What Today showed last, so it is there at once when you come back (and the list keeps its place). */
private class TodayData(val date: LocalDate, val day: DayHealth, val week: ExerciseWeek, val advice: List<Insight>, val review: WeekReview?)
private var lastToday: TodayData? = null

/** Dashboard: cards the user can reorder, resize (half/full width) and hide. */
@Composable
fun TodayTab(
    refresh: Int, modifier: Modifier, onOpenMetric: (Metric) -> Unit, onOpenWatch: () -> Unit, onOpenExercise: () -> Unit,
    onOpenSettings: () -> Unit, onOpen: (String) -> Unit,
) {
    val ctx = LocalContext.current
    var data by remember { mutableStateOf(lastToday?.takeIf { it.date == LocalDate.now() }) }
    var editing by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(refresh) {
        // All at once, so the page doesn't build up in steps.
        data = withContext(Dispatchers.IO) {
            val day = loadDay(ctx, LocalDate.now())
            val week = loadExerciseWeek(ctx)
            TodayData(LocalDate.now(), day, week, Coach.now(ctx, day, week), Advice.reviewDay(ctx)?.let { loadWeekReview(ctx, it) })
        }
        lastToday = data
    }
    val shownData = data
    if (shownData == null) {
        Box(modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val day = shownData.day
    val week = shownData.week
    val advice = shownData.advice
    val review = shownData.review
    val connected = WatchLink.state == WatchLink.State.CONNECTED
    val update = Updater.state.value
    val goal = Prefs.stepGoal(ctx)
    val layout = parseLayout(Prefs.todayLayout(ctx))
    fun save(l: List<CardSlot>) = Prefs.setTodayLayout(ctx, layoutString(l))
    fun change(c: TodayCard, f: (CardSlot) -> CardSlot) = save(layout.map { if (it.card == c) f(it) else it })
    fun move(c: TodayCard, by: Int) {
        val i = layout.indexOfFirst { it.card == c }
        val j = i + by
        if (i < 0 || j !in layout.indices) return
        save(layout.toMutableList().apply { add(j, removeAt(i)) })
    }
    fun open(c: TodayCard) = when (c) {
        TodayCard.ACTIVITY -> onOpenMetric(Metric.STEPS)
        TodayCard.ENERGY -> onOpenMetric(Metric.ENERGY)
        TodayCard.HEART -> onOpenMetric(Metric.HEART)
        TodayCard.SLEEP -> onOpenMetric(Metric.SLEEP)
        TodayCard.SPO2 -> onOpenMetric(Metric.SPO2)
        TodayCard.STRESS -> onOpenMetric(Metric.STRESS)
        TodayCard.HRV -> onOpenMetric(Metric.HRV)
        TodayCard.BREATHING -> onOpenMetric(Metric.BREATHING)
        TodayCard.NOISE -> onOpenMetric(Metric.NOISE)
        TodayCard.WATER -> onOpenMetric(Metric.WATER)
        TodayCard.EXERCISE -> onOpenExercise()
    }

    LazyColumn(
        modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(if (editing) R.string.customize else R.string.today_title), style = MaterialTheme.typography.displaySmall)
                    if (!editing) Text(
                        LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM")) + " · " +
                            if (HealthSync.running) stringResource(R.string.syncing_short) else syncLabel(ctx).replaceFirstChar { it.lowercase() },
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (editing) {
                    FilledTonalButton(onClick = { editing = false }) { Text(stringResource(R.string.done)) }
                } else {
                    IconButton(onClick = { editing = true }) { Icon(Icons.Filled.Edit, stringResource(R.string.customize)) }
                    if (HealthSync.running) CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                    else FilledTonalIconButton(enabled = connected, onClick = { WatchLink.syncHealthNow() }) {
                        Icon(Icons.Filled.Refresh, stringResource(R.string.sync_now))
                    }
                }
            }
        }

        if (editing) item {
            Column(Modifier.padding(horizontal = 4.dp)) {
                Text(stringResource(R.string.customize_hint), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { Prefs.setTodayLayout(ctx, "") }) { Text(stringResource(R.string.reset_layout)) }
            }
        }

        if (update is Updater.State.Available && !editing) item {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .background(Brush.linearGradient(Gradients.update))
                    .clickable(onClick = onOpenSettings).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Refresh, null, Modifier.size(28.dp), tint = OnGradient.text)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.update_banner, update.release.version), style = MaterialTheme.typography.titleMedium,
                    color = OnGradient.text, modifier = Modifier.weight(1f))
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = OnGradient.text)
            }
        }

        if (WorkoutGps.recordedM != null && !editing) item { RecordingRow() }

        if (!connected && !editing) item {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .clickable(onClick = onOpenWatch).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_watch), null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.watch_not_connected), style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text(stringResource(R.string.watch_not_connected_detail),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }

        // Only a reading to look at right away goes above your own cards.
        val (urgent, tips) = advice.partition { it.urgent }
        if (urgent.isNotEmpty() && !editing) item(key = "urgent") {
            SectionCard(stringResource(R.string.now_title)) { urgent.forEach { InsightRow(it, onOpen) } }
        }
        fun tipsCard() {
            if (!editing && (tips.isNotEmpty() || review != null)) item(key = "tips") {
                PlainCard(Modifier.fillMaxWidth()) {
                    tips.forEach { FoldRow(it.title ?: it.text, it.tone) { InsightBody(it, onOpen) } }
                    if (review != null) FoldRow(review.title, Tone.INFO) {
                        review.lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        InsightBody(review.tip, onOpen)
                    }
                }
            }
        }

        val shown = if (editing) layout else layout.filter { it.shown }
        val cardRows = rows(shown)
        if (cardRows.isEmpty()) tipsCard()
        cardRows.forEachIndexed { n, row ->
            item(key = row.joinToString { it.card.key }) {
                val cell: @Composable (CardSlot) -> Unit = { slot ->
                    val i = layout.indexOfFirst { it.card == slot.card }
                    EditableCard(
                        slot, editing, canEarlier = i > 0, canLater = i < layout.lastIndex,
                        onEarlier = { move(slot.card, -1) }, onLater = { move(slot.card, 1) },
                        onSize = { change(slot.card) { it.copy(wide = !it.wide) } },
                        onShow = { change(slot.card) { it.copy(shown = !it.shown) } },
                    ) {
                        CardContent(slot, day, week, goal, Prefs.exerciseGoal(ctx), editing, onClick = if (editing) ({}) else ({ open(slot.card) }))
                    }
                }
                if (row.size == 1 && row[0].wide) cell(row[0])
                else Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    row.forEach { s -> Box(Modifier.weight(1f)) { cell(s) } }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            if (n == 0) tipsCard()
        }
        if (!editing) item {
            Text(
                stringResource(R.string.data_local),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
        }
    }
}

/** A card, with move / size / hide buttons on top of it while customizing. */
@Composable
private fun EditableCard(
    slot: CardSlot, editing: Boolean, canEarlier: Boolean, canLater: Boolean,
    onEarlier: () -> Unit, onLater: () -> Unit, onSize: () -> Unit, onShow: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxWidth()) {
        Box(Modifier.alpha(if (slot.shown || !editing) 1f else 0.35f)) { content() }
        if (!editing) return@Box
        if (!slot.shown) Text(
            stringResource(R.string.card_hidden), style = MaterialTheme.typography.labelMedium, color = Color.White,
            modifier = Modifier.align(Alignment.TopEnd).padding(14.dp)
                .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
        )
        Row(
            Modifier.align(if (slot.wide) Alignment.BottomEnd else Alignment.BottomCenter).padding(10.dp)
                .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(22.dp)).padding(horizontal = 2.dp),
        ) {
            EditButton(rememberVectorPainter(if (slot.wide) Icons.Filled.KeyboardArrowUp else Icons.AutoMirrored.Filled.KeyboardArrowLeft),
                stringResource(R.string.move_earlier), canEarlier, onEarlier)
            EditButton(rememberVectorPainter(if (slot.wide) Icons.Filled.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight),
                stringResource(R.string.move_later), canLater, onLater)
            EditButton(painterResource(R.drawable.ic_resize), stringResource(R.string.card_size), true, onSize)
            EditButton(painterResource(if (slot.shown) R.drawable.ic_visibility_off else R.drawable.ic_visibility),
                stringResource(if (slot.shown) R.string.card_hide else R.string.card_show), true, onShow)
        }
    }
}

@Composable
private fun EditButton(icon: Painter, label: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(40.dp)) {
        Icon(icon, label, Modifier.size(22.dp), tint = if (enabled) Color.White else Color.White.copy(alpha = 0.3f))
    }
}

@Composable
private fun CardContent(slot: CardSlot, day: DayHealth, week: ExerciseWeek?, goal: Int, exerciseGoal: Int, editing: Boolean, onClick: () -> Unit) {
    when (slot.card) {
        TodayCard.ACTIVITY -> if (slot.wide) ActivityCard(day, goal, onClick) else {
            val pct = 100 * day.totalSteps / goal.coerceAtLeast(1)
            GradientTile(stringResource(R.string.steps), Gradients.activity, icon = R.drawable.ic_steps,
                value = "%,d".format(day.totalSteps), unit = "", caption = stringResource(R.string.pct_goal_short, pct.coerceAtMost(999)),
                detail = "%.2f km · %,d kcal".format(day.totalKm, day.totalKcal), onClick = onClick) {
                val hourly = IntArray(24).also { a -> day.steps.forEach { a[hourOf(it.time)] += it.steps } }
                if (hourly.any { it > 0 }) BarChart(hourly, Color.White, height = 40.dp)
            }
        }
        TodayCard.HEART -> {
            val hr = day.heartRate
            val last = hr.lastOrNull()
            GradientTile(stringResource(R.string.heart_rate), Gradients.heart, vector = Icons.Filled.Favorite,
                value = last?.value?.toString() ?: "–", unit = "bpm", caption = last?.let { stringResource(R.string.tile_latest, clock(it.time)) },
                detail = if (hr.isEmpty()) stringResource(R.string.no_readings) else stringResource(R.string.hr_range_today, hr.minOf { it.value }, hr.maxOf { it.value }),
                onClick = onClick) {
                if (hr.size > 1) LineChart(hr.takeLast(300), Color.White, height = 40.dp, fullDay = false, showGrid = false, showDots = false)
            }
        }
        TodayCard.SLEEP -> {
            val s = day.sleep
            GradientTile(stringResource(R.string.sleep), Gradients.sleep, icon = R.drawable.ic_moon,
                value = s?.let { duration(it.totalMin).removeSuffix("m") } ?: "–", unit = if (s != null) "m" else "",
                caption = s?.let { stringResource(R.string.last_night) },
                detail = s?.let { "${clock(it.start)} – ${clock(it.end)}" } ?: stringResource(R.string.no_sleep), onClick = onClick) {
                if (s != null && s.stages.isNotEmpty()) StageBar(s.stages, height = 14.dp, colorFor = ::stageColorOnPurple)
            }
        }
        TodayCard.SPO2 -> {
            val s = day.spo2
            val last = s.lastOrNull()
            GradientTile(stringResource(R.string.blood_oxygen), Gradients.spo2, icon = R.drawable.ic_drop,
                value = last?.value?.toString() ?: "–", unit = "%", caption = last?.let { stringResource(R.string.tile_latest, clock(it.time)) },
                detail = if (s.isEmpty()) stringResource(R.string.no_readings) else stringResource(R.string.lowest_pct, s.minOf { it.value }),
                onClick = onClick) {
                if (s.size > 1) LineChart(s, Color.White, height = 40.dp, fixedMin = 80, fixedMax = 100, fullDay = false, showGrid = false, showDots = false)
            }
        }
        TodayCard.STRESS -> {
            val s = day.stress
            val last = s.lastOrNull()
            GradientTile(stringResource(R.string.stress), Gradients.stress, icon = R.drawable.ic_bolt,
                value = last?.value?.toString() ?: "–", unit = last?.let { stressLabel(it.value) } ?: "",
                caption = last?.let { stringResource(R.string.tile_latest, clock(it.time)) },
                detail = if (s.isEmpty()) stringResource(R.string.no_readings) else stringResource(R.string.average_n, s.map { it.value }.average().toInt()),
                onClick = onClick) {
                if (last != null) Gauge(last.value / 100f)
            }
        }
        TodayCard.ENERGY -> {
            val s = day.energy
            val last = s.lastOrNull()
            GradientTile(stringResource(R.string.energy), Gradients.energy, icon = R.drawable.ic_battery,
                value = last?.value?.toString() ?: "–", unit = if (last != null) "/ 100" else "",
                caption = last?.let { stringResource(R.string.tile_latest, clock(it.time)) },
                detail = if (s.isEmpty()) stringResource(R.string.no_readings) else stringResource(R.string.energy_top, s.maxOf { it.value }),
                onClick = onClick) {
                if (last != null) Gauge(last.value / 100f)
            }
        }
        TodayCard.HRV -> AverageTile(stringResource(R.string.hrv), Gradients.hrv, R.drawable.ic_wave, day.hrv, "ms", onClick)
        TodayCard.BREATHING -> AverageTile(stringResource(R.string.breathing), Gradients.breathing, R.drawable.ic_air, day.breathing, "/min", onClick)
        TodayCard.NOISE -> {
            val s = day.noise
            val last = s.lastOrNull()
            GradientTile(stringResource(R.string.noise), Gradients.noise, icon = R.drawable.ic_volume,
                value = last?.value?.toString() ?: "–", unit = "dB", caption = last?.let { stringResource(R.string.tile_latest, clock(it.time)) },
                detail = if (s.isEmpty()) stringResource(R.string.no_readings) else stringResource(R.string.loudest_db, s.maxOf { it.value }),
                onClick = onClick) {
                if (s.size > 1) LineChart(s, Color.White, height = 40.dp, fullDay = false, showGrid = false, showDots = false)
            }
        }
        TodayCard.WATER -> {
            val ctx = LocalContext.current
            val ml = day.water.sumOf { it.value }
            val target = Prefs.waterGoal(ctx)
            Box {
                GradientTile(stringResource(R.string.water), Gradients.water, icon = R.drawable.ic_glass,
                    value = Water.litres(ml), unit = "/ " + stringResource(R.string.litres_n, Water.litres(target)), caption = stringResource(R.string.today_title),
                    detail = if (ml >= target) stringResource(R.string.widget_water_done) else stringResource(R.string.water_left, Water.litres(target - ml)),
                    onClick = onClick, textEnd = 60.dp) {
                    Box(Modifier.padding(end = 60.dp)) { Gauge(ml / target.toFloat()) }
                }
                if (!editing) FilledIconButton(
                    onClick = { Water.tap(ctx) }, modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp).size(48.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.White, contentColor = Gradients.water.last()),
                ) { Icon(painterResource(R.drawable.ic_add), stringResource(R.string.water_add, Prefs.waterSize(ctx))) }
            }
        }
        TodayCard.EXERCISE -> if (slot.wide) WeekCard(week, exerciseGoal, onClick) else {
            val min = week?.weekMin ?: 0
            GradientTile(stringResource(R.string.exercise_title), Gradients.exercise, icon = R.drawable.ic_fitness,
                value = "$min", unit = "/ " + stringResource(R.string.minutes_n, exerciseGoal), caption = stringResource(R.string.this_week_short),
                detail = stringResource(R.string.week_detail_short, week?.todayMin ?: 0, week?.weekSessions ?: 0),
                onClick = onClick) {
                Gauge(min / exerciseGoal.coerceAtLeast(1).toFloat())
            }
        }
    }
}

/** For measurements taken now and then (HRV, breathing): the day's average and range. */
@Composable
private fun AverageTile(title: String, colors: List<Color>, @DrawableRes icon: Int, s: List<dev.wristlink.health.HealthParser.Sample>, unit: String, onClick: () -> Unit) {
    GradientTile(title, colors, icon = icon,
        value = s.takeIf { it.isNotEmpty() }?.let { "${it.map { x -> x.value }.average().toInt()}" } ?: "–", unit = unit,
        caption = if (s.isEmpty()) null else stringResource(R.string.average_today),
        detail = if (s.isEmpty()) stringResource(R.string.no_readings) else stringResource(R.string.range_today, s.minOf { it.value }, s.maxOf { it.value }),
        onClick = onClick) {
        if (s.size > 1) LineChart(s, Color.White, height = 40.dp, fullDay = false, showGrid = false, showDots = false)
    }
}

/** Card filled with a gradient, coloured shadow underneath. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GradientCard(colors: List<Color>, onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    Card(
        onClick = onClick,
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = Color.White),
        modifier = modifier.shadow(10.dp, shape, ambientColor = colors.last(), spotColor = colors.last()),
    ) {
        // fillMaxSize: fill the whole card, not just the content's width (no effect on unbounded height).
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(colors))) { content() }
    }
}

@Composable
private fun ActivityCard(day: DayHealth, goal: Int, onClick: () -> Unit) {
    GradientCard(Gradients.activity, onClick, Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(136.dp), contentAlignment = Alignment.Center) {
                    ActivityRing(day.totalSteps / goal.toFloat(), Color.White, Modifier.size(136.dp), stroke = 13.dp, trackAlpha = 0.25f)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(painterResource(R.drawable.ic_steps), null, Modifier.size(18.dp), tint = OnGradient.text)
                        Text("%,d".format(day.totalSteps), style = MaterialTheme.typography.headlineMedium, color = Color.White)
                        Text(stringResource(R.string.of_steps, "%,d".format(goal)), style = MaterialTheme.typography.labelMedium, color = OnGradient.text)
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                    Chip("%.2f km".format(day.totalKm), stringResource(R.string.distance))
                    Chip("%,d kcal".format(day.totalKcal), stringResource(R.string.calories))
                    Chip("${(100 * day.totalSteps / goal.coerceAtLeast(1)).coerceAtMost(999)}%", stringResource(R.string.of_daily_goal))
                }
            }
            val hourly = IntArray(24).also { a -> day.steps.forEach { a[hourOf(it.time)] += it.steps } }
            if (hourly.any { it > 0 }) {
                Spacer(Modifier.height(16.dp))
                BarChart(hourly, Color.White, height = 44.dp)
            }
        }
    }
}

@Composable
private fun Chip(value: String, label: String) {
    Column(
        Modifier.fillMaxWidth().background(OnGradient.chip, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(value, style = MaterialTheme.typography.titleSmall, color = Color.White)
        Text(label, style = MaterialTheme.typography.labelSmall, color = OnGradient.text)
    }
}

@Composable
private fun GradientTile(
    title: String, colors: List<Color>, @DrawableRes icon: Int? = null, vector: ImageVector? = null,
    value: String, unit: String, caption: String?, detail: String, onClick: () -> Unit,
    /** Keeps the text clear of a button in the corner. */
    textEnd: Dp = 0.dp, chart: @Composable () -> Unit,
) {
    GradientCard(colors, onClick, Modifier.fillMaxWidth().height(190.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).background(Color.White.copy(alpha = 0.22f), CircleShape), contentAlignment = Alignment.Center) {
                    when {
                        icon != null -> Icon(painterResource(icon), null, Modifier.size(19.dp), tint = Color.White)
                        vector != null -> Icon(vector, null, Modifier.size(19.dp), tint = Color.White)
                    }
                }
                Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.labelLarge, color = OnGradient.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, style = MaterialTheme.typography.headlineMedium, color = Color.White)
                if (unit.isNotEmpty()) {
                    Spacer(Modifier.width(4.dp))
                    Text(unit, style = MaterialTheme.typography.labelLarge, color = OnGradient.text, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 4.dp))
                }
            }
            if (caption != null) Text(caption, Modifier.padding(end = textEnd), style = MaterialTheme.typography.labelMedium, color = Color.White, maxLines = 1)
            Text(detail, Modifier.padding(end = textEnd), style = MaterialTheme.typography.bodySmall, color = OnGradient.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            chart()
        }
    }
}

/** 0–1 bar with the filled part in white, on a gradient tile. */
@Composable
private fun Gauge(fraction: Float) {
    Box(Modifier.fillMaxWidth().height(12.dp)) {
        Box(Modifier.fillMaxWidth().height(8.dp).align(Alignment.Center).background(Color.White.copy(alpha = 0.3f), RoundedCornerShape(4.dp)))
        Box(
            Modifier.fillMaxWidth(fraction.coerceIn(0.02f, 1f)).height(8.dp).align(Alignment.CenterStart)
                .background(Color.White, RoundedCornerShape(4.dp))
        )
    }
}
