package dev.wristlink.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.wristlink.health.HealthParser
import java.time.Instant
import java.time.ZoneId

internal fun dayFraction(epochS: Long): Float {
    val t = Instant.ofEpochSecond(epochS).atZone(ZoneId.systemDefault())
    return (t.hour * 3600 + t.minute * 60 + t.second) / 86_400f
}

internal fun hourOf(epochS: Long) = Instant.ofEpochSecond(epochS).atZone(ZoneId.systemDefault()).hour

/** Circular progress ring, like the activity rings in fitness apps. */
@Composable
fun ActivityRing(progress: Float, color: Color, modifier: Modifier, stroke: Dp = 14.dp, trackAlpha: Float = 0.16f) {
    val track = color.copy(alpha = trackAlpha)
    Canvas(modifier) {
        val w = stroke.toPx()
        val d = size.minDimension - w
        val topLeft = Offset((size.width - d) / 2, (size.height - d) / 2)
        drawArc(track, 0f, 360f, false, topLeft, Size(d, d), style = Stroke(w))
        val sweep = 360f * progress.coerceIn(0f, 1f)
        if (sweep > 0f) {
            drawArc(
                Brush.sweepGradient(listOf(color.copy(alpha = 0.75f), color, color)),
                -90f, sweep, false, topLeft, Size(d, d), style = Stroke(w, cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
fun AxisHours() {
    // Each label is centred under its own hour (equal columns put 6:00 under 7:12).
    Layout({
        listOf("0:00", "6:00", "12:00", "18:00", "24:00").forEach {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }, Modifier.fillMaxWidth()) { labels, c ->
        val w = c.maxWidth
        val placed = labels.map { it.measure(Constraints()) }
        layout(w, placed.maxOf { it.height }) {
            placed.forEachIndexed { i, p -> p.place((w * i / 4 - p.width / 2).coerceIn(0, (w - p.width).coerceAtLeast(0)), 0) }
        }
    }
}

/** Rounded bars on a faint track. */
@Composable
fun BarChart(values: IntArray, color: Color, height: Dp = 96.dp) {
    val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    val track = color.copy(alpha = 0.10f)
    Canvas(Modifier.fillMaxWidth().height(height)) {
        val slot = size.width / values.size
        val w = slot * 0.6f
        values.forEachIndexed { i, v ->
            val x = i * slot + (slot - w) / 2
            drawRoundRect(track, Offset(x, 0f), Size(w, size.height), CornerRadius(w / 2))
            if (v > 0) {
                val h = (size.height * v / max).coerceAtLeast(w)
                drawRoundRect(color, Offset(x, size.height - h), Size(w, h), CornerRadius(w / 2))
            }
        }
    }
}

/** Day line chart (x = time of day) with a soft fill under the line. */
@Composable
fun LineChart(
    points: List<HealthParser.Sample>, color: Color, height: Dp = 120.dp,
    fixedMin: Int? = null, fixedMax: Int? = null, fullDay: Boolean = true, showGrid: Boolean = true,
    showDots: Boolean = true,
    /** Day charts only: the highlighted hour, and a tap handler that gets the tapped hour (0–23). */
    selectedHour: Int? = null,
    onTapHour: ((Int) -> Unit)? = null,
) {
    if (points.isEmpty()) return
    val tap by rememberUpdatedState(onTapHour)
    val lo = fixedMin ?: (points.minOf { it.value } - 5)
    val hi = (fixedMax ?: (points.maxOf { it.value } + 5)).coerceAtLeast(lo + 1)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val t0 = points.first().time
    val t1 = points.last().time.coerceAtLeast(t0 + 1)
    val tapModifier = if (onTapHour != null && fullDay) Modifier.pointerInput(Unit) {
        detectTapGestures { o -> tap?.invoke((o.x / size.width * 24).toInt().coerceIn(0, 23)) }
    } else Modifier
    Canvas(Modifier.fillMaxWidth().height(height).then(tapModifier)) {
        if (fullDay && selectedHour != null) {
            val w = size.width / 24
            drawRect(color.copy(alpha = 0.16f), Offset(selectedHour * w, 0f), Size(w, size.height))
        }
        if (showGrid) for (k in 0..2) {
            val y = size.height * k / 2
            drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }
        fun pt(s: HealthParser.Sample) = Offset(
            (if (fullDay) dayFraction(s.time) else (s.time - t0).toFloat() / (t1 - t0)) * size.width,
            size.height * (1 - (s.value - lo).toFloat() / (hi - lo)).coerceIn(0f, 1f),
        )
        // Split into runs; a gap over an hour breaks the line.
        val runs = mutableListOf<MutableList<Offset>>()
        var prev: HealthParser.Sample? = null
        points.forEach { s ->
            if (prev == null || s.time - prev!!.time > 3600) runs.add(mutableListOf())
            runs.last().add(pt(s))
            prev = s
        }
        runs.forEach { run ->
            if (run.size == 1) { drawCircle(color, 3.dp.toPx(), run[0]); return@forEach }
            val line = Path().apply { moveTo(run[0].x, run[0].y); run.drop(1).forEach { lineTo(it.x, it.y) } }
            val fill = Path().apply {
                addPath(line)
                lineTo(run.last().x, size.height); lineTo(run.first().x, size.height); close()
            }
            drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.28f), Color.Transparent)))
            drawPath(line, color, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        if (showDots && points.size < 40) points.forEach { drawCircle(color, 3.dp.toPx(), pt(it)) }
    }
}

/** Sleep stages as one rounded bar, in time order. */
@Composable
fun StageBar(stages: List<Pair<Int, Int>>, height: Dp = 22.dp, colorFor: (Int) -> Color = ::stageColor) {
    val total = stages.sumOf { it.second }.coerceAtLeast(1)
    Row(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(height / 3))) {
        stages.forEach { (stage, minutes) ->
            if (minutes > 0) Box(Modifier.weight(minutes.toFloat() / total).height(height).background(colorFor(stage)))
        }
    }
}

/** Stage colours that read well on the purple sleep tile. */
fun stageColorOnPurple(stage: Int): Color = when (stage) {
    1 -> MetricColors.sleepAwakeOnTile
    2 -> Color.White.copy(alpha = 0.55f)
    3 -> Color.White
    4 -> MetricColors.sleepRemOnTile
    else -> Color.White.copy(alpha = 0.3f)
}

fun stageColor(stage: Int): Color = when (stage) {
    1 -> MetricColors.sleepAwake
    2 -> MetricColors.sleepLight
    3 -> MetricColors.sleep
    4 -> MetricColors.sleepRem
    else -> MetricColors.sleepUnknown
}

@Composable
fun stageName(stage: Int): String = when (stage) {
    1 -> androidx.compose.ui.res.stringResource(dev.wristlink.R.string.stage_awake)
    2 -> androidx.compose.ui.res.stringResource(dev.wristlink.R.string.stage_light)
    3 -> androidx.compose.ui.res.stringResource(dev.wristlink.R.string.stage_deep)
    4 -> androidx.compose.ui.res.stringResource(dev.wristlink.R.string.stage_rem)
    else -> ""
}
