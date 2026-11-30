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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.wristlink.Prefs
import dev.wristlink.R
import dev.wristlink.WatchLink
import dev.wristlink.health.HealthSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val White70 = Color.White.copy(alpha = 0.78f)

/** Dashboard: a bright activity card for steps, then a colour tile per measurement. */
@Composable
fun TodayTab(refresh: Int, modifier: Modifier, onOpenMetric: (Metric) -> Unit, onOpenWatch: () -> Unit, onOpenExercise: () -> Unit) {
    val ctx = LocalContext.current
    var d by remember { mutableStateOf<DayHealth?>(null) }
    var week by remember { mutableStateOf<ExerciseWeek?>(null) }
    LaunchedEffect(refresh) {
        d = withContext(Dispatchers.IO) { loadDay(ctx, LocalDate.now()) }
        week = withContext(Dispatchers.IO) { loadExerciseWeek(ctx) }
    }
    val connected = WatchLink.state == WatchLink.State.CONNECTED
    val goal = Prefs.stepGoal(ctx)

    LazyColumn(
        modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.today_title), style = MaterialTheme.typography.displaySmall)
                    Text(
                        LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM")) + " · " +
                            if (HealthSync.running) stringResource(R.string.syncing_short) else syncLabel(ctx).replaceFirstChar { it.lowercase() },
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (HealthSync.running) CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                else FilledTonalIconButton(enabled = connected, onClick = { WatchLink.syncHealthNow() }) {
                    Icon(Icons.Filled.Refresh, stringResource(R.string.sync_now))
                }
            }
        }

        if (!connected) item {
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

        val day = d ?: return@LazyColumn

        item { ActivityCard(day, goal) { onOpenMetric(Metric.STEPS) } }

        item {
            TileRow(
                {
                    val hr = day.heartRate
                    GradientTile(stringResource(R.string.heart_rate), Gradients.heart, vector = Icons.Filled.Favorite,
                        value = hr.lastOrNull()?.value?.toString() ?: "–", unit = "bpm",
                        detail = if (hr.isEmpty()) stringResource(R.string.no_readings) else stringResource(R.string.hr_range_today, hr.minOf { it.value }, hr.maxOf { it.value }),
                        onClick = { onOpenMetric(Metric.HEART) }) {
                        if (hr.size > 1) LineChart(hr.takeLast(300), Color.White, height = 40.dp, fullDay = false, showGrid = false, showDots = false)
                    }
                },
                {
                    val s = day.sleep
                    GradientTile(stringResource(R.string.sleep), Gradients.sleep, icon = R.drawable.ic_moon,
                        value = s?.let { "${it.totalMin / 60}h %02d".format(it.totalMin % 60) } ?: "–", unit = if (s != null) "m" else "",
                        detail = s?.let { "${clock(it.start)} – ${clock(it.end)}" } ?: stringResource(R.string.no_sleep),
                        onClick = { onOpenMetric(Metric.SLEEP) }) {
                        if (s != null && s.stages.isNotEmpty()) StageBar(s.stages, height = 14.dp, colorFor = ::stageColorOnPurple)
                    }
                },
            )
        }
        item {
            TileRow(
                {
                    val s = day.spo2
                    GradientTile(stringResource(R.string.blood_oxygen), Gradients.spo2, icon = R.drawable.ic_drop,
                        value = s.lastOrNull()?.value?.toString() ?: "–", unit = "%",
                        detail = if (s.isEmpty()) stringResource(R.string.no_readings) else stringResource(R.string.lowest_pct, s.minOf { it.value }),
                        onClick = { onOpenMetric(Metric.SPO2) }) {
                        if (s.size > 1) LineChart(s, Color.White, height = 40.dp, fixedMin = 80, fixedMax = 100, fullDay = false, showGrid = false, showDots = false)
                    }
                },
                {
                    val s = day.stress
                    val v = s.lastOrNull()?.value
                    GradientTile(stringResource(R.string.stress), Gradients.stress, icon = R.drawable.ic_bolt,
                        value = v?.toString() ?: "–", unit = v?.let { stressLabel(it) } ?: "",
                        detail = if (s.isEmpty()) stringResource(R.string.no_readings) else stringResource(R.string.average_n, s.map { it.value }.average().toInt()),
                        onClick = { onOpenMetric(Metric.STRESS) }) {
                        if (v != null) StressGauge(v)
                    }
                },
            )
        }
        item {
            TileRow(
                {
                    GradientTile(stringResource(R.string.hrv), Gradients.hrv, icon = R.drawable.ic_wave,
                        value = day.hrv.takeIf { it.isNotEmpty() }?.let { "${it.map { s -> s.value }.average().toInt()}" } ?: "–",
                        unit = "ms", detail = stringResource(R.string.hrv_long), onClick = { onOpenMetric(Metric.HRV) }) {}
                },
                {
                    GradientTile(stringResource(R.string.breathing), Gradients.breathing, icon = R.drawable.ic_air,
                        value = day.breathing.takeIf { it.isNotEmpty() }?.let { "${it.map { s -> s.value }.average().toInt()}" } ?: "–",
                        unit = "/min", detail = stringResource(R.string.during_sleep), onClick = { onOpenMetric(Metric.BREATHING) }) {}
                },
            )
        }
        item {
            TileRow(
                {
                    val s = day.noise
                    GradientTile(stringResource(R.string.noise), Gradients.noise, icon = R.drawable.ic_volume,
                        value = s.lastOrNull()?.value?.toString() ?: "–", unit = "dB",
                        detail = if (s.isEmpty()) stringResource(R.string.no_readings) else stringResource(R.string.loudest_db, s.maxOf { it.value }),
                        onClick = { onOpenMetric(Metric.NOISE) }) {
                        if (s.size > 1) LineChart(s, Color.White, height = 40.dp, fullDay = false, showGrid = false, showDots = false)
                    }
                },
                { Spacer(Modifier.height(0.dp)) },
            )
        }
        item { WeekCard(week, Prefs.exerciseGoal(ctx), onOpenExercise) }
        item {
            Text(
                stringResource(R.string.data_local),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
        }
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
                        Icon(painterResource(R.drawable.ic_steps), null, Modifier.size(18.dp), tint = White70)
                        Text("%,d".format(day.totalSteps), style = MaterialTheme.typography.headlineMedium, color = Color.White)
                        Text(stringResource(R.string.of_steps, "%,d".format(goal)), style = MaterialTheme.typography.labelMedium, color = White70)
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
        Modifier.fillMaxWidth().background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(value, style = MaterialTheme.typography.titleSmall, color = Color.White)
        Text(label, style = MaterialTheme.typography.labelSmall, color = White70)
    }
}

@Composable
private fun TileRow(left: @Composable () -> Unit, right: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.weight(1f)) { left() }
        Box(Modifier.weight(1f)) { right() }
    }
}

@Composable
private fun GradientTile(
    title: String, colors: List<Color>, @DrawableRes icon: Int? = null, vector: ImageVector? = null,
    value: String, unit: String, detail: String, onClick: () -> Unit, chart: @Composable () -> Unit,
) {
    GradientCard(colors, onClick, Modifier.fillMaxWidth().height(176.dp)) {
        Column(Modifier.padding(16.dp)) {
            Box(Modifier.size(36.dp).background(Color.White.copy(alpha = 0.22f), CircleShape), contentAlignment = Alignment.Center) {
                when {
                    icon != null -> Icon(painterResource(icon), null, Modifier.size(20.dp), tint = Color.White)
                    vector != null -> Icon(vector, null, Modifier.size(20.dp), tint = Color.White)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(title, style = MaterialTheme.typography.labelLarge, color = White70)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, style = MaterialTheme.typography.headlineMedium, color = Color.White)
                if (unit.isNotEmpty()) {
                    Spacer(Modifier.width(4.dp))
                    Text(unit, style = MaterialTheme.typography.labelLarge, color = White70, modifier = Modifier.padding(bottom = 4.dp))
                }
            }
            Text(detail, style = MaterialTheme.typography.bodySmall, color = White70, maxLines = 1)
            Spacer(Modifier.weight(1f))
            chart()
        }
    }
}

/** 0–100 gauge with a marker at the value, on the amber tile. */
@Composable
private fun StressGauge(v: Int) {
    Box(Modifier.fillMaxWidth().height(12.dp)) {
        Box(Modifier.fillMaxWidth().height(8.dp).align(Alignment.Center).background(Color.White.copy(alpha = 0.3f), RoundedCornerShape(4.dp)))
        Box(
            Modifier.fillMaxWidth(v.coerceIn(2, 100) / 100f).height(8.dp).align(Alignment.CenterStart)
                .background(Color.White, RoundedCornerShape(4.dp))
        )
    }
}
