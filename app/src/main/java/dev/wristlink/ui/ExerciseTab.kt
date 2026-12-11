package dev.wristlink.ui

import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.HorizontalDivider
import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.wristlink.Prefs
import dev.wristlink.R
import dev.wristlink.exercise.ExerciseFigure
import dev.wristlink.exercise.Library
import dev.wristlink.health.HealthDb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters


/** Minutes of exercise this week (Monday to now) and today, from sessions done in the app. */
class ExerciseWeek(val weekMin: Int, val todayMin: Int, val weekSessions: Int, val breathingMin: Int)

fun loadExerciseWeek(ctx: Context): ExerciseWeek {
    val z = ZoneId.systemDefault()
    val today = LocalDate.now()
    val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val from = monday.atStartOfDay(z).toEpochSecond()
    val todayFrom = today.atStartOfDay(z).toEpochSecond()
    val to = today.plusDays(1).atStartOfDay(z).toEpochSecond()
    val s = HealthDb.get(ctx).sessionsBetween(from, to)
    val workouts = s.filter { it.kind == "workout" }
    val watch = HealthDb.get(ctx).workoutsBetween(from, to)
    return ExerciseWeek(
        (workouts.sumOf { it.seconds } + watch.sumOf { it.seconds }) / 60,
        (workouts.filter { it.time >= todayFrom }.sumOf { it.seconds } + watch.filter { it.start >= todayFrom }.sumOf { it.seconds }) / 60,
        workouts.size + watch.size,
        s.filter { it.kind == "breathing" }.sumOf { it.seconds } / 60,
    )
}

fun categoryName(ctx: Context, cat: String) = ctx.getString(
    when (cat) {
        "quick" -> R.string.cat_quick
        "cardio" -> R.string.cat_cardio
        "strength", "full" -> R.string.cat_strength
        "stretch" -> R.string.cat_stretch
        else -> R.string.cat_all
    }
)

/** Library of exercises, guided workouts and breathing sessions. */
@Composable
fun ExerciseTab(refresh: Int, modifier: Modifier, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    Library.init(ctx)
    var week by remember { mutableStateOf<ExerciseWeek?>(null) }
    var routes by remember { mutableStateOf<List<HealthDb.Route>>(emptyList()) }
    var done by remember { mutableStateOf<List<Done>?>(null) }
    LaunchedEffect(refresh) {
        week = withContext(Dispatchers.IO) { loadExerciseWeek(ctx) }
        routes = withContext(Dispatchers.IO) { HealthDb.get(ctx).recentRoutes(5) }
        done = withContext(Dispatchers.IO) { loadDone(ctx) }
    }
    var filter by rememberSaveable { mutableStateOf("all") }

    LazyColumn(
        modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text(stringResource(R.string.exercise_title), style = MaterialTheme.typography.displaySmall,
                modifier = Modifier.padding(start = 4.dp))
        }
        item { WeekCard(week, Prefs.exerciseGoal(ctx)) }

        done?.let { list -> item(key = "done") { DoneCard(list) } }

        item { WatchWorkoutCard() }

        if (routes.isNotEmpty()) {
            item { SectionHeader(stringResource(R.string.outdoor_walks), stringResource(R.string.outdoor_walks_detail)) }
            items(routes, key = { "r:" + it.start }) { r -> RouteCard(r) }
        }

        item { SectionHeader(stringResource(R.string.section_breathing), stringResource(R.string.section_breathing_detail)) }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(Library.breathing, key = { it.id }) { b ->
                    GradientCard(Gradients.breathe, { onOpen("breathe/" + b.id) }, Modifier.width(210.dp).heightIn(min = 150.dp)) {
                        Column(Modifier.padding(16.dp)) {
                            Icon(painterResource(R.drawable.ic_air), null, Modifier.size(22.dp), tint = Color.White)
                            Spacer(Modifier.height(8.dp))
                            Text(b.name(ctx), style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1)
                            Text(b.about(ctx), style = MaterialTheme.typography.bodySmall, color = OnGradient.text, maxLines = 3)
                        }
                    }
                }
            }
        }

        item { SectionHeader(stringResource(R.string.section_workouts), stringResource(R.string.section_workouts_detail)) }
        items(Library.workouts, key = { "w:" + it.id }) { w -> WorkoutCard(w) { onOpen("workout/" + w.id) } }

        item { SectionHeader(stringResource(R.string.section_library), stringResource(R.string.section_library_detail)) }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("all", "cardio", "strength", "stretch")) { c ->
                    FilterChip(selected = filter == c, onClick = { filter = c }, label = { Text(categoryName(ctx, c)) })
                }
            }
        }
        val shown = Library.exercises.filter { filter == "all" || it.category == filter }
        items(shown.chunked(2), key = { row -> "e:" + row.joinToString { it.id } }) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { e -> Box(Modifier.weight(1f)) { ExerciseCard(e) { onOpen("exercise/" + e.id) } } }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, detail: String) {
    Column(Modifier.padding(start = 4.dp, top = 6.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Start a workout on the watch from the phone, and follow it here. */
@Composable
private fun WatchWorkoutCard() {
    val ctx = LocalContext.current
    val st = dev.wristlink.PhoneWorkout.status
    val connected = dev.wristlink.WatchLink.state == dev.wristlink.WatchLink.State.CONNECTED
    var sport by rememberSaveable { mutableStateOf(dev.wristlink.WatchSetup.sports(ctx).firstOrNull() ?: 52) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.watch_workout_start_title), style = MaterialTheme.typography.titleMedium)
            if (st.phase == dev.wristlink.PhoneWorkout.Phase.IDLE) {
                Text(stringResource(if (connected) R.string.watch_workout_start_detail else R.string.setup_offline),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    items(dev.wristlink.WatchSetup.sports(ctx)) { t ->
                        FilterChip(sport == t, { sport = t }, { Text(dev.wristlink.WatchSetup.sportName(ctx, t)) })
                    }
                }
                Button(onClick = { dev.wristlink.PhoneWorkout.start(ctx, sport) }, enabled = connected) {
                    Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.watch_workout_start))
                }
            } else {
                val t = st.seconds
                Text(dev.wristlink.WatchSetup.sportName(ctx, st.sport), style = MaterialTheme.typography.bodyMedium)
                Text("%d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60), style = MaterialTheme.typography.displaySmall)
                Text(listOfNotNull(
                    st.heartRate.takeIf { it > 0 }?.let { stringResource(R.string.live_hr, it) },
                    stringResource(R.string.steps_n, "%,d".format(st.steps)),
                ).joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    when (st.phase) {
                        dev.wristlink.PhoneWorkout.Phase.RUNNING -> Button(onClick = { dev.wristlink.PhoneWorkout.pause() }) { Text(stringResource(R.string.pause)) }
                        dev.wristlink.PhoneWorkout.Phase.PAUSED -> Button(onClick = { dev.wristlink.PhoneWorkout.resume() }) { Text(stringResource(R.string.resume)) }
                        else -> Text(stringResource(R.string.watch_workout_starting))
                    }
                    Button(onClick = { dev.wristlink.PhoneWorkout.stop() },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text(stringResource(R.string.watch_workout_stop)) }
                }
            }
        }
    }
}

/** One finished workout or breathing session, from the phone or the watch. */
class Done(val time: Long, val title: String, val detail: String, val fromWatch: Boolean, val breathing: Boolean)

/** The last 15 things done: workouts and breathing in WristLink, plus workouts the watch recorded. */
fun loadDone(ctx: Context): List<Done> {
    val db = HealthDb.get(ctx)
    val phone = db.recentSessions(15).map { s ->
        val name = when (s.kind) {
            "workout" -> Library.workout(s.ref)?.name(ctx)
            "breathing" -> Library.breathingPattern(s.ref)?.name(ctx)
            else -> null
        } ?: s.ref
        Done(s.time, name, ctx.getString(R.string.minutes_n, maxOf(1, s.seconds / 60)), false, s.kind == "breathing")
    }
    val watch = db.recentWorkouts(15).map { w ->
        Done(w.start, dev.wristlink.WatchSetup.sportName(ctx, w.sport), listOfNotNull(
            ctx.getString(R.string.minutes_n, w.seconds / 60),
            w.distanceM.takeIf { it > 0 }?.let { "%.2f km".format(it / 1000.0) },
            w.steps.takeIf { it > 0 }?.let { ctx.getString(R.string.steps_n, "%,d".format(it)) },
            w.kcal.takeIf { it > 0 }?.let { "$it kcal" },
            w.avgHr.takeIf { it > 0 }?.let { ctx.getString(R.string.watch_workout_hr, it, w.maxHr) },
        ).joinToString(" · "), true, false)
    }
    return (phone + watch).sortedByDescending { it.time }.take(15)
}

/** "Done recently": what you finished, newest first, so past workouts are easy to find. */
@Composable
private fun DoneCard(list: List<Done>) {
    val fmt = remember { java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.SHORT) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Text(stringResource(R.string.done_title), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
            if (list.isEmpty()) Text(stringResource(R.string.done_empty), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            list.forEachIndexed { i, d ->
                if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                val date = java.time.Instant.ofEpochSecond(d.time).atZone(ZoneId.systemDefault()).format(fmt)
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = {
                        Icon(painterResource(when { d.fromWatch -> R.drawable.ic_watch; d.breathing -> R.drawable.ic_air; else -> R.drawable.ic_fitness }),
                            null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    },
                    headlineContent = { Text(d.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        Text(listOf(date, d.detail).filter { it.isNotEmpty() }.joinToString(" · ") +
                            if (d.fromWatch) " · " + stringResource(R.string.done_on_watch) else "")
                    },
                )
            }
        }
    }
}

/** A recorded walk: date, distance, duration and the route's shape (no map, nothing leaves the phone). */
@Composable
private fun RouteCard(r: HealthDb.Route) {
    val start = java.time.Instant.ofEpochSecond(r.start).atZone(ZoneId.systemDefault())
    val date = start.format(java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.SHORT))
    val km = "%.2f".format(r.distance / 1000.0)
    val line = MaterialTheme.colorScheme.primary
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(84.dp)) {
                val pts = r.points
                if (pts.size < 2) return@Canvas
                val minLat = pts.minOf { it.first }; val maxLat = pts.maxOf { it.first }
                val minLon = pts.minOf { it.second }; val maxLon = pts.maxOf { it.second }
                // Longitude degrees shrink with latitude; keep the shape true.
                val k = kotlin.math.cos(Math.toRadians((minLat + maxLat) / 2))
                val w = ((maxLon - minLon) * k).coerceAtLeast(1e-9); val h = (maxLat - minLat).coerceAtLeast(1e-9)
                val scale = minOf(size.width / w, size.height / h).toFloat()
                val offX = (size.width - (w * scale).toFloat()) / 2; val offY = (size.height - (h * scale).toFloat()) / 2
                val path = Path()
                pts.forEachIndexed { i, (lat, lon) ->
                    val x = offX + ((lon - minLon) * k * scale).toFloat()
                    val y = offY + ((maxLat - lat) * scale).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, line, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            Spacer(Modifier.width(16.dp))
            Text(stringResource(R.string.walk_line, date, km, ((r.end - r.start) / 60).toInt()),
                style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
fun WeekCard(week: ExerciseWeek?, goal: Int, onClick: (() -> Unit)? = null) {
    GradientCard(Gradients.exercise, onClick ?: {}, Modifier.fillMaxWidth()) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            val min = week?.weekMin ?: 0
            Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) {
                ActivityRing(min / goal.toFloat(), Color.White, Modifier.size(96.dp), stroke = 10.dp, trackAlpha = 0.25f)
                Icon(painterResource(R.drawable.ic_fitness), null, Modifier.size(30.dp), tint = Color.White)
            }
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.this_week), style = MaterialTheme.typography.labelLarge, color = OnGradient.text)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("$min", style = MaterialTheme.typography.headlineMedium, color = Color.White)
                    Text(" / " + stringResource(R.string.minutes_n, goal), style = MaterialTheme.typography.labelLarge,
                        color = OnGradient.text, modifier = Modifier.padding(bottom = 4.dp))
                }
                Text(
                    stringResource(R.string.week_detail, week?.todayMin ?: 0, week?.weekSessions ?: 0, week?.breathingMin ?: 0),
                    style = MaterialTheme.typography.bodySmall, color = OnGradient.text,
                )
            }
        }
    }
}

@Composable
private fun WorkoutCard(w: Library.Workout, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val colors = Gradients.forCategory(w.category)
    GradientCard(colors, onClick, Modifier.fillMaxWidth().heightIn(min = 132.dp)) {
        // No fixed height: with a large font the text needs more room (it was cut off).
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, top = 14.dp, bottom = 14.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(categoryName(ctx, w.category).uppercase(), style = MaterialTheme.typography.labelSmall, color = OnGradient.text)
                Text(w.name(ctx), style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(w.about(ctx), style = MaterialTheme.typography.bodySmall, color = OnGradient.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.workout_meta, (w.totalSeconds + 59) / 60, w.items.size * w.rounds),
                    style = MaterialTheme.typography.labelMedium, color = Color.White,
                    modifier = Modifier.background(OnGradient.chip, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            w.exercises().firstOrNull()?.let { e ->
                ExerciseFigure(e, Modifier.size(110.dp), Color.White, floor = Color.White.copy(alpha = 0.3f))
            }
        }
    }
}

@Composable
private fun ExerciseCard(e: Library.Exercise, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val colors = Gradients.forCategory(e.category)
    Card(
        onClick = onClick, modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Box(
            Modifier.fillMaxWidth().height(112.dp).background(Brush.linearGradient(colors.map { it.copy(alpha = 0.16f) })),
            contentAlignment = Alignment.Center,
        ) {
            ExerciseFigure(e, Modifier.fillMaxSize().padding(10.dp), colors.last())
        }
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(e.text(ctx).name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Text(e.text(ctx).muscles, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

// ---------------- workout overview ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutScreen(w: Library.Workout, onBack: () -> Unit, onStart: () -> Unit, onOpenExercise: (String) -> Unit) {
    val ctx = LocalContext.current
    val colors = Gradients.forCategory(w.category)
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(w.name(ctx)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            )
        },
        bottomBar = {
            Box(Modifier.fillMaxWidth().padding(16.dp)) {
                Button(
                    onClick = onStart, modifier = Modifier.fillMaxWidth().height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.last()),
                ) {
                    Icon(Icons.Filled.PlayArrow, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.start_workout), style = MaterialTheme.typography.titleMedium)
                }
            }
        },
    ) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                GradientCard(colors, {}, Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp)) {
                        Text(w.about(ctx), style = MaterialTheme.typography.bodyLarge, color = Color.White)
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Pill(stringResource(R.string.minutes_n, (w.totalSeconds + 59) / 60))
                            Pill(stringResource(R.string.exercises_n, w.items.size))
                            if (w.rounds > 1) Pill(stringResource(R.string.rounds_n, w.rounds))
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(R.string.work_rest, w.workSec, w.restSec), style = MaterialTheme.typography.bodySmall, color = OnGradient.text)
                    }
                }
            }
            items(w.exercises(), key = { it.id }) { e ->
                Card(onClick = { onOpenExercise(e.id) }, modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(72.dp).clip(RoundedCornerShape(16.dp))
                                .background(Brush.linearGradient(colors.map { it.copy(alpha = 0.16f) }))
                        ) { ExerciseFigure(e, Modifier.fillMaxSize().padding(6.dp), colors.last()) }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(e.text(ctx).name, style = MaterialTheme.typography.titleMedium)
                            Text(e.text(ctx).muscles, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(stringResource(R.string.seconds_n, w.workSec), style = MaterialTheme.typography.labelLarge, color = colors.last())
                    }
                }
            }
        }
    }
}

@Composable
private fun Pill(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, color = Color.White,
        modifier = Modifier.background(OnGradient.chip, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

// ---------------- one exercise ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExerciseDetailScreen(e: Library.Exercise, onBack: () -> Unit, onPractice: () -> Unit) {
    val ctx = LocalContext.current
    val text = e.text(ctx)
    val colors = Gradients.forCategory(e.category)
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(text.name) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            )
        },
        bottomBar = {
            Box(Modifier.fillMaxWidth().padding(16.dp)) {
                Button(
                    onClick = onPractice, modifier = Modifier.fillMaxWidth().height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.last()),
                ) {
                    Icon(painterResource(R.drawable.ic_timer), null, Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.practice_45), style = MaterialTheme.typography.titleMedium)
                }
            }
        },
    ) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Box(
                    Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(28.dp))
                        .background(Brush.linearGradient(colors.map { it.copy(alpha = 0.18f) })),
                ) {
                    ExerciseFigure(e, Modifier.fillMaxSize().padding(24.dp), colors.last())
                    Text(
                        categoryName(ctx, e.category), style = MaterialTheme.typography.labelLarge, color = Color.White,
                        modifier = Modifier.padding(14.dp).background(colors.last(), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            item {
                Text(stringResource(R.string.works, text.muscles), style = MaterialTheme.typography.titleSmall, color = colors.last())
            }
            item {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.how_to), style = MaterialTheme.typography.titleMedium)
                        text.steps.forEachIndexed { i, s ->
                            Row {
                                Box(Modifier.size(26.dp).background(colors.last(), CircleShape), contentAlignment = Alignment.Center) {
                                    Text("${i + 1}", style = MaterialTheme.typography.labelLarge, color = Color.White, textAlign = TextAlign.Center)
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(s, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(top = 2.dp))
                            }
                        }
                    }
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(colors.first().copy(alpha = 0.15f)).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(R.drawable.ic_bulb), null, Modifier.size(22.dp), tint = colors.last())
                    Spacer(Modifier.width(12.dp))
                    Text(text.tip, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
