package dev.wristlink

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

/**
 * Draws a walk's route as a picture, optionally on OpenStreetMap tiles (street names), and shares
 * it. Tiles are only fetched when Ven switched "Show streets" on; they're kept in the cache so a
 * walk opened again doesn't fetch them twice. Without the map nothing leaves the phone.
 */
object RouteImage {
    private const val TILE = 256
    private const val TILE_URL = "https://tile.openstreetmap.org/%d/%d/%d.png"
    // OSM's tile policy asks for an app name and a way to reach the maker; the public repo is that.
    private const val USER_AGENT = "WristLink/1 (Android; https://github.com/Ven-triloquist/wristlink)"

    private const val LINE = 0xFF2F6FED.toInt()
    private const val START = 0xFF2FBF71.toInt()
    private const val END = 0xFFF2385A.toInt()

    class Result(val bitmap: Bitmap, val mapFailed: Boolean)

    private fun world(z: Int) = TILE.toDouble() * (1 shl z)
    private fun wx(lon: Double, z: Int) = (lon + 180.0) / 360.0 * world(z)
    private fun wy(lat: Double, z: Int): Double {
        val r = Math.toRadians(lat)
        return (1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0 * world(z)
    }

    /** Zoom and top-left corner (in world pixels) so the route fills about 80% of a w × h picture. */
    private class Frame(val z: Int, val left: Double, val top: Double)

    private fun frame(pts: List<Pair<Double, Double>>, w: Int, h: Int): Frame {
        for (z in 18 downTo 3) {
            val xs = pts.map { wx(it.second, z) }; val ys = pts.map { wy(it.first, z) }
            val minX = xs.min(); val maxX = xs.max(); val minY = ys.min(); val maxY = ys.max()
            if ((maxX - minX <= w * 0.8 && maxY - minY <= h * 0.8) || z == 3)
                return Frame(z, (minX + maxX) / 2 - w / 2.0, (minY + maxY) / 2 - h / 2.0)
        }
        error("unreachable")
    }

    /** The route on a w × h picture. Blocking (may fetch tiles): call it off the main thread. */
    fun render(ctx: Context, pts: List<Pair<Double, Double>>, w: Int, h: Int, map: Boolean, background: Int): Result {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(background)
        if (pts.size < 2) return Result(bmp, false)
        val f = frame(pts, w, h)
        var failed = false
        if (map) failed = !drawTiles(ctx, c, f, w, h)
        drawRoute(c, pts, f, w / 1080f)
        return Result(bmp, failed)
    }

    private fun drawTiles(ctx: Context, c: Canvas, f: Frame, w: Int, h: Int): Boolean {
        val n = 1 shl f.z
        var ok = true
        val tx0 = floor(f.left / TILE).toInt(); val tx1 = floor((f.left + w) / TILE).toInt()
        val ty0 = floor(f.top / TILE).toInt(); val ty1 = floor((f.top + h) / TILE).toInt()
        for (tx in tx0..tx1) for (ty in ty0..ty1) {
            if (ty < 0 || ty >= n) continue
            val x = ((tx % n) + n) % n
            val tile = tile(ctx, f.z, x, ty)
            if (tile == null) { ok = false; continue }
            c.drawBitmap(tile, (tx * TILE - f.left).toFloat(), (ty * TILE - f.top).toFloat(), null)
        }
        return ok
    }

    private fun tile(ctx: Context, z: Int, x: Int, y: Int): Bitmap? {
        val file = File(ctx.cacheDir, "tiles/${z}_${x}_$y.png")
        val fresh = file.exists() && System.currentTimeMillis() - file.lastModified() < 30L * 24 * 3600 * 1000
        if (fresh) BitmapFactory.decodeFile(file.path)?.let { return it }
        return try {
            val conn = URL(TILE_URL.format(z, x, y)).openConnection() as HttpURLConnection
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.connectTimeout = 8000; conn.readTimeout = 8000
            val bytes = conn.inputStream.use { it.readBytes() }
            file.parentFile?.mkdirs()
            file.writeBytes(bytes)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (e: Exception) {
            if (file.exists()) BitmapFactory.decodeFile(file.path) else null
        }
    }

    /** Points further apart than this were recorded with no GPS fix in between (metres). */
    private const val GAP_M = 40.0

    /** True when part of the route was recorded without a GPS fix (drawn dashed). */
    fun hasGaps(pts: List<Pair<Double, Double>>) = pts.zipWithNext().any { (a, b) -> metres(a, b) > GAP_M }

    private fun metres(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
        val k = cos(Math.toRadians((a.first + b.first) / 2))
        val dy = (b.first - a.first) * 111_320.0; val dx = (b.second - a.second) * 111_320.0 * k
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    /** The route as a solid line; stretches without a GPS fix as a dashed straight line, so a shortcut shows as one. */
    private fun drawRoute(c: Canvas, pts: List<Pair<Double, Double>>, f: Frame, k: Float) {
        val solid = Path(); val gaps = Path()
        fun x(p: Pair<Double, Double>) = (wx(p.second, f.z) - f.left).toFloat()
        fun y(p: Pair<Double, Double>) = (wy(p.first, f.z) - f.top).toFloat()
        solid.moveTo(x(pts[0]), y(pts[0]))
        for (i in 1 until pts.size) {
            val a = pts[i - 1]; val b = pts[i]
            if (metres(a, b) > GAP_M) {
                gaps.moveTo(x(a), y(a)); gaps.lineTo(x(b), y(b))
                solid.moveTo(x(b), y(b))
            } else solid.lineTo(x(b), y(b))
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        c.drawPath(solid, stroke.apply { color = Color.WHITE; strokeWidth = 16f * k })
        c.drawPath(solid, stroke.apply { color = LINE; strokeWidth = 9f * k })
        stroke.pathEffect = android.graphics.DashPathEffect(floatArrayOf(14f * k, 14f * k), 0f)
        c.drawPath(gaps, stroke.apply { color = Color.WHITE; strokeWidth = 12f * k })
        c.drawPath(gaps, stroke.apply { color = LINE; strokeWidth = 6f * k })
        val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        fun mark(p: Pair<Double, Double>, col: Int) {
            val x = (wx(p.second, f.z) - f.left).toFloat(); val y = (wy(p.first, f.z) - f.top).toFloat()
            c.drawCircle(x, y, 16f * k, dot.apply { color = Color.WHITE })
            c.drawCircle(x, y, 11f * k, dot.apply { color = col })
        }
        mark(pts.first(), START)
        mark(pts.last(), END)
    }

    /**
     * A picture to share: the route (on the map when it's switched on) with the title and the
     * numbers below it, saved in the cache. Returns the share-sheet intent; blocking, so call it
     * off the main thread and start the intent on it.
     */
    fun shareIntent(ctx: Context, pts: List<Pair<Double, Double>>?, map: Boolean, title: String, lines: List<String>): Intent {
        val w = 1080
        val mapH = if (pts != null && pts.size >= 2) 1080 else 0
        val textH = 120 + 64 * lines.size + 90
        val bmp = Bitmap.createBitmap(w, mapH + textH, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        var mapShown = false
        if (mapH > 0) {
            val r = render(ctx, pts!!, w, mapH, map, 0xFFE9EEF6.toInt())
            c.drawBitmap(r.bitmap, 0f, 0f, null)
            mapShown = map && !r.mapFailed
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1B1F2A.toInt() }
        var y = mapH + 100f
        c.drawText(title, 60f, y, paint.apply { textSize = 60f; typeface = Typeface.DEFAULT_BOLD })
        paint.typeface = Typeface.DEFAULT; paint.textSize = 44f
        lines.forEach { y += 64f; c.drawText(it, 60f, y, paint) }
        paint.textSize = 28f; paint.color = 0xFF5A6275.toInt()
        val foot = if (mapShown) "WristLink · © OpenStreetMap contributors" else "WristLink"
        c.drawText(foot, 60f, (mapH + textH - 40).toFloat(), paint)

        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "wristlink-activity.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, (listOf(title) + lines).joinToString("\n"))
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, title)
    }
}
