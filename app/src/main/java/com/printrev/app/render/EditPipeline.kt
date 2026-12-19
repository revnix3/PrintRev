package com.printrev.app.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import com.printrev.app.scan.DocScan
import com.printrev.core.image.PixelOps
import com.printrev.core.scan.DocFilter
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What a [Stroke] draws. Shapes keep only their first and last point. */
enum class MarkKind { PEN, PENCIL, CALLIGRAPHY, MARKER, SPRAY, LINE, ARROW, RECT, OVAL, ERASE }

/** A drawn mark. Points are 0..1 of the edited (cropped) picture; width is a share of its width. */
data class Stroke(val points: List<Pair<Float, Float>>, val color: Int, val width: Float, val kind: MarkKind = MarkKind.PEN)

enum class TextFont { SANS, SERIF, MONO, PLEX, NASKH, TAJAWAL, LEMONADA, MARHEY }

/** The app's bundled fonts for text on pictures; set once by the application. */
object EditFonts {
    @Volatile var resolve: (TextFont) -> Typeface? = { null }
}

/** A line of text placed at (x, y) in 0..1 of the edited picture; size is a share of its width. */
data class TextMark(
    val text: String, val x: Float, val y: Float, val size: Float, val color: Int, val bold: Boolean = true,
    val font: TextFont = TextFont.SANS, val box: Boolean = false,
    /** Degrees, clockwise. */
    val rotation: Float = 0f,
)

/**
 * Everything the light editor can change. Order of work: turn and flip, crop, colour, then the
 * drawings and text on top. Colour is a single 4x5 matrix so the screen preview runs on the GPU and
 * the saved file gets exactly the same result.
 */
data class EditState(
    val rotation: Int = 0,
    val flipH: Boolean = false,
    /** Fine turn in degrees, -15..15; the picture grows just enough to hide the corners. */
    val straighten: Float = 0f,
    val cropL: Float = 0f, val cropT: Float = 0f, val cropR: Float = 1f, val cropB: Float = 1f,
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val warmth: Float = 0f,
    val shadows: Float = 0f,
    val highlights: Float = 0f,
    /** 0..1 */
    val sharpen: Float = 0f,
    val vignette: Float = 0f,
    /** The scanner's paper filters, run before everything else in colour. */
    val filter: DocFilter = DocFilter.ORIGINAL,
    val strokes: List<Stroke> = emptyList(),
    /** Areas painted with the object eraser; filled from their surroundings before colour work. */
    val heals: List<Stroke> = emptyList(),
    val texts: List<TextMark> = emptyList(),
) {
    val hasCrop get() = cropL > 0.001f || cropT > 0.001f || cropR < 0.999f || cropB < 0.999f
    val hasColor get() = brightness != 0f || contrast != 0f || saturation != 0f || warmth != 0f
    /** Steps that need the pixels themselves, not just a colour matrix. */
    val hasDetail get() = heals.isNotEmpty() || shadows != 0f || highlights != 0f || sharpen != 0f || vignette != 0f || filter != DocFilter.ORIGINAL
    val isEmpty get() = rotation == 0 && !flipH && straighten == 0f && !hasCrop && !hasColor && !hasDetail && strokes.isEmpty() && texts.isEmpty()

    /** Android/Compose colour matrix (20 floats, row-major, offsets in 0..255). */
    fun colorMatrix(): FloatArray {
        val m = ColorMatrix()
        m.setSaturation((1f + saturation).coerceAtLeast(0f))
        val warm = ColorMatrix().apply { setScale(1f + warmth * 0.12f, 1f + warmth * 0.02f, 1f - warmth * 0.12f, 1f) }
        m.postConcat(warm)
        val c = 1f + contrast
        val t = (1f - c) * 127.5f + brightness * 70f
        m.postConcat(ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f)))
        return m.array
    }
}

object EditPipeline {
    /** Turns and flips [src]. Returns a new bitmap unless nothing changes. */
    fun orient(src: Bitmap, e: EditState): Bitmap {
        val turned = if (e.rotation == 0 && !e.flipH) src else {
            val m = Matrix().apply { if (e.flipH) postScale(-1f, 1f); postRotate(e.rotation.toFloat()) }
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        }
        if (e.straighten == 0f) return turned
        val w = turned.width; val h = turned.height
        val z = PixelOps.straightenZoom(w, h, e.straighten)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val m = Matrix().apply {
            postTranslate(-w / 2f, -h / 2f); postRotate(e.straighten); postScale(z, z); postTranslate(w / 2f, h / 2f)
        }
        Canvas(out).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(turned, m, Paint(Paint.FILTER_BITMAP_FLAG)) }
        if (turned !== src) turned.recycle()
        return out
    }

    /** Returns a copy of [src] with the [heals] areas filled from around them. */
    fun heal(src: Bitmap, heals: List<Stroke>): Bitmap {
        val w = src.width; val h = src.height
        val maskBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val mc = Canvas(maskBmp)
        for (s in heals) drawStroke(mc, w, h, s.copy(color = android.graphics.Color.BLACK, kind = MarkKind.PEN, width = s.width * 1.15f))
        val mp = IntArray(w * h).also { maskBmp.getPixels(it, 0, w, 0, 0, w, h) }
        maskBmp.recycle()
        val mask = BooleanArray(w * h) { (mp[it] ushr 24) > 40 }
        val px = IntArray(w * h).also { src.getPixels(it, 0, w, 0, 0, w, h) }
        com.printrev.core.image.Inpaint.fill(px, w, h, mask)
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.setPixels(px, 0, w, 0, 0, w, h) }
    }

    /** Paper filter first, then shadows and highlights, sharpening and the vignette, in strips. [bmp] must be mutable. */
    fun detail(bmp: Bitmap, e: EditState) {
        if (!e.hasDetail) return
        DocScan.applyFilter(bmp, e.filter)
        val curve = if (e.shadows != 0f || e.highlights != 0f) PixelOps.toneCurve(e.shadows, e.highlights) else null
        val w = bmp.width; val h = bmp.height
        val strip = 96
        // Sharpening needs one untouched row above and below each strip; the row above has already
        // been written back, so its pre-sharpen copy is carried over from the previous strip.
        var carry: IntArray? = null
        var y = 0
        while (y < h) {
            val rows = min(strip, h - y)
            val top = max(0, y - 1); val bottom = min(h, y + rows + 1)
            val n = bottom - top
            val view = IntArray(n * w)
            bmp.getPixels(view, 0, w, 0, top, w, n)
            curve?.let { PixelOps.applyCurve(view, it) }
            val off = y - top
            carry?.let { if (off == 1) it.copyInto(view, 0) }
            carry = view.copyOfRange((off + rows - 1) * w, (off + rows) * w)
            PixelOps.sharpen(view, w, n, e.sharpen)
            val part = view.copyOfRange(off * w, (off + rows) * w)
            PixelOps.vignette(part, w, rows, y, h, e.vignette)
            bmp.setPixels(part, 0, w, 0, y, w, rows)
            y += rows
        }
    }

    fun crop(src: Bitmap, e: EditState): Bitmap {
        if (!e.hasCrop) return src
        val l = (e.cropL * src.width).roundToInt().coerceIn(0, src.width - 1)
        val t = (e.cropT * src.height).roundToInt().coerceIn(0, src.height - 1)
        val r = (e.cropR * src.width).roundToInt().coerceIn(l + 1, src.width)
        val b = (e.cropB * src.height).roundToInt().coerceIn(t + 1, src.height)
        return Bitmap.createBitmap(src, l, t, r - l, b - t)
    }

    /** Full result: orient, crop, colour, then drawings and text. Always returns a new mutable bitmap. */
    fun render(src: Bitmap, e: EditState): Bitmap {
        val o = orient(src, e)
        val c0 = crop(o, e)
        val c = if (e.heals.isEmpty()) c0 else heal(c0, e.heals).also { if (c0 !== o && c0 !== src) c0.recycle() }
        val out = Bitmap.createBitmap(c.width, c.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(android.graphics.Color.WHITE)
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        if (e.hasColor) p.colorFilter = ColorMatrixColorFilter(e.colorMatrix())
        canvas.drawBitmap(c, 0f, 0f, p)
        if (c !== o && c !== src) c.recycle()
        if (o !== src) o.recycle()
        detail(out, e)
        drawMarks(canvas, out.width, out.height, e)
        return out
    }

    fun drawMarks(canvas: Canvas, w: Int, h: Int, e: EditState) {
        for (s in e.strokes) drawStroke(canvas, w, h, s)
        for (t in e.texts) drawText(canvas, w, h, t)
    }

    /** A smooth path through the points: curves through the midpoints instead of corners. */
    private fun smoothPath(pts: List<Pair<Float, Float>>, w: Int, h: Int): Path {
        val path = Path()
        if (pts.isEmpty()) return path
        path.moveTo(pts[0].first * w, pts[0].second * h)
        if (pts.size == 1) { path.lineTo(pts[0].first * w + 0.1f, pts[0].second * h); return path }
        for (i in 1 until pts.size - 1) {
            val (x, y) = pts[i]; val (nx, ny) = pts[i + 1]
            path.quadTo(x * w, y * h, (x + nx) / 2f * w, (y + ny) / 2f * h)
        }
        path.lineTo(pts.last().first * w, pts.last().second * h)
        return path
    }

    fun drawStroke(canvas: Canvas, w: Int, h: Int, s: Stroke) {
        if (s.points.isEmpty()) return
        val width = max(1f, s.width * w)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = s.color; style = Paint.Style.STROKE; strokeWidth = width
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val (x0, y0) = s.points.first().let { it.first * w to it.second * h }
        val (x1, y1) = s.points.last().let { it.first * w to it.second * h }
        when (s.kind) {
            MarkKind.PEN -> canvas.drawPath(smoothPath(s.points, w, h), paint)
            MarkKind.ERASE -> {
                // Shown while painting; the real work happens in heal().
                paint.color = 0x66E53935; canvas.drawPath(smoothPath(s.points, w, h), paint)
            }
            MarkKind.PENCIL -> {
                // Thin, a little uneven and slightly see-through, like graphite.
                paint.strokeWidth = max(1f, width * 0.55f)
                paint.alpha = (paint.alpha * 0.8f).toInt()
                paint.pathEffect = android.graphics.DiscretePathEffect(max(2f, width * 0.9f), width * 0.12f)
                canvas.drawPath(smoothPath(s.points, w, h), paint)
            }
            MarkKind.MARKER -> {
                // A highlighter: flat ends, wide, and always see-through so the print under it shows.
                paint.strokeCap = Paint.Cap.BUTT
                paint.strokeWidth = max(2f, width * 2.6f)
                paint.alpha = min(paint.alpha, 110)
                canvas.drawPath(smoothPath(s.points, w, h), paint)
            }
            MarkKind.CALLIGRAPHY -> {
                // A flat nib held at 45 degrees: thick on one diagonal, hairline on the other.
                val nx = width * 0.9f * 0.7071f; val ny = -width * 0.9f * 0.7071f
                val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.color; style = Paint.Style.FILL }
                val pts = s.points.map { it.first * w to it.second * h }
                if (pts.size == 1) canvas.drawLine(pts[0].first - nx, pts[0].second - ny, pts[0].first + nx, pts[0].second + ny, paint.apply { strokeWidth = 1.5f })
                val path = Path()
                for (i in 1 until pts.size) {
                    val (ax, ay) = pts[i - 1]; val (bx, by) = pts[i]
                    path.moveTo(ax - nx, ay - ny); path.lineTo(ax + nx, ay + ny); path.lineTo(bx + nx, by + ny); path.lineTo(bx - nx, by - ny); path.close()
                }
                canvas.drawPath(path, fill)
            }
            MarkKind.SPRAY -> {
                // Paint mist: dots scattered around the line, the same every time for the same stroke.
                val rnd = java.util.Random(s.points.hashCode().toLong())
                val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.color; alpha = (alpha * 0.7f).toInt() }
                val radius = width * 2.2f
                val dotR = max(0.6f, width * 0.08f)
                for ((x, y) in s.points) repeat(14) {
                    val a = rnd.nextDouble() * Math.PI * 2; val d = radius * kotlin.math.sqrt(rnd.nextDouble()).toFloat()
                    canvas.drawCircle(x * w + d * kotlin.math.cos(a).toFloat(), y * h + d * kotlin.math.sin(a).toFloat(), dotR, dot)
                }
            }
            MarkKind.LINE -> canvas.drawLine(x0, y0, x1, y1, paint)
            MarkKind.ARROW -> {
                canvas.drawLine(x0, y0, x1, y1, paint)
                val len = hypot(x1 - x0, y1 - y0)
                if (len > 1f) {
                    val a = atan2(y1 - y0, x1 - x0)
                    val head = max(paint.strokeWidth * 3.5f, len * 0.08f).coerceAtMost(len * 0.6f)
                    val path = Path().apply {
                        moveTo(x1, y1)
                        lineTo(x1 - head * kotlin.math.cos(a - 0.45f), y1 - head * kotlin.math.sin(a - 0.45f))
                        moveTo(x1, y1)
                        lineTo(x1 - head * kotlin.math.cos(a + 0.45f), y1 - head * kotlin.math.sin(a + 0.45f))
                    }
                    canvas.drawPath(path, paint)
                }
            }
            MarkKind.RECT -> canvas.drawRect(min(x0, x1), min(y0, y1), max(x0, x1), max(y0, y1), paint)
            MarkKind.OVAL -> canvas.drawOval(min(x0, x1), min(y0, y1), max(x0, x1), max(y0, y1), paint)
        }
    }

    fun drawText(canvas: Canvas, w: Int, h: Int, t: TextMark) {
        val base = when (t.font) {
            TextFont.SANS -> Typeface.SANS_SERIF; TextFont.SERIF -> Typeface.SERIF; TextFont.MONO -> Typeface.MONOSPACE
            else -> EditFonts.resolve(t.font) ?: Typeface.SANS_SERIF
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = t.color; textSize = max(4f, t.size * w); textAlign = Paint.Align.CENTER
            typeface = Typeface.create(base, if (t.bold) Typeface.BOLD else Typeface.NORMAL)
        }
        canvas.save()
        canvas.rotate(t.rotation, t.x * w, t.y * h)
        val lines = t.text.split('\n')
        val lineH = paint.fontSpacing
        val top = t.y * h - lineH * (lines.size - 1) / 2f
        if (t.box) {
            // A label behind the text: white for dark ink, near black for light ink.
            val widest = lines.maxOf { paint.measureText(it) }
            val pad = paint.textSize * 0.35f
            val lum = (android.graphics.Color.red(t.color) * 3 + android.graphics.Color.green(t.color) * 6 + android.graphics.Color.blue(t.color)) / 10
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (lum > 150) 0xE6111114.toInt() else 0xEBFFFFFF.toInt() }
            val r = android.graphics.RectF(t.x * w - widest / 2 - pad, top - lineH / 2 - pad * 0.6f, t.x * w + widest / 2 + pad, top + lineH * (lines.size - 0.5f) + pad * 0.6f)
            canvas.drawRoundRect(r, pad, pad, bg)
        }
        lines.forEachIndexed { i, line -> canvas.drawText(line, t.x * w, top + i * lineH - (paint.ascent() + paint.descent()) / 2f, paint) }
        canvas.restore()
    }
}
