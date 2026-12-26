package dev.wristlink.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import kotlin.math.ceil
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import dev.wristlink.health.Cardio
import dev.wristlink.health.WalkAnalysis
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.wristlink.Prefs
import dev.wristlink.R
import dev.wristlink.RouteImage
import dev.wristlink.WatchSetup
import dev.wristlink.exercise.Library
import dev.wristlink.health.HealthDb
import dev.wristlink.health.WatchWorkouts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * One thing you did: a workout or breathing session in the app, a workout the watch recorded,
 * a walk the phone's GPS recorded, or a watch workout and its GPS route together (same walk).
 */
class Activity(
    val start: Long, val end: Long, val title: String, val breathing: Boolean,
    val route: HealthDb.Route?, val workout: WatchWorkouts.Workout?,
) {
    val seconds get() = workout?.seconds ?: (end - start).toInt()
    /** The phone's GPS distance when there is a route, else the watch's own. */
    val distanceM get() = route?.distance ?: workout?.distanceM ?: 0
    /** Only walks and watch workouts have more to show than the list row. */
    val hasDetail get() = route != null || workout != null
}

/**
 * A guided workout in the app that the watch recorded as well is one workout: the watch's readings count, and it
 * keeps the app's name when that covers at least half of it.
 */
internal fun mergeSessions(recorded: List<Activity>, sessions: List<Activity>): List<Activity> {
    fun shared(a: Activity, b: Activity) = minOf(a.end, b.end) - maxOf(a.start, b.start)
    fun same(r: Activity, s: Activity) = r.workout != null && !s.breathing &&
        shared(r, s) > 0 && shared(r, s) * 2 >= minOf(r.end - r.start, s.end - s.start)
    return recorded.map { r ->
        val s = sessions.firstOrNull { same(r, it) && shared(r, it) * 2 >= r.end - r.start }
        if (s == null) r else Activity(r.start, r.end, s.title, false, r.route, r.workout)
    } + sessions.filter { s -> recorded.none { same(it, s) } }
}

/** Everything done, newest first. A GPS route and a watch workout that overlap are one walk. */
fun loadActivities(ctx: Context): List<Activity> {
    val db = HealthDb.get(ctx)
    val routes = db.recentRoutes(500)
    val workouts = db.recentWorkouts(500)
    val used = mutableSetOf<Long>()
    val walks = routes.map { r ->
        val w = workouts.firstOrNull { w ->
            w.start !in used && (kotlin.math.abs(w.start - r.start) <= 300 || w.start in r.start..r.end)
        }
        w?.let { used += it.start }
        Activity(r.start, r.end, WatchSetup.sportName(ctx, w?.sport ?: 52), false, r, w)
    }
    val watchOnly = workouts.filter { it.start !in used }.map { w ->
        Activity(w.start, w.start + w.seconds, WatchSetup.sportName(ctx, w.sport), false, null, w)
    }
    val phone = db.recentSessions(500).map { s ->
        val name = when (s.kind) {
            "workout" -> Library.workout(s.ref)?.name(ctx)
            "breathing" -> Library.breathingPattern(s.ref)?.name(ctx)
            else -> null
        } ?: s.ref
        Activity(s.time, s.time + s.seconds, name, s.kind == "breathing", null, null)
    }
    return mergeSessions(walks + watchOnly, phone).sortedByDescending { it.start }
}

private fun km(m: Int) = "%.2f km".format(m / 1000.0)

/** "1.42 km · 26 min" for the list row. */
fun activitySummary(ctx: Context, a: Activity) = listOfNotNull(
    a.distanceM.takeIf { it > 0 }?.let { km(it) },
    ctx.getString(R.string.minutes_n, maxOf(1, a.seconds / 60)),
    a.workout?.steps?.takeIf { it > 0 }?.let { ctx.getString(R.string.steps_n, "%,d".format(it)) },
).joinToString(" · ")

private val dateTime = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
private fun zoned(s: Long) = Instant.ofEpochSecond(s).atZone(ZoneId.systemDefault())

/** The route's shape, no map (used small in lists). */
@Composable
fun RouteShape(pts: List<Pair<Double, Double>>, modifier: Modifier, color: Color = MaterialTheme.colorScheme.primary, width: Float = 3f) {
    Canvas(modifier) {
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
        drawPath(path, color, style = Stroke(width = width.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** One row: route shape or icon, name, when and how far, what it [counted] for the week; a chevron when it opens a detail page. */
@Composable
fun ActivityRow(a: Activity, counted: Int?, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    ListItem(
        modifier = if (a.hasDetail) Modifier.clickable { onOpen("activity/" + a.start) } else Modifier,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = {
            if (a.route != null && a.route.points.size >= 2) RouteShape(a.route.points, Modifier.size(40.dp), width = 2.5f)
            else Icon(painterResource(when { a.workout != null -> R.drawable.ic_watch; a.breathing -> R.drawable.ic_air; else -> R.drawable.ic_fitness }),
                null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        },
        headlineContent = { Text(a.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column {
                Text(zoned(a.start).format(dateTime) + " · " + activitySummary(ctx, a), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (counted != null) Text(stringResource(R.string.counted, counted), color = MaterialTheme.colorScheme.primary)
            }
        },
        trailingContent = if (a.hasDetail) { { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) } } else null,
    )
}

/** Rows in one card, with a line between them. */
@Composable
private fun ActivityList(items: List<Activity>, counted: Map<Long, Int>, onOpen: (String) -> Unit) {
    PlainCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 4.dp)) {
            items.forEachIndexed { i, a ->
                if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                ActivityRow(a, counted[a.start], onOpen)
            }
        }
    }
}

/** The week's minutes per day, Monday to Sunday, today in full colour. */
@Composable
private fun DaysCard(days: List<Int>) {
    val today = java.time.LocalDate.now().dayOfWeek
    val top = days.max().coerceAtLeast(1)
    PlainCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.days_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.days_detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
                days.forEachIndexed { i, min ->
                    val day = java.time.DayOfWeek.of(i + 1)
                    val color = MaterialTheme.colorScheme.primary
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (min > 0) "$min" else "", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        Box(Modifier.fillMaxWidth().height((72 * min / top).coerceAtLeast(3).dp).clip(MaterialTheme.shapes.extraSmall)
                            .background(when { min == 0 -> MaterialTheme.colorScheme.outlineVariant; day == today -> color; else -> color.copy(alpha = 0.5f) }))
                        Text(day.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()), maxLines = 1,
                            style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp),
                            color = if (day == today) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** What was done: this week's minutes per day, the activities behind them, cardio, then earlier months. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivitiesScreen(refresh: Int, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    var list by remember { mutableStateOf<List<Activity>?>(null) }
    var week by remember { mutableStateOf<ExerciseWeek?>(null) }
    var cardio by remember { mutableStateOf<CardioSummary?>(null) }
    LaunchedEffect(refresh) {
        week = withContext(Dispatchers.IO) { loadExerciseWeek(ctx) }
        list = withContext(Dispatchers.IO) { loadActivities(ctx) }
        cardio = withContext(Dispatchers.IO) { loadCardio(ctx) }
    }
    val monthFmt = remember { DateTimeFormatter.ofPattern("LLLL yyyy") }
    val monday = java.time.LocalDate.now().with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
        .atStartOfDay(ZoneId.systemDefault()).toEpochSecond()
    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(R.string.activities_title)) }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
        })
    }) { pad ->
        val all = list
        val w = week
        if (all == null || w == null) Box(Modifier.fillMaxSize().padding(pad), Alignment.Center) { CircularProgressIndicator() }
        else LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val (thisWeek, earlier) = all.partition { it.start >= monday }
            item(key = "week") { WeekCard(w, Prefs.exerciseGoal(ctx)) }
            if (w.weekMin > 0) item(key = "days") { DaysCard(w.days) }
            item(key = "done") {
                if (thisWeek.isNotEmpty()) ActivityList(thisWeek, w.counted, onOpen)
                else Text(stringResource(if (all.isEmpty()) R.string.done_empty else R.string.done_empty_week),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
            }
            item(key = "cardio") { CardioCard(cardio, w, onOpen) }
            if (earlier.isNotEmpty()) item(key = "earlier") {
                Text(stringResource(R.string.earlier_title), style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp))
            }
            earlier.groupBy { java.time.YearMonth.from(zoned(it.start)) }.forEach { (month, items) ->
                item(key = "m:$month") {
                    Column(Modifier.padding(start = 4.dp)) {
                        Text(month.format(monthFmt).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.month_summary, items.size, "%.1f".format(items.sumOf { it.distanceM } / 1000.0)),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                item(key = "c:$month") { ActivityList(items, emptyMap(), onOpen) }
            }
        }
    }
}

/** One walk or watch workout in up to three parts: overview (summary, route, score), pace and heart rate. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityScreen(start: Long, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var a by remember { mutableStateOf<Activity?>(null) }
    var res by remember { mutableStateOf<WalkAnalysis.Result?>(null) }
    var summary by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(start) {
        val (found, analysed, lines) = withContext(Dispatchers.IO) {
            val all = loadActivities(ctx)
            val f = all.firstOrNull { it.start == start }
            val p = Cardio.profile(ctx)
            val r = f?.let { WalkAnalysis.analyse(it.route, it.workout, it.start, it.end, p) }
            val lines = if (f != null && r != null) {
                val prev = all.filter { it.start < f.start && it.title == f.title && it.route != null && it.distanceM >= 300 }.maxByOrNull { it.start }
                val week = java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR
                val wk = zoned(f.start).let { it.get(week) to it.get(java.time.temporal.IsoFields.WEEK_BASED_YEAR) }
                val weekMin = all.filter { !it.breathing && zoned(it.start).let { z -> z.get(week) to z.get(java.time.temporal.IsoFields.WEEK_BASED_YEAR) } == wk }
                    .sumOf { intensityOf(it, p) }
                insights(ctx, r, prev?.let { it to WalkAnalysis.analyse(it.route, it.workout, it.start, it.end, p) }, weekMin)
            } else emptyList()
            Triple(f, r, lines)
        }
        a = found; res = analysed; summary = lines
    }
    var mapOn by remember { mutableStateOf(Prefs.mapOn(ctx)) }
    var picture by remember { mutableStateOf<RouteImage.Result?>(null) }
    var sharp by remember { mutableStateOf<RouteImage.Result?>(null) }
    var wantSharp by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    val bg = MaterialTheme.colorScheme.surfaceContainerHigh.toArgb()
    LaunchedEffect(a, mapOn) {
        val pts = a?.route?.points ?: return@LaunchedEffect
        if (pts.size < 2) return@LaunchedEffect
        loading = true
        sharp = null
        picture = withContext(Dispatchers.IO) { RouteImage.render(ctx, pts, 1080, 810, mapOn, bg) }
        loading = false
    }
    // A twice-as-detailed picture (one map zoom level closer), only once you zoom in.
    LaunchedEffect(a, mapOn, wantSharp) {
        val pts = a?.route?.points ?: return@LaunchedEffect
        if (!wantSharp || sharp != null || pts.size < 2) return@LaunchedEffect
        sharp = withContext(Dispatchers.IO) { RouteImage.render(ctx, pts, 2160, 1620, mapOn, bg) }
    }
    val act = a
    val r = res
    val tiles = if (act != null && r != null) statTiles(ctx, r) else emptyList()
    var part by rememberSaveable { mutableStateOf(Part.OVERVIEW) }
    Scaffold(topBar = {
        TopAppBar(title = { Text(act?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
        }, actions = {
            if (act != null && r != null) IconButton(onClick = {
                val title = act.title + " · " + zoned(act.start).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
                val lines = listOfNotNull(r.score?.let { ctx.getString(R.string.score_share, it.total) }) +
                    tiles.map { it.label + ": " + it.value }
                scope.launch {
                    val send = withContext(Dispatchers.IO) { RouteImage.shareIntent(ctx, act.route?.points, mapOn, title, lines) }
                    ctx.startActivity(send)
                }
            }) { Icon(Icons.Filled.Share, stringResource(R.string.share)) }
        })
    }) { pad ->
        if (act == null || r == null) { Box(Modifier.fillMaxSize().padding(pad), Alignment.Center) { CircularProgressIndicator() }; return@Scaffold }
        val hr = r.hr.map { if (it in 30..230) it.toFloat() else 0f }
        val hasHr = r.avgHr != null && hr.count { it > 0 } >= 2
        val parts = Part.entries.filter {
            when (it) {
                Part.OVERVIEW -> true
                Part.PACE -> r.splits.isNotEmpty() || r.speed.size >= 2 || r.avgCadence != null
                Part.HEART -> hasHr
            }
        }
        @Composable
        fun Tiles() = tiles.filter { it.part == part || parts.size == 1 }.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { StatTile(it.label, it.value, Modifier.weight(1f)) }
                if (row.size == 1) Box(Modifier.weight(1f))
            }
        }
        val scroll = rememberScrollState()
        Column(Modifier.padding(pad)) {
        if (parts.size > 1) PrimaryTabRow(parts.indexOf(part).coerceAtLeast(0)) {
            parts.forEach { Tab(part == it, { if (part != it) { part = it; scope.launch { scroll.scrollTo(0) } } }, text = { Text(stringResource(it.title), maxLines = 1) }) }
        }
        Column(Modifier.verticalScroll(scroll).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
          if (part == Part.OVERVIEW) {
            val s = zoned(act.start); val e = zoned(act.end)
            Text(s.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)) + " · " +
                s.format(DateTimeFormatter.ofPattern("HH:mm")) + "–" + e.format(DateTimeFormatter.ofPattern("HH:mm")),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

            if (act.route != null && act.route.points.size >= 2) {
                Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(MaterialTheme.shapes.large)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                    val p = picture
                    if (p != null) ZoomableRoute(p.bitmap, sharp?.bitmap, onZoomedIn = { wantSharp = true }, Modifier.fillMaxSize())
                    else RouteShape(act.route.points, Modifier.fillMaxSize().padding(32.dp))
                    if (loading) CircularProgressIndicator(Modifier.align(Alignment.Center).size(32.dp))
                }
                Text(listOfNotNull(
                    stringResource(R.string.map_zoom_hint),
                    if (RouteImage.hasGaps(act.route.points)) stringResource(R.string.map_gaps) else null,
                    if (mapOn) stringResource(if (picture?.mapFailed == true) R.string.map_failed else R.string.map_credit) else null,
                ).joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text(stringResource(R.string.map_switch)) },
                    supportingContent = { Text(stringResource(R.string.map_switch_detail)) },
                    trailingContent = { Switch(mapOn, { mapOn = it; Prefs.setMapOn(ctx, it) }) },
                )
            }

            if (act.route == null && act.workout?.sport in dev.wristlink.PhoneWorkout.OUTDOOR)
                Text(stringResource(R.string.route_none), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

            if (summary.isNotEmpty()) InsightCard(summary, nextTime(ctx, r))

            r.score?.let { ScoreCard(it) }

            Tiles()

            val missing = when (r.kcalHow) {
                WalkAnalysis.Kcal.NEED_WEIGHT, WalkAnalysis.Kcal.NEED_DETAILS -> true
                else -> r.hr.any { it in 30..230 } && r.hrMax == null
            }
            if (missing) PlainCard(Modifier.fillMaxWidth().clickable { onOpen("profile") }) {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text(stringResource(R.string.details_needed)) },
                    supportingContent = { Text(stringResource(R.string.details_needed_detail)) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
                )
            }

            if (act.route != null && act.route.times == null && act.workout == null)
                Text(stringResource(R.string.no_timing), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)

            Text(stringResource(when {
                act.route != null && act.workout != null -> R.string.source_both
                act.route != null -> R.string.source_phone
                else -> R.string.source_watch
            }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }

          if (part == Part.PACE) {
            MeaningCard(if (r.kind == WalkAnalysis.Kind.WALK) R.string.pace_means else R.string.pace_means_plain)
            Tiles()
            if (r.splits.isNotEmpty()) SplitsCard(r.splits)

            if (r.speed.size >= 2) ChartCard(
                stringResource(R.string.speed_title),
                stringResource(R.string.speed_detail, "%.1f".format(r.distanceM / 1000.0 / maxOf(r.movingSeconds ?: r.seconds, 1) * 3600)),
                r.speed, MaterialTheme.colorScheme.primary, null,
            )

            if (r.avgCadence != null) ChartCard(stringResource(R.string.cadence_title),
                stringResource(R.string.cadence_detail, r.avgCadence, r.maxCadence ?: 0),
                r.cadence.map { it.toFloat() }, MetricColors.steps, WalkAnalysis.BRISK_CADENCE.toFloat())
          }

          if (part == Part.HEART && r.avgHr != null) {
                MeaningCard(R.string.effort_means)
                Tiles()
                ChartCard(stringResource(R.string.hr_chart_title),
                    stringResource(R.string.hr_chart_detail, r.minHr ?: 0, r.avgHr, r.maxHr ?: 0),
                    hr, MetricColors.heart, r.moderateAt?.toFloat())
                r.zones?.let { ZonesCard(it, r.hrMax ?: 0, r.hr.filter { v -> v in 30..230 }) }
          }
        }
        }
    }
}

/**
 * What the walk means, in a few plain sentences: how brisk it was, what the heart rate says,
 * the speed against brisk walking, the change since the previous walk, and the week's minutes.
 */
private fun insights(ctx: Context, r: WalkAnalysis.Result, prev: Pair<Activity, WalkAnalysis.Result>?, weekMin: Int): List<String> {
    val out = ArrayList<String?>()
    fun pct(d: Double) = (d * 100).roundToInt()
    val goal = Prefs.exerciseGoal(ctx)
    r.briskShare?.let { b ->
        out += ctx.getString(when { b >= 0.6 -> R.string.in_brisk_most; b >= 0.25 -> R.string.in_brisk_part; else -> R.string.in_brisk_low }, pct(b))
    }
    val from = r.moderateAt
    val mod = r.hrModerateShare
    if (r.avgHr != null && from != null && mod != null) {
        out += when {
            mod >= 0.5 -> ctx.getString(R.string.in_hr_much, from)
            mod >= 0.1 -> ctx.getString(R.string.in_hr_some, pct(mod), from)
            else -> ctx.getString(R.string.in_hr_light, r.avgHr, r.maxHr ?: r.avgHr, from)
        }
    }
    if (r.distanceM >= 300) {
        val v = r.kmh
        val stops = if (r.movingSeconds == null) ctx.getString(R.string.in_with_stops) else ""
        out += ctx.getString(when { r.kind != WalkAnalysis.Kind.WALK -> R.string.in_speed_plain; v >= 5.0 -> R.string.in_speed_fast; v >= 4.0 -> R.string.in_speed_mid; else -> R.string.in_speed_slow },
            "%.1f".format(v), stops)
    }
    if (prev != null && r.distanceM >= 300) {
        val (pa, pr) = prev
        val dv = r.kmh - pr.kmh
        val parts = mutableListOf(when {
            dv >= 0.2 -> ctx.getString(R.string.in_cmp_faster, "%.1f".format(dv))
            dv <= -0.2 -> ctx.getString(R.string.in_cmp_slower, "%.1f".format(-dv))
            else -> ctx.getString(R.string.in_cmp_same)
        })
        val a1 = r.avgHr; val a0 = pr.avgHr
        if (a1 != null && a0 != null && kotlin.math.abs(a1 - a0) >= 3)
            parts += ctx.getString(if (a1 < a0) R.string.in_cmp_hr_lower else R.string.in_cmp_hr_higher, kotlin.math.abs(a1 - a0))
        val sameSpeed = kotlin.math.abs(dv) < 0.3 && a1 != null && a0 != null && kotlin.math.abs(a1 - a0) >= 5
        out += ctx.getString(R.string.in_compare, zoned(pa.start).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)), parts.joinToString(", "))
        if (sameSpeed) out += ctx.getString(if (a1!! < a0!!) R.string.in_cmp_why_lower else R.string.in_cmp_why_higher)
    }
    r.cardioLoad?.let { l ->
        out += ctx.getString(R.string.in_load, l.roundToInt(), ctx.resources.getStringArray(R.array.load_levels)[Cardio.loadLevel(l)])
    }
    out += r.fitness?.let { ctx.getString(R.string.in_fitness, it.roundToInt()) }
        ?: if (r.kind == WalkAnalysis.Kind.WALK && r.hr.any { it in 30..230 } && r.distanceM >= 300) ctx.getString(R.string.in_fitness_none) else null
    out += ctx.getString(if (weekMin >= goal) R.string.in_week_done else R.string.in_week_goal, weekMin, goal)
    return out.filterNotNull()
}

/** What to do next time, then "In short": the first two findings, the rest one tap away. */
@Composable
private fun InsightCard(lines: List<String>, next: String?) {
    PlainCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            var open by rememberSaveable { mutableStateOf(false) }
            if (next != null) {
                Text(stringResource(R.string.in_next_title), style = MaterialTheme.typography.titleMedium)
                Text(next, style = MaterialTheme.typography.bodyMedium)
            }
            Text(stringResource(R.string.in_title), style = if (next != null) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium)
            (if (open) lines else lines.take(2)).forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            if (lines.size > 2) TextButton(onClick = { open = !open }, contentPadding = PaddingValues(0.dp)) {
                Text(stringResource(if (open) R.string.in_less else R.string.in_more))
            }
        }
    }
}

/** The one change that would help most next time; null when nothing measured how hard it was. */
private fun nextTime(ctx: Context, r: WalkAnalysis.Result): String? {
    val moderate = r.hrModerateShare
    val from = r.moderateAt
    val hard = r.hardAt
    if (moderate == null && r.briskShare == null) return null
    return when {
        (r.cardioLoad?.let { Cardio.loadLevel(it) } ?: 0) >= 2 -> ctx.getString(R.string.in_next_rest)
        from != null && moderate != null && moderate < 0.5 -> ctx.getString(R.string.in_next_harder, from)
        moderate == null && (r.briskShare ?: 1.0) < 0.6 -> ctx.getString(R.string.in_next_brisk)
        r.seconds < 30 * 60 -> ctx.getString(R.string.in_next_longer, r.seconds / 60 + 5)
        hard != null && r.vigorousMin < 5 -> ctx.getString(R.string.in_next_fast, hard)
        else -> ctx.getString(R.string.in_next_keep)
    }
}


private fun clock(sec: Int) = if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, sec / 60 % 60, sec % 60) else "%d:%02d".format(sec / 60, sec % 60)

private enum class Part(val title: Int) { OVERVIEW(R.string.part_overview), PACE(R.string.part_pace), HEART(R.string.hr_chart_title) }

private class Tile(val part: Part, val value: String, val label: String)

/** Every number that exists, and the part of the page it belongs to (the shared picture takes them all). */
private fun statTiles(ctx: Context, r: WalkAnalysis.Result): List<Tile> = listOfNotNull(
    r.distanceM.takeIf { it > 0 }?.let { Tile(Part.OVERVIEW, km(it), ctx.getString(R.string.stat_distance)) },
    Tile(Part.OVERVIEW, clock(r.seconds), ctx.getString(R.string.stat_duration)),
    r.kcal?.let { Tile(Part.OVERVIEW, "$it kcal", ctx.getString(if (r.kcalHow == WalkAnalysis.Kcal.FROM_HR) R.string.stat_kcal_hr else R.string.stat_kcal_speed)) },
    Tile(Part.OVERVIEW, "${r.intensityMin}", ctx.getString(R.string.stat_intensity)),
    r.avgPace?.let { Tile(Part.PACE, ctx.getString(R.string.pace_value, it / 60, it % 60),
        ctx.getString(if (r.movingSeconds != null) R.string.stat_pace_moving else R.string.stat_pace)) },
    r.movingSeconds?.let { Tile(Part.PACE, clock(it), ctx.getString(R.string.stat_moving)) },
    r.steps?.let { Tile(Part.PACE, "%,d".format(it), ctx.getString(R.string.stat_steps)) },
    r.strideCm?.let { Tile(Part.PACE, ctx.getString(R.string.stride_value, it), ctx.getString(R.string.stat_stride)) },
    r.avgHr?.let { Tile(Part.HEART, ctx.getString(R.string.hr_value, it, r.maxHr ?: it), ctx.getString(R.string.stat_hr)) },
    r.cardioLoad?.let { l -> Tile(Part.HEART, "${l.roundToInt()} · " + ctx.resources.getStringArray(R.array.load_levels)[Cardio.loadLevel(l)], ctx.getString(R.string.stat_load)) },
    r.fitness?.let { Tile(Part.HEART, "${it.roundToInt()}", ctx.getString(R.string.stat_fitness)) },
)

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(14.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"), maxLines = 1)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
    }
}

/** What the numbers on this part of the page mean and how to use them. */
@Composable
private fun MeaningCard(text: Int) {
    PlainCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.mean_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(text), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** The walk score: how long, how brisk and how steadily, each with its share of the 100. */
@Composable
private fun ScoreCard(s: WalkAnalysis.Score) {
    PlainCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${s.total}", style = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.primary)
                Column(Modifier.padding(bottom = 8.dp)) {
                    Text(stringResource(R.string.score_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.score_caption), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            ScorePart(stringResource(R.string.score_length), s.length, 40)
            ScorePart(stringResource(R.string.score_brisk), s.brisk, 40)
            ScorePart(stringResource(R.string.score_steady), s.steady, 20)
        }
    }
}

@Composable
private fun ScorePart(label: String, got: Int, of: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(stringResource(R.string.score_part, got, of), style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LinearProgressIndicator(progress = { got.toFloat() / of }, modifier = Modifier.fillMaxWidth(), drawStopIndicator = {})
    }
}

/** Time per km, the bar longer the faster that km went. */
@Composable
private fun SplitsCard(splits: List<WalkAnalysis.Split>) {
    val ctx = LocalContext.current
    val fastest = splits.filter { it.pace > 0 }.minOfOrNull { it.pace } ?: 1
    PlainCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.splits_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.splits_detail), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            splits.forEach { sp ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (sp.meters >= 1000) ctx.getString(R.string.split_km, sp.number) else km(sp.meters),
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(72.dp), maxLines = 1)
                    LinearProgressIndicator(progress = { if (sp.pace > 0) fastest.toFloat() / sp.pace else 0f },
                        modifier = Modifier.weight(1f), drawStopIndicator = {})
                    Text(ctx.getString(R.string.pace_value, sp.pace / 60, sp.pace % 60),
                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"), maxLines = 1)
                }
            }
        }
    }
}

/** Time per heart-rate zone like the watch's "Exercise detail", then the same readings per 5 bpm. */
@Composable
private fun ZonesCard(zones: List<Int>, hrMax: Int, hr: List<Int>) {
    val names = listOf(R.string.zone_1, R.string.zone_2, R.string.zone_3, R.string.zone_4, R.string.zone_5)
    val outline = MaterialTheme.colorScheme.outline
    val total = (hr.size * WalkAnalysis.SAMPLE_S).coerceAtLeast(1)
    val below = total - zones.sum()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    PlainCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.zones_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.zones_means), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.zones_detail, hrMax), style = MaterialTheme.typography.bodySmall, color = muted)
            @Composable
            fun line(name: String, range: String, sec: Int, color: Color) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row {
                    Column(Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.bodyMedium)
                        Text(range, style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("${(100f * sec / total).roundToInt()}%", style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
                        Text(clock(sec), style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = muted)
                    }
                }
                LinearProgressIndicator(progress = { sec.toFloat() / total }, modifier = Modifier.fillMaxWidth(),
                    color = color, trackColor = color.copy(alpha = 0.18f), drawStopIndicator = {})
            }
            fun from(i: Int) = ceil(hrMax * (5 + i) / 10.0).toInt()
            if (below > 0) line(stringResource(R.string.zone_0), stringResource(R.string.zone_below, from(0)), below, outline)
            zones.forEachIndexed { i, sec ->
                line(stringResource(names[i]), if (i < 4) stringResource(R.string.zone_range, from(i), from(i + 1) - 1)
                    else stringResource(R.string.zone_above, from(4)), sec, ZoneColors[i])
            }

            // The fine grain: the same readings per 5 bpm, in their zone's colour.
            val lo = hr.min() / 5; val hi = hr.max() / 5
            val bins = IntArray(hi - lo + 1).also { b -> hr.forEach { b[it / 5 - lo]++ } }
            val top = bins.indices.maxBy { bins[it] }
            HorizontalDivider()
            Text(stringResource(R.string.zones_fine), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.zones_fine_top, (lo + top) * 5, (lo + top) * 5 + 4, clock(bins[top] * WalkAnalysis.SAMPLE_S)),
                style = MaterialTheme.typography.bodySmall, color = muted)
            Canvas(Modifier.fillMaxWidth().height(96.dp)) {
                val slot = size.width / bins.size
                val w = (slot * 0.78f).coerceAtMost(28.dp.toPx())
                bins.forEachIndexed { i, n ->
                    if (n == 0) return@forEachIndexed
                    val z = (((lo + i) * 5 + 2) / hrMax.toFloat() * 10 - 5).let { if (it < 0) -1 else it.toInt().coerceAtMost(4) }
                    val h = (size.height * n / bins[top]).coerceAtLeast(2.dp.toPx())
                    drawRoundRect(if (z < 0) outline else ZoneColors[z], Offset(i * slot + (slot - w) / 2, size.height - h),
                        Size(w, h), CornerRadius(minOf(w, h) / 4))
                }
            }
            Row {
                Text("${lo * 5} bpm", style = MaterialTheme.typography.labelSmall, color = muted, modifier = Modifier.weight(1f))
                Text("${hi * 5 + 4} bpm", style = MaterialTheme.typography.labelSmall, color = muted)
            }
        }
    }
}

/** A line through the walk; values of 0 are gaps (no reading). The dashed line marks "brisk". */
@Composable
private fun ChartCard(title: String, detail: String, values: List<Float>, color: Color, mark: Float?) {
    val outline = MaterialTheme.colorScheme.outline
    PlainCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Canvas(Modifier.fillMaxWidth().height(120.dp).padding(top = 12.dp)) {
                val shown = values.filter { it > 0f }
                if (shown.size < 2) return@Canvas
                val lo = minOf(shown.min(), mark ?: Float.MAX_VALUE) * 0.95f
                val hi = maxOf(shown.max(), mark ?: 0f) * 1.05f
                fun y(v: Float) = size.height * (1f - (v - lo) / (hi - lo).coerceAtLeast(1e-3f))
                val stepX = size.width / (values.size - 1).coerceAtLeast(1)
                if (mark != null) drawLine(outline, Offset(0f, y(mark)), Offset(size.width, y(mark)), 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx())))
                val path = Path()
                var pen = false
                values.forEachIndexed { i, v ->
                    if (v <= 0f) { pen = false; return@forEachIndexed }
                    if (pen) path.lineTo(i * stepX, y(v)) else path.moveTo(i * stepX, y(v))
                    pen = true
                }
                drawPath(path, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

/**
 * The route picture with pinch to zoom, drag when zoomed and double-tap to zoom in or out. One
 * finger on an unzoomed picture is left to the page, so it still scrolls. Above 1.5× it shows
 * the sharper picture once that's loaded.
 */
@Composable
private fun ZoomableRoute(base: android.graphics.Bitmap, sharp: android.graphics.Bitmap?, onZoomedIn: () -> Unit, modifier: Modifier) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val baseImg = remember(base) { base.asImageBitmap() }
    val sharpImg = remember(sharp) { sharp?.asImageBitmap() }
    Box(modifier.clipToBounds()
        .pointerInput(Unit) {
            detectTapGestures(onDoubleTap = { tap ->
                if (scale > 1f) { scale = 1f; offset = Offset.Zero }
                else {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    scale = 2.5f
                    offset = clampOffset((c - tap) * 1.5f, scale, size.width, size.height)
                    onZoomedIn()
                }
            })
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                do {
                    val event = awaitPointerEvent()
                    val fingers = event.changes.count { it.pressed }
                    if (fingers >= 2 || (fingers == 1 && scale > 1f)) {
                        val zoom = event.calculateZoom()
                        val pan = event.calculatePan()
                        val c = Offset(size.width / 2f, size.height / 2f)
                        val g = event.calculateCentroid(useCurrent = true) - c
                        val newScale = (scale * zoom).coerceIn(1f, 5f)
                        // Keep the spot under the fingers where it is while zooming.
                        offset = clampOffset(g - (g - offset) * (newScale / scale) + pan, newScale, size.width, size.height)
                        scale = newScale
                        if (scale > 1.2f) onZoomedIn()
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                } while (event.changes.any { it.pressed })
            }
        }
    ) {
        Image(
            if (scale > 1.5f && sharpImg != null) sharpImg else baseImg,
            stringResource(R.string.route_picture),
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
            },
        )
    }
}

private fun clampOffset(o: Offset, scale: Float, w: Int, h: Int): Offset {
    val mx = (scale - 1f) * w / 2f; val my = (scale - 1f) * h / 2f
    return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
}

/** Intensity minutes of one activity: from its readings for walks and watch workouts; a guided workout in the app counts in full as moderate. */
fun intensityOf(a: Activity, p: WalkAnalysis.Profile): Int =
    if (a.hasDetail) WalkAnalysis.analyse(a.route, a.workout, a.start, a.end, p).intensityMin else a.seconds / 60
