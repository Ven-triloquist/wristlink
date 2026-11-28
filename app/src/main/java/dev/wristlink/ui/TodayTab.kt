package dev.wristlink.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.wristlink.Prefs
import dev.wristlink.WatchLink
import dev.wristlink.health.HealthSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Dashboard: activity ring for steps, then one tile per measurement. */
@Composable
fun TodayTab(refresh: Int, modifier: Modifier, onOpenDetails: () -> Unit, onOpenWatch: () -> Unit) {
    val ctx = LocalContext.current
    var d by remember { mutableStateOf<DayHealth?>(null) }
    LaunchedEffect(refresh) { d = withContext(Dispatchers.IO) { loadDay(ctx, LocalDate.now()) } }
    val connected = WatchLink.state == WatchLink.State.CONNECTED
    val goal = Prefs.stepGoal(ctx)

    LazyColumn(
        modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Today", style = MaterialTheme.typography.displaySmall)
                    Text(
                        LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM")) + " · " + syncLabel(ctx),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (HealthSync.running) CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                else FilledTonalIconButton(enabled = connected, onClick = { WatchLink.syncHealthNow() }) {
                    Icon(Icons.Filled.Refresh, "Sync now")
                }
            }
        }

        if (!connected) item {
            Card(
                onClick = onOpenWatch, modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Watch not connected", style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text("Showing what was synced last. Tap to check the watch.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
        }

        val day = d ?: return@LazyColumn

        item { ActivityCard(day, goal, onOpenDetails) }

        item {
            TileRow(
                {
                    val hr = day.heartRate
                    MetricTile("Heart rate", MetricColors.heart, hr.lastOrNull()?.value?.toString() ?: "–", "bpm",
                        if (hr.isEmpty()) "No readings yet" else "${hr.minOf { it.value }}–${hr.maxOf { it.value }} today",
                        onOpenDetails) {
                        if (hr.size > 1) LineChart(hr.takeLast(300), MetricColors.heart, height = 44.dp, fullDay = false, showGrid = false)
                    }
                },
                {
                    val s = day.sleep
                    MetricTile("Sleep", MetricColors.sleep, s?.let { "${it.totalMin / 60}h %02d".format(it.totalMin % 60) } ?: "–",
                        if (s != null) "m" else "", s?.let { "${clock(it.start)} – ${clock(it.end)}" } ?: "No sleep recorded",
                        onOpenDetails) {
                        if (s != null && s.stages.isNotEmpty()) Box(Modifier.padding(top = 14.dp)) { StageBar(s.stages, height = 16.dp) }
                    }
                },
            )
        }
        item {
            TileRow(
                {
                    val s = day.spo2
                    MetricTile("Blood oxygen", MetricColors.spo2, s.lastOrNull()?.value?.toString() ?: "–", "%",
                        if (s.isEmpty()) "No readings yet" else "Lowest ${s.minOf { it.value }}%", onOpenDetails) {
                        if (s.size > 1) LineChart(s, MetricColors.spo2, height = 44.dp, fixedMin = 85, fixedMax = 100, fullDay = false, showGrid = false)
                    }
                },
                {
                    val s = day.stress
                    val v = s.lastOrNull()?.value
                    MetricTile("Stress", MetricColors.stress, v?.toString() ?: "–", v?.let { stressLabel(it) } ?: "",
                        if (s.isEmpty()) "No readings yet" else "Average ${s.map { it.value }.average().toInt()}", onOpenDetails) {
                        if (v != null) StressGauge(v)
                    }
                },
            )
        }
        item {
            TileRow(
                {
                    MetricTile("HRV", MetricColors.hrv, day.hrv.takeIf { it.isNotEmpty() }?.let { "${it.map { s -> s.value }.average().toInt()}" } ?: "–",
                        "ms", "Heart rate variability", onOpenDetails) {}
                },
                {
                    MetricTile("Breathing", MetricColors.breathing,
                        day.breathing.takeIf { it.isNotEmpty() }?.let { "${it.map { s -> s.value }.average().toInt()}" } ?: "–",
                        "/min", "During sleep", onOpenDetails) {}
                },
            )
        }
        item {
            Text(
                "Data comes from your watch and stays on this phone.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActivityCard(day: DayHealth, goal: Int, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(140.dp), contentAlignment = Alignment.Center) {
                ActivityRing(day.totalSteps / goal.toFloat(), MetricColors.steps, Modifier.size(140.dp), stroke = 14.dp)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("%,d".format(day.totalSteps), style = MaterialTheme.typography.headlineMedium)
                    Text("of %,d".format(goal), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.width(20.dp))
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Activity", style = MaterialTheme.typography.titleMedium)
                RingStat("Distance", "%.2f km".format(day.totalKm), MetricColors.steps)
                RingStat("Calories", "%,d kcal".format(day.totalKcal), MetricColors.heart)
                RingStat("Goal", "${(100 * day.totalSteps / goal.coerceAtLeast(1)).coerceAtMost(999)}%", MetricColors.battery)
            }
        }
        val hourly = IntArray(24).also { a -> day.steps.forEach { a[hourOf(it.time)] += it.steps } }
        if (hourly.any { it > 0 }) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
                BarChart(hourly, MetricColors.steps, height = 48.dp)
                Spacer(Modifier.height(4.dp))
                AxisHours()
            }
        }
    }
}

@Composable
private fun RingStat(label: String, value: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Spacer(Modifier.width(8.dp))
        Column {
            Text(value, style = MaterialTheme.typography.titleSmall)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TileRow(left: @Composable () -> Unit, right: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.weight(1f)) { left() }
        Box(Modifier.weight(1f)) { right() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MetricTile(
    title: String, color: Color, value: String, unit: String, detail: String,
    onClick: () -> Unit, chart: @Composable () -> Unit,
) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth().height(172.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(color, CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, style = MaterialTheme.typography.headlineMedium)
                if (unit.isNotEmpty()) {
                    Spacer(Modifier.width(4.dp))
                    Text(unit, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp))
                }
            }
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Spacer(Modifier.weight(1f))
            chart()
        }
    }
}

/** Horizontal 0–100 gauge from calm to high with a marker at the value. */
@Composable
private fun StressGauge(v: Int) {
    Column(Modifier.padding(top = 10.dp)) {
        Box(
            Modifier.fillMaxWidth().height(10.dp)
                .background(
                    Brush.horizontalGradient(listOf(MetricColors.hrv, MetricColors.stress, MetricColors.heart)),
                    RoundedCornerShape(5.dp),
                )
        ) {
            Box(
                Modifier.fillMaxWidth(v.coerceIn(0, 100) / 100f).height(10.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Box(Modifier.size(14.dp).background(Color.White, CircleShape).padding(3.dp).background(MetricColors.stress, CircleShape))
            }
        }
    }
}
