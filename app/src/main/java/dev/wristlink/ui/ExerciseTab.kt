package dev.wristlink.ui

import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.HorizontalDivider
import android.content.Context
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.filled.LocationOn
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.wristlink.Prefs
import dev.wristlink.R
import dev.wristlink.WorkoutGps
import dev.wristlink.exercise.ExerciseFigure
import dev.wristlink.exercise.Library
import dev.wristlink.health.HealthDb
import dev.wristlink.health.Cardio
import dev.wristlink.health.WalkAnalysis
import androidx.compose.material3.TextButton
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters


/**
 * Intensity minutes this week (Monday to now) and today, counted like Garmin and Fitbit: brisk or
 * moderate minutes once, hard ones twice (WalkAnalysis). Also this week's cardio load and the
 * average of the four weeks before, to say whether this week is lighter or heavier than usual.
 */
class ExerciseWeek(
    val weekMin: Int, val todayMin: Int, val weekSessions: Int, val breathingMin: Int,
    val load: Int?, val usualLoad: Int?,
    /** Minutes per day, Monday first, and what each of this week's activities (by start time) added. */
    val days: List<Int>, val counted: Map<Long, Int>,
)

/** The week [today] is in. */
fun loadExerciseWeek(ctx: Context, today: LocalDate = LocalDate.now()): ExerciseWeek {
    val z = ZoneId.systemDefault()
    val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val from = monday.atStartOfDay(z).toEpochSecond()
    val to = monday.plusDays(7).atStartOfDay(z).toEpochSecond()
    val todayFrom = today.atStartOfDay(z).toEpochSecond()
    val p = Cardio.profile(ctx)
    // loadActivities merges a walk the phone and the watch both recorded, so it counts once.
    val all = loadActivities(ctx).filter { it.start in from - 28 * 86_400L until to }
    val analysed = all.filter { !it.breathing }.map { a ->
        a to if (a.hasDetail) WalkAnalysis.analyse(a.route, a.workout, a.start, a.end, p) else null
    }
    fun minutes(x: Pair<Activity, WalkAnalysis.Result?>) = x.second?.intensityMin ?: (x.first.seconds / 60)
    val thisWeek = analysed.filter { it.first.start >= from }
    fun loadOf(list: List<Pair<Activity, WalkAnalysis.Result?>>) =
        list.mapNotNull { it.second?.cardioLoad }.takeIf { it.isNotEmpty() }?.sum()?.roundToInt()
    val earlier = (1..4).mapNotNull { k ->
        loadOf(analysed.filter { it.first.start in (from - k * 7 * 86_400L) until (from - (k - 1) * 7 * 86_400L) })
    }
    return ExerciseWeek(
        thisWeek.sumOf { minutes(it) },
        thisWeek.filter { it.first.start >= todayFrom }.sumOf { minutes(it) },
        thisWeek.size,
        all.filter { it.breathing && it.start >= from }.sumOf { it.seconds } / 60,
        loadOf(thisWeek),
        earlier.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
        (0L..6L).map { d ->
            val day = monday.plusDays(d)
            thisWeek.filter { Instant.ofEpochSecond(it.first.start).atZone(z).toLocalDate() == day }.sumOf { minutes(it) }
        },
        thisWeek.associate { it.first.start to minutes(it) },
    )
}

/** Cardio fitness (VO2 max) now and its trend: from brisk walks when there are two, else from resting heart rate. */
class CardioSummary(val fitness: Int?, val walks: Int, val level: Cardio.Level?, val trend: List<Float>, val rest: Int?, val needsDetails: Boolean,
    /** Where each level starts for your age and sex (Cardio.bounds); null without your details. */
    val bounds: IntArray?) {
    /** The range that is normal for your age. */
    val typical get() = bounds?.let { it[2]..it[3] - 1 }
}

fun loadCardio(ctx: Context): CardioSummary {
    val p = Cardio.profile(ctx)
    val hrMax = p.age?.let { WalkAnalysis.maxHrFor(it) }
    val now = System.currentTimeMillis() / 1000
    val walks = loadActivities(ctx).filter { it.route != null && it.workout != null && it.start >= now - 90 * 86_400L }
        .mapNotNull { a -> WalkAnalysis.analyse(a.route, a.workout, a.start, a.end, p).fitness?.let { a.start to it } }
        .sortedBy { it.first }
    val value: Double?
    val trend: List<Float>
    if (walks.size >= 2) {
        val last = walks.takeLast(5).map { it.second }.sorted()
        value = last[last.size / 2]
        trend = walks.map { it.second.toFloat() }
    } else if (hrMax != null && p.restHr != null) {
        value = Cardio.fromResting(hrMax, p.restHr, p.female == true)
        trend = (11 downTo 0).mapNotNull { k -> Cardio.restingHr(ctx, now - k * 7 * 86_400L, 7)?.let { Cardio.fromResting(hrMax, it, p.female == true).toFloat() } }
    } else { value = null; trend = emptyList() }
    return CardioSummary(
        value?.roundToInt(), if (walks.size >= 2) walks.size else 0,
        if (value != null && p.age != null && p.female != null) Cardio.level(value.roundToInt(), p.age, p.female) else null,
        trend, p.restHr, p.age == null || p.female == null,
        if (p.age != null && p.female != null) Cardio.bounds(p.age, p.female) else null,
    )
}

/** Cardio fitness against what is normal for your age, and this week's cardio load; a tap opens what to do about it. */
@Composable
fun CardioCard(c: CardioSummary?, week: ExerciseWeek?, onOpen: (String) -> Unit) {
    PlainCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.cardio_title), style = MaterialTheme.typography.titleMedium)
            if (c?.fitness != null) {
                FitnessNumber(c)
                Button(onClick = { onOpen("fitness") }) { Text(stringResource(R.string.fit_open)) }
            } else if (c != null) {
                Text(stringResource(R.string.cardio_none), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (c?.needsDetails == true) TextButton(onClick = { onOpen("profile") }) { Text(stringResource(R.string.details_needed)) }
            week?.load?.let { load ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(stringResource(R.string.load_week, load), style = MaterialTheme.typography.titleSmall)
                val usual = week.usualLoad
                Text(when {
                    usual == null || usual == 0 -> stringResource(R.string.load_week_first)
                    load < usual * 0.8 -> stringResource(R.string.load_week_lighter, usual)
                    load > usual * 1.3 -> stringResource(R.string.load_week_heavier, usual)
                    else -> stringResource(R.string.load_week_usual, usual)
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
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

/** Things to do: breathing, guided workouts, the exercise library. What was done is behind the week card (ActivitiesScreen). */
@Composable
fun ExerciseTab(refresh: Int, modifier: Modifier, startSport: Int?, onStartSportShown: () -> Unit, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    Library.init(ctx)
    var week by remember { mutableStateOf<ExerciseWeek?>(null) }
    LaunchedEffect(refresh) { week = withContext(Dispatchers.IO) { loadExerciseWeek(ctx) } }
    var filter by rememberSaveable { mutableStateOf("all") }
    var sport by rememberSaveable { mutableIntStateOf(dev.wristlink.WatchSetup.sports(ctx).firstOrNull() ?: 52) }
    val list = rememberLazyListState()
    LaunchedEffect(startSport) {
        if (startSport != null) { sport = startSport; list.scrollToItem(1); onStartSportShown() }
    }

    LazyColumn(
        modifier,
        state = list,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text(stringResource(R.string.exercise_title), style = MaterialTheme.typography.displaySmall,
                modifier = Modifier.padding(start = 4.dp))
        }
        item { WeekCard(week, Prefs.exerciseGoal(ctx)) { onOpen("activities") } }

        if (WorkoutGps.recordedM != null) item { RecordingRow() }
        else if (!WorkoutGps.hasBackgroundPermission(ctx)) item { NoRouteRow() }

        item { WatchWorkoutCard(sport) { sport = it } }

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

/** A route is being recorded right now. */
@Composable
internal fun RecordingRow() {
    val m = WorkoutGps.recordedM ?: return
    PlainCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.LocationOn, null, Modifier.size(24.dp), tint = StatusColors.good)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.route_recording, "%.2f".format(m / 1000.0)), style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** Outdoor walks get no route until location is allowed all the time. */
@Composable
private fun NoRouteRow() {
    val ctx = LocalContext.current
    var answers by remember { mutableIntStateOf(0) }
    val ask = rememberGpsRequest { answers++ }
    @Suppress("UNUSED_VARIABLE") val tick = answers // look again after an answer
    if (WorkoutGps.hasBackgroundPermission(ctx)) return
    PlainCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.route_off_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.route_not_always), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = ask, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.route_allow)) }
        }
    }
}

/** Start a workout on the watch from the phone, and follow it here. */
@Composable
private fun WatchWorkoutCard(sport: Int, onSport: (Int) -> Unit) {
    val ctx = LocalContext.current
    val st = dev.wristlink.PhoneWorkout.status
    val connected = dev.wristlink.WatchLink.state == dev.wristlink.WatchLink.State.CONNECTED
    PlainCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.watch_workout_start_title), style = MaterialTheme.typography.titleMedium)
            if (st.phase == dev.wristlink.PhoneWorkout.Phase.IDLE) {
                Text(stringResource(if (connected) R.string.watch_workout_start_detail else R.string.setup_offline),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    items((dev.wristlink.WatchSetup.sports(ctx) + sport).distinct()) { t ->
                        FilterChip(sport == t, { onSport(t) }, { Text(dev.wristlink.WatchSetup.sportName(ctx, t)) })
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
                if (onClick != null) Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.see_done), style = MaterialTheme.typography.labelLarge, color = Color.White)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp), tint = Color.White)
                }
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
            Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                Button(
                    onClick = onStart, modifier = Modifier.fillMaxWidth().height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.last(), contentColor = Color.White),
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
                        Text(stringResource(R.string.seconds_n, w.workSec), style = MaterialTheme.typography.labelLarge, color = textOn(colors))
                    }
                }
            }
        }
    }
}

/** A category's colour for text on the page: its dark end by day, its light end in dark mode. */
@Composable
private fun textOn(colors: List<Color>) = if (isSystemInDarkTheme()) colors.first() else colors.last()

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
            Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                Button(
                    onClick = onPractice, modifier = Modifier.fillMaxWidth().height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.last(), contentColor = Color.White),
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
                Text(stringResource(R.string.works, text.muscles), style = MaterialTheme.typography.titleSmall, color = textOn(colors))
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
