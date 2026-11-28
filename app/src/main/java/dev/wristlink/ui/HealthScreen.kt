package dev.wristlink.ui

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.wristlink.R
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
    val activeKcal get() = steps.sumOf { it.activeKcal }
    val isEmpty get() = steps.isEmpty() && heartRate.isEmpty() && spo2.isEmpty() && stress.isEmpty() && sleep == null
}

fun loadDay(ctx: Context, day: LocalDate): DayHealth {
    val db = HealthDb.get(ctx)
    return DayHealth(
        db.steps(day), db.samples(HealthParser.HEART_RATE, day), db.samples(HealthParser.SPO2, day),
        db.samples(HealthParser.STRESS, day), db.samples(HealthParser.HRV, day),
        db.samples(HealthParser.BREATHING, day), db.sleep(day),
    )
}

fun syncLabel(ctx: Context): String {
    if (HealthSync.running) return ctx.getString(R.string.syncing)
    val last = HealthSync.lastSync(ctx)
    return if (last == 0L) ctx.getString(R.string.not_synced)
    else ctx.getString(R.string.synced_ago, DateUtils.getRelativeTimeSpanString(last, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS))
}

fun clock(epochS: Long): String =
    Instant.ofEpochSecond(epochS).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))

fun duration(minutes: Int) = if (minutes >= 60) "%dh %02dm".format(minutes / 60, minutes % 60) else "${minutes}m"

/** Day view with every measurement and a chart for each. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HealthScreen(refresh: Int, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var day by remember { mutableStateOf(LocalDate.now()) }
    var data by remember { mutableStateOf<DayHealth?>(null) }
    LaunchedEffect(day, refresh) { data = withContext(Dispatchers.IO) { loadDay(ctx, day) } }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(stringResource(R.string.health_details)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
                actions = {
                    IconButton(
                        enabled = WatchLink.state == WatchLink.State.CONNECTED && !HealthSync.running,
                        onClick = { WatchLink.syncHealthNow() },
                    ) { Icon(Icons.Filled.Refresh, stringResource(R.string.sync_now)) }
                },
            )
        },
    ) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { day = day.minusDays(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.previous_day)) }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(dayLabel(day), style = MaterialTheme.typography.titleMedium)
                        Text(syncLabel(ctx), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(enabled = day < LocalDate.now(), onClick = { day = day.plusDays(1) }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.next_day))
                    }
                }
            }
            val d = data ?: return@LazyColumn
            if (d.isEmpty) item {
                Text(
                    stringResource(R.string.no_data_day), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(32.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (d.steps.isNotEmpty()) item {
                DetailCard(stringResource(R.string.steps), MetricColors.steps, "%,d".format(d.totalSteps), stringResource(R.string.steps_unit),
                    stringResource(R.string.steps_detail, "%.2f".format(d.totalKm), "%,d".format(d.totalKcal), "%,d".format(d.activeKcal))) {
                    val hourly = IntArray(24)
                    d.steps.forEach { hourly[hourOf(it.time)] += it.steps }
                    BarChart(hourly, MetricColors.steps)
                    AxisHours()
                }
            }
            if (d.heartRate.isNotEmpty()) item {
                val hr = d.heartRate
                DetailCard(stringResource(R.string.heart_rate), MetricColors.heart, "${hr.last().value}", "bpm",
                    stringResource(R.string.hr_detail, hr.minOf { it.value }, hr.maxOf { it.value }, hr.map { it.value }.average().toInt())) {
                    LineChart(hr, MetricColors.heart); AxisHours()
                }
            }
            d.sleep?.let { s ->
                item {
                    DetailCard(stringResource(R.string.sleep), MetricColors.sleep, duration(s.totalMin), "",
                        "${clock(s.start)} – ${clock(s.end)}" + if (s.score > 0) stringResource(R.string.sleep_score, s.score) else "") {
                        if (s.stages.isNotEmpty()) StageBar(s.stages)
                        StageLegend(s)
                    }
                }
            }
            if (d.spo2.isNotEmpty()) item {
                val s = d.spo2
                DetailCard(stringResource(R.string.blood_oxygen), MetricColors.spo2, "${s.last().value}", "%",
                    stringResource(R.string.spo2_detail, s.minOf { it.value }, s.map { it.value }.average().toInt())) {
                    LineChart(s, MetricColors.spo2, fixedMin = 80, fixedMax = 100); AxisHours()
                }
            }
            if (d.stress.isNotEmpty()) item {
                val s = d.stress
                DetailCard(stringResource(R.string.stress), MetricColors.stress, "${s.last().value}", stressLabel(s.last().value),
                    stringResource(R.string.stress_detail, s.map { it.value }.average().toInt(), s.maxOf { it.value })) {
                    LineChart(s, MetricColors.stress, fixedMin = 0, fixedMax = 100); AxisHours()
                }
            }
            if (d.hrv.isNotEmpty()) item {
                val s = d.hrv
                DetailCard(stringResource(R.string.hrv_long), MetricColors.hrv, "${s.map { it.value }.average().toInt()}", "ms",
                    stringResource(R.string.hrv_detail, s.size)) { LineChart(s, MetricColors.hrv); AxisHours() }
            }
            if (d.breathing.isNotEmpty()) item {
                val s = d.breathing
                DetailCard(stringResource(R.string.breathing_rate), MetricColors.breathing, "${s.map { it.value }.average().toInt()}", "/min",
                    stringResource(R.string.during_sleep)) { LineChart(s, MetricColors.breathing); AxisHours() }
            }
        }
    }
}

@Composable
fun stressLabel(v: Int) = stringResource(
    when {
        v < 30 -> R.string.stress_relaxed
        v < 60 -> R.string.stress_normal
        v < 80 -> R.string.stress_medium
        else -> R.string.stress_high
    }
)

@Composable
private fun dayLabel(day: LocalDate) = when (day) {
    LocalDate.now() -> stringResource(R.string.today_title)
    LocalDate.now().minusDays(1) -> stringResource(R.string.yesterday)
    else -> day.format(DateTimeFormatter.ofPattern("EEEE d MMMM"))
}

@Composable
private fun DetailCard(title: String, color: Color, value: String, unit: String, detail: String, chart: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(color, CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, style = bigNumber)
                if (unit.isNotEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    Text(unit, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 5.dp))
                }
            }
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.size(2.dp))
            chart()
        }
    }
}

@Composable
fun StageLegend(s: HealthParser.SleepSession) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf(3 to s.deepMin, 2 to s.lightMin, 4 to s.remMin, 1 to s.awakeMin).forEach { (stage, minutes) ->
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(stageColor(stage), CircleShape))
                    Spacer(Modifier.width(4.dp))
                    Text(stageName(stage), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(duration(minutes), style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}
