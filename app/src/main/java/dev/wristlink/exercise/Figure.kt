package dev.wristlink.exercise

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * One key pose of the stick figure. Angles are absolute, in degrees: 0 points down, 90 forward (right),
 * 180 up, -90 back. In side view "a"/"l" are the far arm/leg and "b"/"r" the near ones;
 * in front view they are the left and right ones on screen.
 */
class Pose(
    val t: Float, val h: Float, val s: Float,
    val a0: Float, val a1: Float, val b0: Float, val b1: Float,
    val l0: Float, val l1: Float, val r0: Float, val r1: Float,
    val f0: Float, val f1: Float, val y: Float, val x: Float, val u: Float,
) {
    private fun values() = floatArrayOf(t, h, s, a0, a1, b0, b1, l0, l1, r0, r1, f0, f1, y, x, u)

    fun lerp(o: Pose, k: Float): Pose {
        val p = values(); val q = o.values()
        val v = FloatArray(p.size) { p[it] + (q[it] - p[it]) * k }
        return Pose(v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7], v[8], v[9], v[10], v[11], v[12], v[13], v[14], v[15])
    }

    companion object {
        /** Parses "t=145 a=90,90 l=80,-15 ..." (same format and defaults as the generator's preview). */
        fun parse(str: String, front: Boolean): Pose {
            val m = HashMap<String, List<Float>>()
            str.trim().split(Regex("\\s+")).filter { it.contains('=') }.forEach { kv ->
                val (k, v) = kv.split('=', limit = 2)
                m[k] = v.split(',').map { it.toFloat() }
            }
            fun pair(k: String, d0: Float, d1: Float): Pair<Float, Float> =
                m[k]?.let { it[0] to (it.getOrNull(1) ?: it[0]) } ?: (d0 to d1)
            fun one(k: String, d: Float) = m[k]?.get(0) ?: d
            val t = one("t", 180f)
            val a = if (front) pair("a", -6f, -4f) else pair("a", -8f, -3f)
            val b = if (front) pair("b", 6f, 4f) else pair("b", 8f, 4f)
            val l = if (front) pair("l", -2f, -2f) else pair("l", 0f, 0f)
            val r = if (front) pair("r", 2f, 2f) else pair("r", 0f, 0f)
            val f = pair("f", 90f, 90f)
            return Pose(t, one("h", t), one("s", 0f), a.first, a.second, b.first, b.second,
                l.first, l.second, r.first, r.second, f.first, f.second, one("y", 0f), one("x", 0f), one("u", 0f))
        }
    }
}

/** Solved joint positions of one pose, in figure units, standing on y = 0. */
class Joints(
    val hip: Offset, val neck: Offset, val head: Offset, val spineCtl: Offset,
    val shA: Offset, val shB: Offset, val hipA: Offset, val hipB: Offset,
    val elA: Offset, val haA: Offset, val elB: Offset, val haB: Offset,
    val knA: Offset, val anA: Offset, val knB: Offset, val anB: Offset,
    val toA: Offset, val toB: Offset,
) {
    fun all() = listOf(hip, neck, shA, shB, hipA, hipB, elA, haA, elB, haB, knA, anA, knB, anB, toA, toB)
}

/** Kinematics, layout and drawing for one exercise's figure. */
class FigureGeometry(private val ex: Library.Exercise) {
    private companion object {
        const val TORSO = 28f; const val NECK = 3f; const val HEAD = 6.5f
        const val UPPER = 14f; const val FORE = 14f; const val THIGH = 17f; const val SHIN = 17f; const val FOOT = 5f
        const val SHOULDER = 7.5f; const val HIPW = 4.5f
        const val RAD = (Math.PI / 180).toFloat()
    }

    private fun dir(a: Float) = Offset(sin(a * RAD), cos(a * RAD))

    fun solve(p: Pose): Joints {
        val front = ex.front
        val dt = dir(p.t)
        val perp = Offset(-dt.y, dt.x)
        val hip = Offset.Zero
        val neck = hip + dt * TORSO
        val shA = neck + perp * (if (front) -SHOULDER else 0f) + dt * p.u
        val shB = neck + perp * (if (front) SHOULDER else 0f) + dt * p.u
        val hipA = hip + perp * (if (front) -HIPW else 0f)
        val hipB = hip + perp * (if (front) HIPW else 0f)
        val head = neck + dir(p.h) * (NECK + HEAD)
        val elA = shA + dir(p.a0) * UPPER; val haA = elA + dir(p.a1) * FORE
        val elB = shB + dir(p.b0) * UPPER; val haB = elB + dir(p.b1) * FORE
        val knA = hipA + dir(p.l0) * THIGH; val anA = knA + dir(p.l1) * SHIN
        val knB = hipB + dir(p.r0) * THIGH; val anB = knB + dir(p.r1) * SHIN
        val toA = if (front) anA + dir(p.l1 - 90f) * 4f else anA + dir(p.l1 + p.f0) * FOOT
        val toB = if (front) anB + dir(p.r1 + 90f) * 4f else anB + dir(p.r1 + p.f1) * FOOT
        val ctl = (hip + neck) / 2f + perp * p.s
        var j = Joints(hip, neck, head, ctl, shA, shB, hipA, hipB, elA, haA, elB, haB, knA, anA, knB, anB, toA, toB)
        // Stand on the floor (lowest joint on y = 0, minus any jump) and keep the anchor in place.
        val maxY = j.all().maxOf { it.y }
        val ax = when (ex.anchor) {
            "feet" -> (anA.x + anB.x) / 2
            "footA" -> anA.x
            "footB" -> anB.x
            "hands" -> (haA.x + haB.x) / 2
            "knees" -> (knA.x + knB.x) / 2
            else -> 0f
        }
        val d = Offset(-ax + p.x, -maxY - p.y)
        j = Joints(j.hip + d, j.neck + d, j.head + d, j.spineCtl + d, j.shA + d, j.shB + d, j.hipA + d, j.hipB + d,
            j.elA + d, j.haA + d, j.elB + d, j.haB + d, j.knA + d, j.anA + d, j.knB + d, j.anB + d, j.toA + d, j.toB + d)
        return j
    }

    /** Bounds over all poses and the transitions between them. */
    private val bounds: FloatArray by lazy {
        var x0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y0 = Float.MAX_VALUE
        val n = ex.frames.size
        for (i in 0 until n) for (k in 0..4) {
            val j = solve(ex.frames[i].lerp(ex.frames[(i + 1) % n], k / 4f))
            (j.all().map { it to 3f } + (j.head to HEAD)).forEach { (p, r) ->
                x0 = min(x0, p.x - r); x1 = max(x1, p.x + r); y0 = min(y0, p.y - r)
            }
        }
        floatArrayOf(x0, x1, y0, 3f)
    }

    private val wallX: Float by lazy { ex.frames.minOf { solve(it).let { j -> min(j.hip.x, j.neck.x) } } - 4.5f }

    private fun ease(k: Float) = if (k < 0.5f) 4 * k * k * k else 1 - (-2 * k + 2).pow(3) / 2

    fun poseAt(ms: Long): Pose {
        val n = ex.frames.size
        if (n == 1) return ex.frames[0]
        val beat = ex.beatMs.coerceAtLeast(100)
        val t = (ms % (beat.toLong() * n)).toFloat() / beat
        val i = floor(t).toInt().coerceIn(0, n - 1)
        var k = t - i
        k = if (k < ex.hold) 0f else (k - ex.hold) / (1 - ex.hold)
        return ex.frames[i].lerp(ex.frames[(i + 1) % n], ease(k.coerceIn(0f, 1f)))
    }

    fun draw(scope: DrawScope, ms: Long, color: Color, floor: Color) = with(scope) {
        val (bx0, bx1, by0, by1) = bounds.let { listOf(it[0], it[1], it[2], it[3]) }
        val pad = 8f
        val sc = min((size.width - 2 * pad) / (bx1 - bx0 + 12f), (size.height - 2 * pad) / (by1 - by0))
        val ox = size.width / 2 - sc * (bx0 + bx1) / 2
        val oy = size.height - pad - sc * by1 + sc * 3f
        fun T(p: Offset) = Offset(ox + p.x * sc, oy + p.y * sc)

        // floor and props
        drawLine(floor, T(Offset(bx0 - 6, 3f)), T(Offset(bx1 + 6, 3f)), strokeWidth = 1.5f * sc / 2, cap = StrokeCap.Round)
        if (ex.prop == "mat") {
            val a = T(Offset(bx0 - 2, 0.5f)); val c = T(Offset(bx1 + 2, 3f))
            drawRoundRect(color.copy(alpha = 0.14f), a, Size(c.x - a.x, c.y - a.y), CornerRadius(sc))
        }
        if (ex.prop == "wall") {
            drawLine(floor, T(Offset(wallX, 3f)), T(Offset(wallX, by0)), strokeWidth = 2.5f * sc / 2)
        }

        val j = solve(poseAt(ms))
        val far = color.copy(alpha = 0.42f)
        fun seg(c: Color, w: Float, pts: List<Offset>) {
            val path = Path().apply {
                val p0 = T(pts[0]); moveTo(p0.x, p0.y)
                for (k in 1 until pts.size) { val p = T(pts[k]); lineTo(p.x, p.y) }
            }
            drawPath(path, c, style = Stroke(w * sc, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        fun spine(c: Color) {
            val a = T(j.hip); val q = T(j.spineCtl); val z = T(j.neck)
            val path = Path().apply { moveTo(a.x, a.y); quadraticBezierTo(q.x, q.y, z.x, z.y) }
            drawPath(path, c, style = Stroke(6.5f * sc, cap = StrokeCap.Round))
        }
        fun head() = drawCircle(color, HEAD * sc, T(j.head))

        if (ex.front) {
            seg(color, 5.2f, listOf(j.hipA, j.knA, j.anA, j.toA)); seg(color, 5.2f, listOf(j.hipB, j.knB, j.anB, j.toB))
            seg(color, 6.5f, listOf(j.hipA, j.hipB)); spine(color); seg(color, 6f, listOf(j.shA, j.shB))
            seg(color, 5.2f, listOf(j.shA, j.elA, j.haA)); seg(color, 5.2f, listOf(j.shB, j.elB, j.haB)); head()
        } else {
            seg(far, 5.2f, listOf(j.shA, j.elA, j.haA)); seg(far, 5.2f, listOf(j.hipA, j.knA, j.anA, j.toA))
            spine(color); head()
            seg(color, 5.2f, listOf(j.hipB, j.knB, j.anB, j.toB)); seg(color, 5.2f, listOf(j.shB, j.elB, j.haB))
        }
    }
}

/** The exercise's stick figure, animating through its key poses while [running]. */
@Composable
fun ExerciseFigure(ex: Library.Exercise, modifier: Modifier, color: Color, floor: Color = color.copy(alpha = 0.25f), running: Boolean = true) {
    var ms by remember(ex.id) { mutableLongStateOf(0L) }
    LaunchedEffect(ex.id, running) {
        if (!running) return@LaunchedEffect
        val start = withFrameMillis { it } - ms
        while (true) withFrameMillis { ms = it - start }
    }
    Canvas(modifier) { ex.geometry.draw(this, ms, color, floor) }
}
