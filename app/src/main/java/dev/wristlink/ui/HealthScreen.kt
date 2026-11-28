package dev.wristlink.ui

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.wristlink.WatchLink
import dev.wristlink.health.HealthDb
import dev.wristlink.health.HealthParser
import dev.wristlink.health.HealthSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Everything stored for one day. */
class DayHealth(
    val steps: List<HealthParser.StepSlot>,
    val heartRate: List<HealthParser.Sample>,
    val spo2: List<HealthParser.Sample>,
    val stress: List<HealthParser.Sample>,
    val hrv: List<HealthParser.Sample>,
    val breathing: List<HealthParser.Sample>,
    val sleep: HealthParser.SleepSession?,
) {
    val totalSteps get() = steps.sumOf { it.steps }
    val totalKm get() = steps.sumOf { it.distanceM } / 1000.0
    val totalKcal get() = steps.sumOf { it.kcal }
}

fun loadDay(ctx: Context, day: LocalDate): DayHealth {
    val db = HealthDb.get(ctx)
    return DayHealth(
        db.steps(day), db.samples(HealthParser.HEART_RATE, day), db.samples(HealthParser.SPO2, day),
        db.samples(HealthParser.STRESS, day), db.samples(HealthParser.HRV, day),
        db.samples(HealthParser.BREATHING, day), db.sleep(day),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HealthScreen(refresh: Int, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var day by remember { mutableStateOf(LocalDate.now()) }
    var data by remember { mutableStateOf<DayHealth?>(null) }
    LaunchedEffect(day, refresh) { data = withContext(Dispatchers.IO) { loadDay(ctx, day) } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Health") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(
                        enabled = WatchLink.state == WatchLink.State.CONNECTED && !HealthSync.running,
                        onClick = { WatchLink.syncHealthNow() },
                    ) { Icon(Icons.Filled.Refresh, "Sync now") }
                },
            )
        },
    ) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = pad.calculateTopPadding() + 4.dp, bottom = pad.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { day = day.minusDays(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous day") }
                    Text(dayLabel(day), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    IconButton(enabled = day < LocalDate.now(), onClick = { day = day.plusDays(1) }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next day")
                    }
                }
                Text(
                    syncLabel(ctx), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth(),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
            val d = data
            if (d == null) return@LazyColumn

            item {
                MetricCard("Steps", "%,d".format(d.totalSteps), "%.2f km · %,d kcal".format(d.totalKm, d.totalKcal)) {
                    val hourly = IntArray(24)
                    d.steps.forEach { hourly[hourOf(it.time)] += it.steps }
                    BarChart(hourly, MaterialTheme.colorScheme.primary)
                    AxisHours()
                }
            }
            item {
                val hr = d.heartRate
                MetricCard(
                    "Heart rate",
                    if (hr.isEmpty()) "–" else "${hr.last().value} bpm",
                    if (hr.isEmpty()) "No data" else "Range ${hr.minOf { it.value }}–${hr.maxOf { it.value }} · avg ${hr.map { it.value }.average().toInt()}",
                ) {
                    if (hr.isNotEmpty()) { LineChart(hr, MaterialTheme.colorScheme.error); AxisHours() }
                }
            }
            item { SleepCard(d.sleep) }
            item {
                val s = d.spo2
                MetricCard("Blood oxygen (SpO2)", if (s.isEmpty()) "–" else "${s.last().value}%",
                    if (s.isEmpty()) "No data" else "Lowest ${s.minOf { it.value }}% · avg ${s.map { it.value }.average().toInt()}%") {
                    if (s.isNotEmpty()) { LineChart(s, MaterialTheme.colorScheme.tertiary, fixedMin = 80, fixedMax = 100); AxisHours() }
                }
            }
            item {
                val s = d.stress
                MetricCard("Stress", if (s.isEmpty()) "–" else "${s.last().value}",
                    if (s.isEmpty()) "No data" else "Avg ${s.map { it.value }.average().toInt()} · max ${s.maxOf { it.value }} (0–100)") {
                    if (s.isNotEmpty()) { LineChart(s, MaterialTheme.colorScheme.secondary, fixedMin = 0, fixedMax = 100); AxisHours() }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SmallStat("HRV", d.hrv.takeIf { it.isNotEmpty() }?.let { "${it.map { s -> s.value }.average().toInt()} ms" } ?: "–", Modifier.weight(1f))
                    SmallStat("Breathing", d.breathing.takeIf { it.isNotEmpty() }?.let { "${it.map { s -> s.value }.average().toInt()} /min" } ?: "–", Modifier.weight(1f))
                }
            }
        }
    }
}

/** Home-screen summary of today; tap opens the Health screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayHealthCard(refresh: Int, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    var d by remember { mutableStateOf<DayHealth?>(null) }
    LaunchedEffect(refresh) { d = withContext(Dispatchers.IO) { loadDay(ctx, LocalDate.now()) } }
    val today = d
    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Today", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickStat("Steps", today?.let { "%,d".format(it.totalSteps) } ?: "–", Modifier.weight(1f))
                QuickStat("Heart rate", today?.heartRate?.lastOrNull()?.let { "${it.value}" } ?: "–", Modifier.weight(1f))
                QuickStat("Sleep", today?.sleep?.let { "%dh%02d".format(it.totalMin / 60, it.totalMin % 60) } ?: "–", Modifier.weight(1f))
            }
            Text(syncLabel(ctx), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun QuickStat(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun dayLabel(day: LocalDate) = when (day) {
    LocalDate.now() -> "Today"
    LocalDate.now().minusDays(1) -> "Yesterday"
    else -> day.format(DateTimeFormatter.ofPattern("EEE d MMM"))
}

private fun syncLabel(ctx: Context): String {
    if (HealthSync.running) return "Syncing with the watch…"
    val last = HealthSync.lastSync(ctx)
    return if (last == 0L) "Not synced yet. Connect the watch to sync."
    else "Synced " + DateUtils.getRelativeTimeSpanString(last, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
}

private fun hourOf(epochS: Long) = Instant.ofEpochSecond(epochS).atZone(ZoneId.systemDefault()).hour

private fun dayFraction(epochS: Long): Float {
    val t = Instant.ofEpochSecond(epochS).atZone(ZoneId.systemDefault())
    return (t.hour * 3600 + t.minute * 60 + t.second) / 86_400f
}

@Composable
private fun MetricCard(title: String, value: String, detail: String, chart: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            chart()
        }
    }
}

@Composable
private fun SmallStat(title: String, value: String, modifier: Modifier) {
    Card(modifier) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun AxisHours() {
    Row(Modifier.fillMaxWidth()) {
        listOf("0:00", "6:00", "12:00", "18:00", "24:00").forEachIndexed { i, s ->
            Text(
                s, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                textAlign = when (i) {
                    0 -> androidx.compose.ui.text.style.TextAlign.Start
                    4 -> androidx.compose.ui.text.style.TextAlign.End
                    else -> androidx.compose.ui.text.style.TextAlign.Center
                },
            )
        }
    }
}

@Composable
private fun BarChart(values: IntArray, color: Color) {
    val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(Modifier.fillMaxWidth().height(96.dp).padding(top = 8.dp)) {
        val slot = size.width / values.size
        val w = slot * 0.62f
        values.forEachIndexed { i, v ->
            val x = i * slot + (slot - w) / 2
            drawRoundRect(track, Offset(x, 0f), Size(w, size.height), CornerRadius(w / 2))
            val h = size.height * v / max
            if (v > 0) drawRoundRect(color, Offset(x, size.height - h), Size(w, h.coerceAtLeast(w)), CornerRadius(w / 2))
        }
    }
}

@Composable
private fun LineChart(points: List<HealthParser.Sample>, color: Color, fixedMin: Int? = null, fixedMax: Int? = null) {
    val lo = fixedMin ?: (points.minOf { it.value } - 5)
    val hi = (fixedMax ?: (points.maxOf { it.value } + 5)).coerceAtLeast(lo + 1)
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(Modifier.fillMaxWidth().height(110.dp).padding(top = 8.dp)) {
        for (k in 0..2) {
            val y = size.height * k / 2
            drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }
        fun pt(s: HealthParser.Sample) = Offset(
            dayFraction(s.time) * size.width,
            size.height * (1 - (s.value - lo).toFloat() / (hi - lo)).coerceIn(0f, 1f),
        )
        val path = Path()
        var prev: HealthParser.Sample? = null
        points.forEach { s ->
            val p = pt(s)
            // Break the line over gaps longer than an hour.
            if (prev == null || s.time - prev!!.time > 3600) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            prev = s
        }
        drawPath(path, color, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
        if (points.size < 40) points.forEach { drawCircle(color, 3.dp.toPx(), pt(it)) }
    }
}

@Composable
private fun SleepCard(s: HealthParser.SleepSession?) {
    val colors = mapOf(
        1 to MaterialTheme.colorScheme.error,      // awake
        2 to MaterialTheme.colorScheme.primary.copy(alpha = 0.55f), // light
        3 to MaterialTheme.colorScheme.primary,     // deep
        4 to MaterialTheme.colorScheme.tertiary,    // REM
    )
    val fmt = DateTimeFormatter.ofPattern("HH:mm")
    fun clock(t: Long) = Instant.ofEpochSecond(t).atZone(ZoneId.systemDefault()).format(fmt)
    MetricCard(
        "Sleep (last night)",
        if (s == null) "–" else "%dh %02dm".format(s.totalMin / 60, s.totalMin % 60),
        if (s == null) "No data. The watch hands sleep out once, so it may have gone to VeryFit."
        else "${clock(s.start)} – ${clock(s.end)}" + if (s.score > 0) " · score ${s.score}" else "",
    ) {
        if (s != null && s.stages.isNotEmpty()) {
            val total = s.stages.sumOf { it.second }.coerceAtLeast(1)
            Row(Modifier.fillMaxWidth().height(22.dp).padding(top = 6.dp).clip(RoundedCornerShape(6.dp))) {
                s.stages.forEach { (stage, minutes) ->
                    if (minutes > 0) Box(
                        Modifier.weight(minutes.toFloat() / total).height(22.dp)
                            .background(colors[stage] ?: MaterialTheme.colorScheme.outline)
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf(1 to s.awakeMin, 2 to s.lightMin, 3 to s.deepMin, 4 to s.remMin).forEach { (stage, minutes) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).background(colors.getValue(stage), CircleShape))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "${listOf("", "Awake", "Light", "Deep", "REM")[stage]} ${minutes}m",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }
}
