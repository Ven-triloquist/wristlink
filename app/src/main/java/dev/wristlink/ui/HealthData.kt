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
    val noise: List<HealthParser.Sample>,
    val energy: List<HealthParser.Sample>,
    val sleep: HealthParser.SleepSession?,
    val water: List<HealthParser.Sample>,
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
        db.samples(HealthParser.BREATHING, day), db.samples(HealthParser.NOISE, day),
        db.samples(HealthParser.ENERGY, day), db.sleep(day), db.samples(HealthParser.WATER, day),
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

/** "7h 32m", in Dutch "7u 32m". */
fun duration(minutes: Int): String {
    if (minutes < 60) return "${minutes}m"
    val h = if (java.util.Locale.getDefault().language == "nl") "u" else "h"
    return "%d%s %02dm".format(minutes / 60, h, minutes % 60)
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
