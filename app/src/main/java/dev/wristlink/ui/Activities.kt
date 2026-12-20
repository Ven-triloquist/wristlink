package dev.wristlink.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
 * One thing Ven did: a workout or breathing session in the app, a workout the watch recorded,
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
    return (walks + watchOnly + phone).sortedByDescending { it.start }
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

/** One row: route shape or icon, name, when and how far; a chevron when it opens a detail page. */
@Composable
fun ActivityRow(a: Activity, onOpen: (String) -> Unit) {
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
            Text(zoned(a.start).format(dateTime) + " · " + activitySummary(ctx, a), maxLines = 2, overflow = TextOverflow.Ellipsis)
        },
        trailingContent = if (a.hasDetail) { { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) } } else null,
    )
}

/** "Done recently" on the Exercise tab: the newest three, and a way to the rest. */
@Composable
fun DoneCard(list: List<Activity>, onOpen: (String) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Text(stringResource(R.string.done_title), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
            if (list.isEmpty()) Text(stringResource(R.string.done_empty), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            list.take(3).forEachIndexed { i, a ->
                if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                ActivityRow(a, onOpen)
            }
            if (list.size > 3) TextButton(onClick = { onOpen("activities") }, Modifier.padding(horizontal = 8.dp)) {
                Text(stringResource(R.string.see_all, list.size))
            }
        }
    }
}

/** Everything done, grouped by month with the month's count and distance. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivitiesScreen(refresh: Int, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    var list by remember { mutableStateOf<List<Activity>?>(null) }
    LaunchedEffect(refresh) { list = withContext(Dispatchers.IO) { loadActivities(ctx) } }
    val monthFmt = remember { DateTimeFormatter.ofPattern("LLLL yyyy") }
    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(R.string.activities_title)) }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
        })
    }) { pad ->
        val all = list
        if (all == null) Box(Modifier.fillMaxSize().padding(pad), Alignment.Center) { CircularProgressIndicator() }
        else LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            all.groupBy { java.time.YearMonth.from(zoned(it.start)) }.forEach { (month, items) ->
                item(key = "m:$month") {
                    Column(Modifier.padding(start = 4.dp, top = 8.dp)) {
                        Text(month.format(monthFmt).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(R.string.month_summary, items.size, "%.1f".format(items.sumOf { it.distanceM } / 1000.0)),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                item(key = "c:$month") {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(vertical = 4.dp)) {
                            items.forEachIndexed { i, a ->
                                if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                                ActivityRow(a, onOpen)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One walk or watch workout: route (optionally on a street map), numbers, heart rate, share. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityScreen(start: Long, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var a by remember { mutableStateOf<Activity?>(null) }
    LaunchedEffect(start) { a = withContext(Dispatchers.IO) { loadActivities(ctx).firstOrNull { it.start == start } } }
    var mapOn by remember { mutableStateOf(Prefs.mapOn(ctx)) }
    var picture by remember { mutableStateOf<RouteImage.Result?>(null) }
    var loading by remember { mutableStateOf(false) }
    val bg = MaterialTheme.colorScheme.surfaceContainerHigh.toArgb()
    LaunchedEffect(a, mapOn) {
        val pts = a?.route?.points ?: return@LaunchedEffect
        if (pts.size < 2) return@LaunchedEffect
        loading = true
        picture = withContext(Dispatchers.IO) { RouteImage.render(ctx, pts, 1080, 810, mapOn, bg) }
        loading = false
    }
    val act = a
    val lines = act?.let { statLines(ctx, it) }.orEmpty()
    Scaffold(topBar = {
        TopAppBar(title = { Text(act?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
        }, actions = {
            if (act != null) IconButton(onClick = {
                val title = act.title + " · " + zoned(act.start).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
                scope.launch {
                    val send = withContext(Dispatchers.IO) {
                        RouteImage.shareIntent(ctx, act.route?.points, mapOn, title, lines.map { it.first + ": " + it.second })
                    }
                    ctx.startActivity(send)
                }
            }) { Icon(Icons.Filled.Share, stringResource(R.string.share)) }
        })
    }) { pad ->
        if (act == null) { Box(Modifier.fillMaxSize().padding(pad), Alignment.Center) { CircularProgressIndicator() }; return@Scaffold }
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val s = zoned(act.start); val e = zoned(act.end)
            Text(s.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)) + " · " +
                s.format(DateTimeFormatter.ofPattern("HH:mm")) + "–" + e.format(DateTimeFormatter.ofPattern("HH:mm")),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

            if (act.route != null && act.route.points.size >= 2) {
                Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(MaterialTheme.shapes.large)) {
                    val p = picture
                    if (p != null) Image(p.bitmap.asImageBitmap(), stringResource(R.string.route_picture), Modifier.fillMaxSize())
                    else RouteShape(act.route.points, Modifier.fillMaxSize().padding(32.dp))
                    if (loading) CircularProgressIndicator(Modifier.align(Alignment.Center).size(32.dp))
                }
                if (mapOn) Text(stringResource(if (picture?.mapFailed == true) R.string.map_failed else R.string.map_credit),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text(stringResource(R.string.map_switch)) },
                    supportingContent = { Text(stringResource(R.string.map_switch_detail)) },
                    trailingContent = { Switch(mapOn, { mapOn = it; Prefs.setMapOn(ctx, it) }) },
                )
            }

            lines.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { (label, value) -> StatTile(label, value, Modifier.weight(1f)) }
                    if (row.size == 1) Box(Modifier.weight(1f))
                }
            }

            val hr = act.workout?.hr?.filter { it in 30..230 }.orEmpty()
            if (hr.size >= 2) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.hr_chart_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.hr_chart_detail, hr.min(), hr.max()),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        HrLine(hr, Modifier.fillMaxWidth().height(120.dp).padding(top = 12.dp))
                    }
                }
            }

            Text(stringResource(when {
                act.route != null && act.workout != null -> R.string.source_both
                act.route != null -> R.string.source_phone
                else -> R.string.source_watch
            }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Label and value pairs for the tiles and the shared picture; only the numbers that exist. */
private fun statLines(ctx: Context, a: Activity): List<Pair<String, String>> {
    val w = a.workout
    val sec = a.seconds
    return listOfNotNull(
        a.distanceM.takeIf { it > 0 }?.let { ctx.getString(R.string.stat_distance) to km(it) },
        (ctx.getString(R.string.stat_duration) to (if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, sec / 60 % 60, sec % 60)
            else "%d:%02d".format(sec / 60, sec % 60))),
        a.distanceM.takeIf { it >= 100 && sec > 0 }?.let {
            val pace = (sec * 1000.0 / it).toInt()
            ctx.getString(R.string.stat_pace) to ctx.getString(R.string.pace_value, pace / 60, pace % 60)
        },
        w?.steps?.takeIf { it > 0 }?.let { ctx.getString(R.string.stat_steps) to "%,d".format(it) },
        w?.kcal?.takeIf { it > 0 }?.let { ctx.getString(R.string.stat_kcal) to "$it kcal" },
        w?.avgHr?.takeIf { it > 0 }?.let { ctx.getString(R.string.stat_hr) to ctx.getString(R.string.hr_value, it, w.maxHr) },
    )
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(14.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"), maxLines = 1)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
    }
}

/** Heart rate through the workout, one sample per few seconds. */
@Composable
private fun HrLine(hr: List<Int>, modifier: Modifier) {
    val color = MetricColors.heart
    Canvas(modifier) {
        val lo = hr.min() - 5; val hi = hr.max() + 5
        val path = Path()
        hr.forEachIndexed { i, v ->
            val x = size.width * i / (hr.size - 1)
            val y = size.height * (1f - (v - lo).toFloat() / (hi - lo))
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
