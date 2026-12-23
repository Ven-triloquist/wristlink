package dev.wristlink.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.wristlink.R
import dev.wristlink.health.Cardio
import dev.wristlink.health.WalkAnalysis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** One kind of activity over the last four weeks. [measured]: its minutes come from heart rate, steps or GPS. */
private class Recent(val title: String, val times: Int, val minutes: Int, val moderate: Int, val hard: Int, val measured: Boolean)

private class Plan(
    val cardio: CardioSummary, val recent: List<Recent>, val step: Cardio.Step, val perWeek: Int,
    val moderate: IntRange?, val hard: IntRange?,
)

private fun loadPlan(ctx: Context): Plan {
    val p = Cardio.profile(ctx)
    val now = System.currentTimeMillis() / 1000
    val done = loadActivities(ctx).filter { !it.breathing && it.start >= now - 28 * 86_400L }
    val recent = done.groupBy { it.title }.map { (title, list) ->
        var mod = 0.0; var hard = 0.0
        list.forEach { a ->
            if (a.hasDetail) WalkAnalysis.analyse(a.route, a.workout, a.start, a.end, p).let { mod += it.moderateMin; hard += it.vigorousMin }
            else mod += a.seconds / 60.0 // a guided workout in the app: counted as moderate, like the weekly goal does
        }
        Recent(title, list.size, list.sumOf { it.seconds } / 60, mod.roundToInt(), hard.roundToInt(), list.any { it.hasDetail })
    }.sortedByDescending { it.moderate + 2 * it.hard }
    // Someone who started last week shouldn't be averaged over four.
    val weeks = done.minOfOrNull { it.start }?.let { ((now - it) / (7 * 86_400.0)).coerceIn(1.0, 4.0) } ?: 1.0
    val mod = (recent.sumOf { it.moderate } / weeks).roundToInt()
    val hard = (recent.sumOf { it.hard } / weeks).roundToInt()
    val hrMax = p.age?.let { WalkAnalysis.maxHrFor(it) }
    val rest = p.restHr
    val known = hrMax != null && rest != null && hrMax > rest
    return Plan(loadCardio(ctx), recent, Cardio.nextStep(mod, hard), mod + 2 * hard,
        if (known) Cardio.moderateRange(hrMax!!, rest!!) else null, if (known) Cardio.hardRange(hrMax!!, rest!!) else null)
}

/** The number, its level, and what is normal for your age. */
@Composable
fun FitnessNumber(c: CardioSummary) {
    val v = c.fitness ?: return
    val levels = LocalContext.current.resources.getStringArray(R.array.fitness_levels)
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("$v", style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.primary)
        Column(Modifier.padding(bottom = 6.dp)) {
            Text(stringResource(R.string.cardio_fitness), style = MaterialTheme.typography.titleSmall)
            Text(c.level?.let { levels[it.ordinal] + " " + stringResource(R.string.cardio_for_you) } ?: stringResource(R.string.cardio_unit),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    val typical = c.typical
    val bounds = c.bounds
    if (typical != null && bounds != null) {
        val next = bounds.firstOrNull { it > v }
        Text(when {
            v < typical.first -> stringResource(R.string.fit_typical_below, typical.first, typical.last, typical.first - v)
            v in typical -> stringResource(R.string.fit_typical_in, typical.first, typical.last)
            else -> stringResource(R.string.fit_typical_above, typical.first, typical.last)
        } + if (next != null) " " + stringResource(R.string.fit_next, levels[bounds.indexOf(next) + 1], next) else "",
            style = MaterialTheme.typography.bodyMedium)
    }
}

/** Cardio fitness: where you stand for your age, what to do next, and what your recent activities did for it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FitnessScreen(refresh: Int, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    var plan by remember { mutableStateOf<Plan?>(null) }
    LaunchedEffect(refresh) { plan = withContext(Dispatchers.IO) { loadPlan(ctx) } }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(R.string.fit_title)) }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
        })
    }) { pad ->
        val p = plan
        if (p == null) { Box(Modifier.fillMaxSize().padding(pad), Alignment.Center) { CircularProgressIndicator() }; return@Scaffold }
        val c = p.cardio
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionCard(stringResource(R.string.fit_now)) {
                Text(stringResource(R.string.fit_what), style = MaterialTheme.typography.bodyMedium)
                if (c.fitness != null) FitnessNumber(c)
                else Text(stringResource(R.string.cardio_none), style = MaterialTheme.typography.bodyMedium, color = muted)
                if (c.needsDetails) Button(onClick = { onOpen("profile") }) { Text(stringResource(R.string.details_needed)) }
            }

            SectionCard(stringResource(R.string.fit_step_title)) {
                Text(if (p.recent.isEmpty()) stringResource(R.string.fit_week_none) else stringResource(R.string.fit_week, p.perWeek),
                    style = MaterialTheme.typography.bodyMedium, color = muted)
                val m = p.moderate; val h = p.hard
                val effort = if (m != null) stringResource(R.string.fit_effort_hr, m.first, m.last) else stringResource(R.string.fit_effort_talk)
                val hardEffort = if (h != null) stringResource(R.string.fit_hard_hr, h.first, h.last) else stringResource(R.string.fit_hard_talk)
                Text(when (p.step) {
                    Cardio.Step.START -> stringResource(R.string.fit_step_start, effort)
                    Cardio.Step.BUILD -> stringResource(R.string.fit_step_build, effort)
                    Cardio.Step.ADD_HARD -> stringResource(R.string.fit_step_hard, hardEffort)
                    Cardio.Step.KEEP -> stringResource(R.string.fit_step_keep, hardEffort)
                }, style = MaterialTheme.typography.bodyLarge)
                Text(when (p.step) {
                    Cardio.Step.START, Cardio.Step.BUILD -> c.fitness?.let { v ->
                        val b = c.bounds
                        val then = if (b != null) ctx.resources.getStringArray(R.array.fitness_levels)[b.indexOfLast { v + 3 >= it } + 1] else null
                        stringResource(R.string.fit_gain_walk) + " " +
                            if (then != null) stringResource(R.string.fit_gain_you_level, v, v + 3, then.lowercase()) else stringResource(R.string.fit_gain_you, v, v + 3)
                    } ?: stringResource(R.string.fit_gain_walk)
                    Cardio.Step.ADD_HARD -> stringResource(R.string.fit_gain_hard)
                    Cardio.Step.KEEP -> stringResource(R.string.fit_gain_keep)
                }, style = MaterialTheme.typography.bodyMedium)
                if (p.step == Cardio.Step.ADD_HARD || p.step == Cardio.Step.KEEP)
                    Button(onClick = { onOpen("workout/cardio_blast") }) { Text(stringResource(R.string.fit_action_cardio)) }
                Text(stringResource(R.string.fit_safety), style = MaterialTheme.typography.bodySmall, color = muted)
            }

            if (p.recent.isNotEmpty()) SectionCard(stringResource(R.string.fit_recent_title)) {
                p.recent.forEach { r ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(r.title + " · " + stringResource(R.string.fit_recent_row, r.times, r.minutes), style = MaterialTheme.typography.titleSmall)
                        val length = r.minutes.coerceAtLeast(1)
                        Text(when {
                            !r.measured -> stringResource(R.string.fit_did_unmeasured)
                            r.hard * 4 >= length -> stringResource(R.string.fit_did_hard, r.hard)
                            (r.moderate + r.hard) * 5 >= length * 2 -> stringResource(R.string.fit_did_moderate, r.moderate, r.hard)
                            else -> stringResource(R.string.fit_did_easy, r.moderate + r.hard)
                        }, style = MaterialTheme.typography.bodyMedium, color = muted)
                    }
                }
            }

            c.bounds?.let { b ->
                SectionCard(stringResource(R.string.fit_bands_title)) {
                    val names = ctx.resources.getStringArray(R.array.fitness_levels)
                    Cardio.Level.entries.reversed().forEach { l ->
                        val i = l.ordinal
                        val mine = l == c.level
                        Row {
                            Text(names[i] + if (mine) " · " + stringResource(R.string.fit_you) else "", Modifier.weight(1f),
                                fontWeight = if (mine) FontWeight.Bold else null, style = MaterialTheme.typography.bodyMedium,
                                color = if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                            Text(when (i) {
                                0 -> stringResource(R.string.fit_under, b[0])
                                b.size -> stringResource(R.string.fit_from, b.last())
                                else -> "${b[i - 1]}–${b[i] - 1}"
                            }, style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"), color = muted)
                        }
                    }
                }
            }

            if (c.fitness != null) SectionCard(stringResource(R.string.fit_sure_title)) {
                Text(if (c.walks > 0) stringResource(R.string.fit_sure_walks, c.walks) else stringResource(R.string.fit_sure_rest, c.rest ?: 0),
                    style = MaterialTheme.typography.bodyMedium)
                if (c.trend.size >= 2) {
                    val color = MaterialTheme.colorScheme.primary
                    Canvas(Modifier.fillMaxWidth().height(56.dp).padding(vertical = 4.dp)) {
                        val lo = c.trend.min() - 1; val hi = c.trend.max() + 1
                        val path = Path()
                        c.trend.forEachIndexed { i, v ->
                            val x = size.width * i / (c.trend.size - 1); val y = size.height * (1 - (v - lo) / (hi - lo))
                            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(path, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                    Text(stringResource(if (c.walks > 0) R.string.cardio_trend_walks else R.string.cardio_trend_weeks) + " · " +
                        stringResource(R.string.fit_trend_hint), style = MaterialTheme.typography.labelSmall, color = muted)
                }
            }
        }
    }
}
