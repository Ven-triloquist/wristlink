package dev.wristlink.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.wristlink.Prefs
import dev.wristlink.R
import dev.wristlink.WatchLink
import dev.wristlink.health.HealthSync
import dev.wristlink.health.Water
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale


/** One measurement in depth: day/week/month, a tap-able chart, the breakdown and insights. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetricScreen(metric: Metric, refresh: Int, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    var period by rememberSaveable { mutableStateOf(Period.DAY) }
    var end by rememberSaveable { mutableStateOf(LocalDate.now()) }
    var selected by remember { mutableStateOf<Int?>(null) }
    var data by remember { mutableStateOf<MetricData?>(null) }
    var todo by remember { mutableStateOf<Insight?>(null) }
    var why by remember { mutableStateOf<List<String>>(emptyList()) }
    var waterMl by remember { mutableIntStateOf(0) }
    // Left open past midnight: a page that showed today moves along to the new day.
    var today by rememberSaveable { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(refresh) {
        val now = LocalDate.now()
        if (now != today) { if (end == today) end = now; today = now }
    }
    LaunchedEffect(metric, refresh) {
        todo = withContext(Dispatchers.IO) { Coach.forMetric(ctx, metric) }
        if (metric == Metric.WATER) waterMl = withContext(Dispatchers.IO) { Water.today(ctx) }
    }
    LaunchedEffect(metric, period, end) { selected = null; why = emptyList() }
    LaunchedEffect(metric, period, end, refresh) {
        data = withContext(Dispatchers.IO) { loadMetric(ctx, metric, period, end) }
        why = withContext(Dispatchers.IO) { Coach.why(ctx, metric, period, end) }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(stringResource(metric.title)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
                actions = {
                    // Nothing to sync for water: you enter it yourself.
                    if (metric != Metric.WATER) IconButton(
                        enabled = WatchLink.state == WatchLink.State.CONNECTED && !HealthSync.running,
                        onClick = { WatchLink.syncHealthNow() },
                    ) { Icon(Icons.Filled.Refresh, stringResource(R.string.sync_now)) }
                },
            )
        },
    ) { pad ->
        // No list before there is something to scroll: it would forget where you were.
        val d = data ?: return@Scaffold
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    Period.entries.forEachIndexed { i, p ->
                        SegmentedButton(
                            selected = period == p,
                            onClick = { period = p },
                            shape = SegmentedButtonDefaults.itemShape(i, Period.entries.size),
                        ) { Text(stringResource(p.label)) }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { end = end.minusDays(period.days.toLong()) }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.previous))
                    }
                    Text(periodLabel(period, end), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                    IconButton(enabled = end < LocalDate.now(), onClick = {
                        end = end.plusDays(period.days.toLong()).let { if (it > LocalDate.now()) LocalDate.now() else it }
                    }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.next)) }
                }
            }
            item { Hero(metric, d) }
            if (metric == Metric.WATER && end == LocalDate.now()) item(key = "water") { WaterCard(waterMl) }
            if (d.empty) {
                item {
                    Text(stringResource(if (metric == Metric.WATER) R.string.water_none else R.string.no_data_period), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(24.dp))
                }
                if (metric == Metric.SLEEP) item { SleepMissingCard() }
                return@LazyColumn
            }
            // Advice is about now, so not while looking back.
            val advice = todo.takeIf { end == LocalDate.now() }
            item { ExplainCard(metric, why, advice, onOpen) }
            item { ChartCard(metric, period, d, selected) { selected = if (selected == it) null else it } }
            d.stressShares?.let { shares -> item { StressShareCard(shares) } }
            // For these the only finding of the day is what the advice at the top already says.
            val repeats = advice != null && period == Period.DAY && metric in setOf(Metric.SPO2, Metric.HRV, Metric.BREATHING)
            if (d.insights.isNotEmpty() && !repeats) item { InsightsCard(d.insights, onOpen) }
            item { BreakdownCard(metric, period, d) }
        }
    }
}

@Composable
private fun periodLabel(period: Period, end: LocalDate): String {
    val f = DateTimeFormatter.ofPattern("d MMM")
    return when (period) {
        Period.DAY -> when (end) {
            LocalDate.now() -> stringResource(R.string.today_title)
            LocalDate.now().minusDays(1) -> stringResource(R.string.yesterday)
            else -> end.format(DateTimeFormatter.ofPattern("EEEE d MMMM"))
        }
        else -> end.minusDays(period.days - 1L).format(f) + " – " + end.format(f)
    }
}

@Composable
private fun Hero(metric: Metric, d: MetricData) {
    GradientCard(metric.gradient, {}, Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).background(Color.White.copy(alpha = 0.22f), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(painterResource(metric.icon), null, Modifier.size(22.dp), tint = Color.White)
                }
                Spacer(Modifier.width(12.dp))
                Text(d.caption, style = MaterialTheme.typography.labelLarge, color = OnGradient.text, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(d.headline, style = bigNumber.copy(fontSize = bigNumber.fontSize * 1.25f), color = Color.White)
                if (d.unit.isNotEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    Text(d.unit, style = MaterialTheme.typography.titleMedium, color = OnGradient.text, modifier = Modifier.padding(bottom = 8.dp))
                }
            }
            if (d.stats.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    d.stats.forEach { s ->
                        Column(
                            Modifier.weight(1f).background(OnGradient.chip, RoundedCornerShape(14.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Text(s.value, style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1)
                            Text(s.label, style = MaterialTheme.typography.labelSmall, color = OnGradient.text, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/** The card every page uses: white by day, a shade above the background in dark mode. */
@Composable
internal fun PlainCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), content = content)

@Composable
internal fun SectionCard(title: String, content: @Composable () -> Unit) {
    PlainCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

private fun valueText(ctx: android.content.Context, metric: Metric, b: Bucket): String {
    val v = b.value ?: return "–"
    return when (metric) {
        Metric.STEPS -> "%,d %s".format(v.toInt(), ctx.getString(R.string.steps_unit))
        Metric.SLEEP -> duration((v * 60).toInt())
        Metric.WATER -> ctx.getString(R.string.litres_n, Water.litres(v.toInt()))
        Metric.HEART -> "%d bpm".format(v.toInt()) + rangeText(b)
        Metric.SPO2 -> "%d%%".format(v.toInt()) + rangeText(b)
        Metric.HRV -> "%d ms".format(v.toInt()) + rangeText(b)
        Metric.NOISE -> "%d dB".format(v.toInt()) + rangeText(b)
        else -> "%d".format(v.toInt()) + rangeText(b)
    }
}

private fun rangeText(b: Bucket) = if (b.min != null && b.max != null && b.min != b.max) "  (${b.min}–${b.max})" else ""

private fun bucketLabel(period: Period, b: Bucket): String =
    if (period == Period.DAY) "%02d:00".format(b.hour ?: 0) else shortDay(b.date)

@Composable
private fun ChartCard(metric: Metric, period: Period, d: MetricData, selected: Int?, onSelect: (Int) -> Unit) {
    val ctx = LocalContext.current
    SectionCard(stringResource(if (period == Period.DAY) R.string.through_the_day else R.string.per_day)) {
        if (period == Period.DAY && metric == Metric.SLEEP) {
            d.sleep?.let { s ->
                if (s.stages.isNotEmpty()) StageBar(s.stages, height = 28.dp)
                Row(Modifier.fillMaxWidth()) {
                    Text(clock(s.start), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Text(clock(s.end), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                StageLegend(s)
            }
            return@SectionCard
        }
        // what the selected bar says, or a hint
        val sel = selected?.let { d.buckets.getOrNull(it) }
        val lineChart = period == Period.DAY && metric != Metric.STEPS && metric != Metric.WATER && d.samples.size > 1
        Text(
            when {
                sel != null -> bucketLabel(period, sel) + " · " + valueText(ctx, metric, sel)
                lineChart -> stringResource(R.string.tap_chart_hour)
                else -> stringResource(R.string.tap_for_details)
            },
            style = MaterialTheme.typography.labelLarge,
            color = if (sel != null) metric.color else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (lineChart) {
            val r = metric.fixedRange
            LineChart(
                d.samples, metric.color, height = 170.dp, fixedMin = r?.first, fixedMax = r?.second,
                selectedHour = selected, onTapHour = onSelect,
            )
            AxisHours()
        } else {
            val goal = when {
                metric == Metric.STEPS && period != Period.DAY -> Prefs.stepGoal(ctx).toFloat()
                metric == Metric.SLEEP -> 8f
                metric == Metric.WATER && period != Period.DAY -> Prefs.waterGoal(ctx).toFloat()
                else -> null
            }
            PeriodChart(
                d.buckets, metric.color, range = metric !in setOf(Metric.STEPS, Metric.SLEEP, Metric.WATER), goal = goal,
                selected = selected, onSelect = onSelect, fixed = metric.fixedRange, stacked = metric == Metric.SLEEP,
            )
            if (period == Period.DAY) AxisHours() else DayLabels(d.buckets, period)
        }
    }
}

@Composable
private fun DayLabels(buckets: List<Bucket>, period: Period) {
    Row(Modifier.fillMaxWidth()) {
        buckets.forEachIndexed { i, b ->
            val text = when {
                period == Period.WEEK -> b.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).take(2)
                i % 5 == 0 || i == buckets.lastIndex -> "${b.date.dayOfMonth}"
                else -> ""
            }
            Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
        }
    }
}

/**
 * Bars per hour or day. [range] draws min–max whiskers with the average as a dot; [stacked] draws sleep stages.
 * Tap a bar to select it.
 */
@Composable
fun PeriodChart(
    buckets: List<Bucket>, color: Color, range: Boolean, goal: Float?, selected: Int?, onSelect: (Int) -> Unit,
    fixed: Pair<Int, Int>? = null, stacked: Boolean = false, height: Dp = 170.dp,
) {
    val track = color.copy(alpha = 0.08f)
    val goalColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    val values = buckets.mapNotNull { it.value }
    val lo: Float; val hi: Float
    if (range) {
        val mins = buckets.mapNotNull { it.min?.toFloat() ?: it.value }
        val maxs = buckets.mapNotNull { it.max?.toFloat() ?: it.value }
        lo = fixed?.first?.toFloat() ?: ((mins.minOrNull() ?: 0f) - 5f)
        hi = fixed?.second?.toFloat() ?: ((maxs.maxOrNull() ?: 1f) + 5f)
    } else {
        lo = 0f
        hi = maxOf(values.maxOrNull() ?: 1f, goal ?: 0f) * 1.08f
    }
    val span = (hi - lo).coerceAtLeast(1f)
    Canvas(
        Modifier.fillMaxWidth().height(height).pointerInput(buckets.size) {
            detectTapGestures { o -> onSelect((o.x / size.width * buckets.size).toInt().coerceIn(0, buckets.size - 1)) }
        }
    ) {
        val slot = size.width / buckets.size
        val w = (slot * 0.62f).coerceAtMost(28.dp.toPx())
        fun y(v: Float) = size.height * (1 - ((v - lo) / span).coerceIn(0f, 1f))
        buckets.forEachIndexed { i, b ->
            val x = i * slot + (slot - w) / 2
            val dim = selected != null && selected != i
            val c = if (dim) color.copy(alpha = 0.35f) else color
            drawRoundRect(track, Offset(x, 0f), Size(w, size.height), CornerRadius(w / 2))
            val v = b.value ?: return@forEachIndexed
            when {
                stacked && b.stages != null -> {
                    // sleep stages from the bottom up, in hours
                    var top = size.height
                    b.stages.forEach { (stage, minutes) ->
                        if (minutes <= 0) return@forEach
                        val h = size.height * (minutes / 60f) / span
                        val sc = stageColor(stage).let { if (dim) it.copy(alpha = 0.35f) else it }
                        drawRect(sc, Offset(x, top - h), Size(w, h))
                        top -= h
                    }
                }
                range -> {
                    val a = y((b.max ?: v.toInt()).toFloat()); val z = y((b.min ?: v.toInt()).toFloat())
                    drawRoundRect(c.copy(alpha = if (dim) 0.18f else 0.35f), Offset(x, a), Size(w, (z - a).coerceAtLeast(w)), CornerRadius(w / 2))
                    drawCircle(c, w / 2.4f, Offset(x + w / 2, y(v)))
                }
                else -> {
                    val top = y(v)
                    drawRoundRect(c, Offset(x, top), Size(w, (size.height - top).coerceAtLeast(w)), CornerRadius(w / 2))
                }
            }
        }
        goal?.let { gv ->
            val gy = y(gv)
            drawLine(goalColor, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
        }
    }
}

@Composable
private fun StressShareCard(shares: IntArray) {
    val colors = StressLevelColors
    val labels = listOf(R.string.stress_relaxed, R.string.stress_normal, R.string.stress_medium, R.string.stress_high)
    SectionCard(stringResource(R.string.stress_levels)) {
        Row(Modifier.fillMaxWidth().height(18.dp).clip(RoundedCornerShape(9.dp))) {
            shares.forEachIndexed { i, p -> if (p > 0) Box(Modifier.weight(p.toFloat()).height(18.dp).background(colors[i])) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            shares.forEachIndexed { i, p ->
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).background(colors[i], CircleShape))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(labels[i]), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("$p%", style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
}

@Composable
private fun InsightsCard(insights: List<Insight>, onOpen: (String) -> Unit) {
    SectionCard(stringResource(R.string.insights)) {
        insights.forEachIndexed { i, ins ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            InsightRow(ins, onOpen)
        }
    }
}

/** What to do about the number and why it looks like this; what it means is one tap away. */
@Composable
private fun ExplainCard(metric: Metric, why: List<String>, todo: Insight?, onOpen: (String) -> Unit) {
    val meaningOnly = todo == null && why.isEmpty()
    var open by rememberSaveable { mutableStateOf(false) }
    SectionCard(stringResource(if (todo != null) R.string.do_title else if (meaningOnly) R.string.mean_title else R.string.why_title)) {
        if (todo != null) InsightRow(todo, onOpen)
        if (why.isNotEmpty()) {
            if (todo != null) Text(stringResource(R.string.why_title), style = MaterialTheme.typography.titleSmall)
            why.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
        if (!meaningOnly) TextButton(onClick = { open = !open }, contentPadding = PaddingValues(horizontal = 0.dp)) {
            Text(stringResource(if (open) R.string.mean_hide else R.string.mean_title))
        }
        if (open || meaningOnly) Text(stringResource(Coach.meaning(metric)), style = MaterialTheme.typography.bodyMedium)
    }
}

/** One line of advice; a tap opens the reasons and the button. */
@Composable
internal fun FoldRow(title: String, tone: Tone, content: @Composable () -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = stringResource(if (open) R.string.fold_hide else R.string.fold_show)) { open = !open }
                .heightIn(min = 48.dp).padding(horizontal = 18.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_bulb), null, Modifier.size(18.dp), tint = toneColor(tone))
            Spacer(Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (open) Column(Modifier.padding(start = 48.dp, end = 18.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
    }
}

/** The explanation and button of an insight whose title is already on screen. */
@Composable
internal fun InsightBody(ins: Insight, onOpen: (String) -> Unit) {
    Text(ins.text, style = MaterialTheme.typography.bodyMedium)
    if (ins.action != null && ins.actionLabel != null) {
        TextButton(onClick = { onOpen(ins.action) }, contentPadding = PaddingValues(horizontal = 0.dp)) { Text(ins.actionLabel) }
    }
}

@Composable
private fun toneColor(t: Tone) = when (t) { Tone.GOOD -> StatusColors.good; Tone.WARN -> StatusColors.warn; Tone.INFO -> MaterialTheme.colorScheme.primary }

/** One finding or piece of advice, with a button when there is something to start or open. */
@Composable
internal fun InsightRow(ins: Insight, onOpen: (String) -> Unit) {
    Row(verticalAlignment = Alignment.Top) {
        val c = toneColor(ins.tone)
        Box(Modifier.padding(top = 2.dp).size(26.dp).background(c.copy(alpha = 0.15f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_bulb), null, Modifier.size(15.dp), tint = c)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            if (ins.title != null) Text(ins.title, style = MaterialTheme.typography.titleMedium)
            InsightBody(ins, onOpen)
        }
    }
}

@Composable
private fun BreakdownCard(metric: Metric, period: Period, d: MetricData) {
    val ctx = LocalContext.current
    var open by rememberSaveable { mutableStateOf(false) }
    SectionCard(stringResource(R.string.breakdown)) {
        TextButton(onClick = { open = !open }, contentPadding = PaddingValues(horizontal = 0.dp)) {
            Text(stringResource(if (open) R.string.numbers_hide else R.string.numbers_show))
        }
        if (!open) return@SectionCard
        if (period == Period.DAY && metric == Metric.SLEEP) {
            val s = d.sleep ?: return@SectionCard
            val t = s.totalMin.coerceAtLeast(1)
            listOf(
                Triple(3, s.deepMin, "13–23%"), Triple(2, s.lightMin, "45–55%"), Triple(4, s.remMin, "20–25%"), Triple(1, s.awakeMin, "< 10%"),
            ).forEach { (stage, minutes, typical) ->
                BreakdownRow(stageName(stage), "${duration(minutes)} · ${100 * minutes / t}%", stringResource(R.string.typical, typical),
                    minutes / t.toFloat(), stageColor(stage))
            }
            return@SectionCard
        }
        val rows = d.buckets.filter { it.value != null && (metric !in setOf(Metric.STEPS, Metric.WATER) || it.value > 0f) }.let { if (period == Period.DAY) it else it.reversed() }
        if (rows.isEmpty()) {
            Text(stringResource(R.string.no_data_period), color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@SectionCard
        }
        val max = rows.maxOf { it.value!! }.coerceAtLeast(1f)
        rows.forEach { b ->
            BreakdownRow(bucketLabel(period, b), valueText(ctx, metric, b), null, b.value!! / max, metric.color)
        }
    }
}

@Composable
private fun BreakdownRow(label: String, value: String, note: String?, fraction: Float, color: Color) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(value, style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(4.dp))
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(color.copy(alpha = 0.12f))) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0.02f, 1f)).height(6.dp).background(color, RoundedCornerShape(3.dp)))
        }
        if (note != null) Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Why sleep can be missing: the watch hands each night out once, often to VeryFit. */
@Composable
private fun SleepMissingCard() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Only blame VeryFit when WristLink actually saw it using the watch in the last 3 days.
    val veryFit = dev.wristlink.Setup.veryFitInstalled(ctx) &&
        System.currentTimeMillis() - dev.wristlink.Prefs.veryFitSeenAt(ctx) < 3 * 24 * 3_600_000L
    PlainCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.sleep_missing_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(if (veryFit) R.string.sleep_missing_veryfit else R.string.sleep_missing_other),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            if (veryFit) androidx.compose.material3.FilledTonalButton(
                onClick = { dev.wristlink.Setup.openVeryFitSettings(ctx) }, modifier = Modifier.padding(top = 12.dp),
            ) { Text(stringResource(R.string.open_veryfit_settings)) }
        }
    }
}
