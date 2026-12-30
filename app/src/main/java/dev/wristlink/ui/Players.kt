package dev.wristlink.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.wristlink.Prefs
import dev.wristlink.R
import dev.wristlink.exercise.Coach
import dev.wristlink.exercise.ExerciseFigure
import dev.wristlink.exercise.Library
import dev.wristlink.health.HealthDb
import kotlinx.coroutines.delay
import kotlin.math.ceil


/** Keeps the screen on while a guided session is shown. */
@Composable
fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

private enum class StepKind { READY, WORK, REST }

private class Step(val kind: StepKind, val ex: Library.Exercise, val seconds: Int, val number: Int)

private fun buildSteps(w: Library.Workout): List<Step> {
    val exs = w.exercises()
    if (exs.isEmpty()) return emptyList()
    val total = exs.size * w.rounds
    val out = mutableListOf(Step(StepKind.READY, exs[0], 5, 1))
    var n = 0
    repeat(w.rounds) {
        exs.forEach { e ->
            n++
            out += Step(StepKind.WORK, e, w.workSec, n)
            if (n < total && w.restSec > 0) out += Step(StepKind.REST, exs[n % exs.size], w.restSec, n + 1)
        }
    }
    return out
}

/** Cue switches (voice, beeps/vibration, watch) shown on the players. */
@Composable
private fun CueToggles() {
    val ctx = LocalContext.current
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        CueToggle(R.drawable.ic_volume, stringResource(R.string.cue_voice), Prefs.cueVoice(ctx)) { Prefs.setCueVoice(ctx, it) }
        CueToggle(R.drawable.ic_beep, stringResource(R.string.cue_sound), Prefs.cueSound(ctx)) { Prefs.setCueSound(ctx, it) }
        CueToggle(R.drawable.ic_watch, stringResource(R.string.cue_watch), Prefs.cueWatch(ctx)) { Prefs.setCueWatch(ctx, it) }
    }
}

@Composable
private fun CueToggle(@DrawableRes icon: Int, label: String, on: Boolean, set: (Boolean) -> Unit) {
    IconButton(
        onClick = { set(!on) },
        modifier = Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = if (on) 0.28f else 0.08f)),
    ) {
        Icon(painterResource(icon), label, Modifier.size(20.dp), tint = Color.White.copy(alpha = if (on) 1f else 0.45f))
    }
}

@Composable
private fun RoundControl(@DrawableRes icon: Int?, label: String, big: Boolean = false, onClick: () -> Unit) {
    val s = if (big) 76.dp else 56.dp
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(s).clip(CircleShape).background(Color.White.copy(alpha = if (big) 1f else 0.2f)),
    ) {
        val tint = if (big) Ink else Color.White
        if (icon != null) Icon(painterResource(icon), label, Modifier.size(if (big) 36.dp else 26.dp), tint = tint)
        else Icon(Icons.Filled.PlayArrow, label, Modifier.size(40.dp), tint = tint)
    }
}

private fun mmss(seconds: Int) = "%d:%02d".format(seconds / 60, seconds % 60)

/**
 * A workout or breathing exercise is going on, with something to lose when another page opens.
 * True until the player says otherwise: after a restart it isn't drawn yet when a waiting page wants to open.
 */
internal val sessionBusy = mutableStateOf(true)

@Composable
private fun Busy(busy: Boolean) = DisposableEffect(busy) { sessionBusy.value = busy; onDispose { sessionBusy.value = true } }

/** Guided workout: a figure per exercise, countdown, rest breaks and spoken cues. */
@Composable
fun WorkoutPlayer(workout: Library.Workout, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val steps = remember(workout.id) { buildSteps(workout) }
    val coach = remember { Coach(ctx) }
    DisposableEffect(Unit) { onDispose { coach.release() } }
    KeepScreenOn()

    var index by rememberSaveable { mutableIntStateOf(0) }
    var elapsed by rememberSaveable { mutableLongStateOf(0L) }
    var activeMs by rememberSaveable { mutableLongStateOf(0L) }
    var paused by rememberSaveable { mutableStateOf(false) }
    var finished by rememberSaveable { mutableStateOf(false) }
    var saved by rememberSaveable { mutableStateOf(false) }
    var confirmStop by remember { mutableStateOf(false) }
    val startedAt = rememberSaveable { System.currentTimeMillis() / 1000 }
    val gradient = Gradients.forCategory(workout.category)
    Busy(!finished)

    fun save() {
        if (saved || activeMs < 30_000) return
        saved = true
        HealthDb.get(ctx).addSession(startedAt, "workout", workout.id, (activeMs / 1000).toInt())
    }

    fun announce(step: Step) {
        val name = step.ex.text(ctx).name
        when (step.kind) {
            StepKind.READY -> coach.speak(ctx.getString(R.string.cue_ready, name))
            StepKind.WORK -> {
                coach.speak(ctx.getString(R.string.cue_work, name, step.seconds))
                coach.buzz()
                coach.watch(name, ctx.getString(R.string.seconds_n, step.seconds))
            }
            StepKind.REST -> coach.speak(ctx.getString(R.string.cue_rest, name))
        }
    }

    LaunchedEffect(index, paused, finished) {
        if (paused || finished || steps.isEmpty()) return@LaunchedEffect
        val step = steps[index]
        if (elapsed == 0L) announce(step)
        var last = SystemClock.elapsedRealtime()
        var lastSec = ceil((step.seconds * 1000L - elapsed) / 1000.0).toInt()
        while (true) {
            delay(50)
            val now = SystemClock.elapsedRealtime()
            val dt = now - last
            last = now
            val half = step.seconds * 500L
            val before = step.seconds * 1000L - elapsed
            elapsed += dt
            if (step.kind == StepKind.WORK) activeMs += dt
            val remain = step.seconds * 1000L - elapsed
            if (step.kind == StepKind.WORK && step.seconds >= 30 && before > half && remain <= half) coach.speak(ctx.getString(R.string.cue_halfway))
            val sec = ceil(remain / 1000.0).toInt()
            if (sec != lastSec) { lastSec = sec; if (sec in 1..3) coach.beep() }
            if (remain <= 0) {
                coach.beep(long = true)
                if (index >= steps.lastIndex) {
                    finished = true
                    save()
                    coach.speak(ctx.getString(R.string.cue_done))
                    coach.watch(workout.name(ctx), ctx.getString(R.string.workout_done))
                } else {
                    elapsed = 0L
                    index++
                }
                break
            }
        }
    }

    BackHandler { if (finished) onClose() else confirmStop = true }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(gradient))) {
        if (steps.isEmpty()) return@Box
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { if (finished) onClose() else confirmStop = true }) {
                    Icon(Icons.Filled.Close, stringResource(R.string.close), tint = Color.White)
                }
                Text(workout.name(ctx), style = MaterialTheme.typography.titleMedium, color = Color.White,
                    modifier = Modifier.weight(1f), maxLines = 1)
                CueToggles()
            }

            if (finished) {
                Finished(
                    stringResource(R.string.workout_done),
                    stringResource(R.string.workout_done_detail, (activeMs / 60_000).toInt().coerceAtLeast(1), steps.count { it.kind == StepKind.WORK }),
                    onClose,
                )
                return@Column
            }

            val step = steps[index]
            val workCount = steps.count { it.kind == StepKind.WORK }
            val doneSoFar = steps.take(index).sumOf { it.seconds } + elapsed / 1000f
            val totalSec = steps.sumOf { it.seconds }.toFloat()
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.exercise_n_of, step.number.coerceAtMost(workCount), workCount),
                style = MaterialTheme.typography.labelLarge, color = OnGradient.text)
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { (doneSoFar / totalSec).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = Color.White, trackColor = Color.White.copy(alpha = 0.25f),
            )
            Spacer(Modifier.height(16.dp))

            Box(
                Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(32.dp)).background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                ExerciseFigure(step.ex, Modifier.fillMaxSize().padding(20.dp), gradient.last(),
                    running = !paused)
                if (step.kind != StepKind.WORK) {
                    Text(
                        stringResource(if (step.kind == StepKind.READY) R.string.up_first else R.string.up_next),
                        style = MaterialTheme.typography.labelLarge, color = gradient.last(),
                        modifier = Modifier.align(Alignment.TopStart).padding(16.dp)
                            .background(gradient.first().copy(alpha = 0.15f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            val remainSec = ceil((step.seconds * 1000L - elapsed) / 1000.0).toInt().coerceAtLeast(0)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        when (step.kind) {
                            StepKind.READY -> stringResource(R.string.get_ready)
                            StepKind.REST -> stringResource(R.string.rest)
                            StepKind.WORK -> step.ex.text(ctx).name
                        },
                        style = MaterialTheme.typography.headlineMedium, color = Color.White, maxLines = 2,
                    )
                    Text(
                        if (step.kind == StepKind.WORK) step.ex.text(ctx).steps.getOrNull(1) ?: step.ex.text(ctx).tip
                        else step.ex.text(ctx).name,
                        style = MaterialTheme.typography.bodyMedium, color = OnGradient.text, maxLines = 3,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
                    ActivityRing(remainSec / step.seconds.toFloat(), Color.White, Modifier.size(104.dp), stroke = 9.dp, trackAlpha = 0.25f)
                    Text("$remainSec", fontSize = 38.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RoundControl(R.drawable.ic_skip_previous, stringResource(R.string.previous)) {
                    if (elapsed > 3000 || index == 0) elapsed = 0L else { index--; elapsed = 0L }
                }
                RoundControl(if (paused) null else R.drawable.ic_pause, stringResource(if (paused) R.string.resume else R.string.pause), big = true) {
                    paused = !paused
                }
                RoundControl(R.drawable.ic_skip_next, stringResource(R.string.next)) {
                    if (index < steps.lastIndex) { index++; elapsed = 0L }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (confirmStop) {
        AlertDialog(
            onDismissRequest = { confirmStop = false },
            title = { Text(stringResource(R.string.stop_workout)) },
            text = { Text(stringResource(R.string.stop_workout_detail)) },
            confirmButton = { TextButton(onClick = { confirmStop = false; save(); onClose() }) { Text(stringResource(R.string.stop)) } },
            dismissButton = { TextButton(onClick = { confirmStop = false }) { Text(stringResource(R.string.keep_going)) } },
        )
    }
}

@Composable
private fun Finished(title: String, detail: String, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(112.dp).background(Color.White.copy(alpha = 0.25f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Check, null, Modifier.size(64.dp), tint = Color.White)
        }
        Spacer(Modifier.height(24.dp))
        Text(title, style = MaterialTheme.typography.headlineMedium, color = Color.White, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(detail, style = MaterialTheme.typography.bodyLarge, color = OnGradient.text, textAlign = TextAlign.Center)
        Spacer(Modifier.height(32.dp))
        Button(
            onClick = onClose,
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Ink),
        ) { Text(stringResource(R.string.done), modifier = Modifier.padding(horizontal = 24.dp)) }
    }
}

// ---------------- breathing ----------------

private fun phaseLabel(p: Library.Phase) = when (p) {
    Library.Phase.IN -> R.string.breathe_in
    Library.Phase.IN2 -> R.string.breathe_in_more
    Library.Phase.HOLD, Library.Phase.HOLD_OUT -> R.string.hold
    Library.Phase.OUT -> R.string.breathe_out
}

/** Guided breathing: a circle that grows and shrinks with each phase. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BreathingPlayer(b: Library.Breathing, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val coach = remember { Coach(ctx) }
    DisposableEffect(Unit) { onDispose { coach.release() } }
    KeepScreenOn()

    var minutes by rememberSaveable { mutableIntStateOf(b.minutes) }
    var started by rememberSaveable { mutableStateOf(false) }
    var paused by rememberSaveable { mutableStateOf(false) }
    var finished by rememberSaveable { mutableStateOf(false) }
    var elapsed by rememberSaveable { mutableLongStateOf(0L) }
    var confirmStop by remember { mutableStateOf(false) }
    var startedAt by rememberSaveable { mutableLongStateOf(0L) }
    fun save(seconds: Int) = HealthDb.get(ctx).addSession(startedAt, "breathing", b.id, seconds)
    val cycleMs = (b.cycleSeconds * 1000).toLong().coerceAtLeast(1000)
    val gradient = Gradients.breathe
    Busy(started && !finished)

    // Where in the cycle are we?
    val inCycle = elapsed % cycleMs
    var acc = 0L
    var phaseIndex = 0
    var phaseStart = 0L
    for ((i, p) in b.phases.withIndex()) {
        val len = (p.second * 1000).toLong()
        if (inCycle < acc + len) { phaseIndex = i; phaseStart = acc; break }
        acc += len
        phaseIndex = i; phaseStart = acc - len
    }
    val (phase, phaseSec) = b.phases[phaseIndex]
    val phaseMs = (phaseSec * 1000).toLong()
    val k = ((inCycle - phaseStart).toFloat() / phaseMs).coerceIn(0f, 1f)
    val eased = if (k < 0.5f) 2 * k * k else 1 - (-2 * k + 2) * (-2 * k + 2) / 2
    val hasTopUp = b.phases.any { it.first == Library.Phase.IN2 }
    val small = 0.5f
    val inTop = if (hasTopUp) 0.86f else 1f
    // level at the start of each phase = level at the end of the previous one
    fun endLevel(p: Library.Phase, prev: Float) = when (p) {
        Library.Phase.IN -> inTop; Library.Phase.IN2 -> 1f; Library.Phase.OUT -> small; else -> prev
    }
    var level0 = small
    for (i in 0 until phaseIndex) level0 = endLevel(b.phases[i].first, level0)
    val target = endLevel(phase, level0)
    val scale = level0 + (target - level0) * eased

    LaunchedEffect(started, paused, finished, confirmStop) {
        if (!started || paused || finished || confirmStop) return@LaunchedEffect
        var lastPhase = -1
        var last = withFrameMillis { it }
        while (true) {
            val now = withFrameMillis { it }
            elapsed += now - last
            last = now
            // phase change → cue
            val c = elapsed % cycleMs
            var a = 0L
            var idx = 0
            for ((i, p) in b.phases.withIndex()) { val len = (p.second * 1000).toLong(); if (c < a + len) { idx = i; break }; a += len }
            if (idx != lastPhase) {
                lastPhase = idx
                coach.buzz()
                coach.speak(ctx.getString(phaseLabel(b.phases[idx].first)))
            }
            if (elapsed >= minutes * 60_000L) {
                finished = true
                save(minutes * 60)
                coach.beep(long = true)
                coach.speak(ctx.getString(R.string.cue_breathing_done))
                break
            }
        }
    }

    // Nothing to lose before the start or after the end.
    fun leave() { if (started && !finished) confirmStop = true else onClose() }
    BackHandler { leave() }
    if (confirmStop) AlertDialog(
        onDismissRequest = { confirmStop = false },
        title = { Text(stringResource(R.string.stop_breathing)) },
        text = { Text(stringResource(R.string.stop_breathing_detail)) },
        confirmButton = {
            TextButton(onClick = { if (elapsed >= 30_000) save((elapsed / 1000).toInt()); onClose() }) { Text(stringResource(R.string.stop)) }
        },
        dismissButton = { TextButton(onClick = { confirmStop = false }) { Text(stringResource(R.string.keep_going)) } },
    )

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(gradient))) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = ::leave) { Icon(Icons.Filled.Close, stringResource(R.string.close), tint = Color.White) }
                Text(b.name(ctx), style = MaterialTheme.typography.titleMedium, color = Color.White, modifier = Modifier.weight(1f), maxLines = 1)
                CueToggles()
            }
            if (finished) {
                Finished(stringResource(R.string.breathing_done), stringResource(R.string.breathing_done_detail, minutes), onClose)
                return@Column
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(280.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(280.dp)) {
                    drawCircle(Color.White.copy(alpha = 0.12f), radius = size.minDimension / 2)
                    drawCircle(Color.White.copy(alpha = 0.2f), radius = size.minDimension / 2 * small, style = Stroke(2.dp.toPx()))
                }
                Box(
                    Modifier.size(280.dp).scale(if (started) scale else 0.7f)
                        .background(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.95f), Color.White.copy(alpha = 0.55f))), CircleShape)
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (started) stringResource(phaseLabel(phase)) else b.name(ctx),
                        style = MaterialTheme.typography.titleLarge, color = gradient.last(), textAlign = TextAlign.Center,
                    )
                    if (started) Text(
                        "${ceil((phaseMs - (inCycle - phaseStart)) / 1000.0).toInt().coerceAtLeast(1)}",
                        fontSize = 44.sp, fontWeight = FontWeight.Bold, color = gradient.last(),
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
            if (!started) {
                Text(b.about(ctx), style = MaterialTheme.typography.bodyLarge, color = Color.White, textAlign = TextAlign.Center)
                Spacer(Modifier.height(20.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 3, 5, 10).forEach { m ->
                        FilterChip(
                            selected = minutes == m, onClick = { minutes = m },
                            label = { Text(stringResource(R.string.minutes_n, m)) },
                            colors = FilterChipDefaults.filterChipColors(
                                labelColor = Color.White, selectedContainerColor = Color.White, selectedLabelColor = gradient.last(),
                            ),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = { startedAt = System.currentTimeMillis() / 1000; started = true },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = gradient.last()),
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                ) { Text(stringResource(R.string.start), style = MaterialTheme.typography.titleMedium) }
            } else {
                val left = (minutes * 60 - elapsed / 1000).toInt().coerceAtLeast(0)
                Text(stringResource(R.string.time_left, mmss(left)), style = MaterialTheme.typography.titleMedium, color = Color.White)
                Spacer(Modifier.weight(1f))
                RoundControl(if (paused) null else R.drawable.ic_pause, stringResource(if (paused) R.string.resume else R.string.pause), big = true) {
                    paused = !paused
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
