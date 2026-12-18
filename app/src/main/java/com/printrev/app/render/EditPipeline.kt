package com.printrev.app.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import kotlin.math.max
import kotlin.math.roundToInt

/** A freehand line. Points are 0..1 of the edited (cropped) picture; width is a share of its width. */
data class Stroke(val points: List<Pair<Float, Float>>, val color: Int, val width: Float)

/** A line of text placed at (x, y) in 0..1 of the edited picture; size is a share of its width. */
data class TextMark(val text: String, val x: Float, val y: Float, val size: Float, val color: Int, val bold: Boolean = true)

/**
 * Everything the light editor can change. Order of work: turn and flip, crop, colour, then the
 * drawings and text on top. Colour is a single 4x5 matrix so the screen preview runs on the GPU and
 * the saved file gets exactly the same result.
 */
data class EditState(
    val rotation: Int = 0,
    val flipH: Boolean = false,
    val cropL: Float = 0f, val cropT: Float = 0f, val cropR: Float = 1f, val cropB: Float = 1f,
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val warmth: Float = 0f,
    val strokes: List<Stroke> = emptyList(),
    val texts: List<TextMark> = emptyList(),
) {
    val hasCrop get() = cropL > 0.001f || cropT > 0.001f || cropR < 0.999f || cropB < 0.999f
    val hasColor get() = brightness != 0f || contrast != 0f || saturation != 0f || warmth != 0f
    val isEmpty get() = rotation == 0 && !flipH && !hasCrop && !hasColor && strokes.isEmpty() && texts.isEmpty()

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
        if (e.rotation == 0 && !e.flipH) return src
        val m = Matrix().apply { if (e.flipH) postScale(-1f, 1f); postRotate(e.rotation.toFloat()) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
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
        val c = crop(o, e)
        val out = Bitmap.createBitmap(c.width, c.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(android.graphics.Color.WHITE)
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        if (e.hasColor) p.colorFilter = ColorMatrixColorFilter(e.colorMatrix())
        canvas.drawBitmap(c, 0f, 0f, p)
        if (c !== o && c !== src) c.recycle()
        if (o !== src) o.recycle()
        drawMarks(canvas, out.width, out.height, e)
        return out
    }

    fun drawMarks(canvas: Canvas, w: Int, h: Int, e: EditState) {
        for (s in e.strokes) {
            if (s.points.isEmpty()) continue
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = s.color; style = Paint.Style.STROKE; strokeWidth = max(1f, s.width * w)
                strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
            }
            val path = Path()
            s.points.forEachIndexed { i, (x, y) -> if (i == 0) path.moveTo(x * w, y * h) else path.lineTo(x * w, y * h) }
            if (s.points.size == 1) path.lineTo(s.points[0].first * w + 0.1f, s.points[0].second * h)
            canvas.drawPath(path, paint)
        }
        for (t in e.texts) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = t.color; textSize = max(4f, t.size * w); textAlign = Paint.Align.CENTER
                typeface = if (t.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }
            val lines = t.text.split('\n')
            val lineH = paint.fontSpacing
            val top = t.y * h - lineH * (lines.size - 1) / 2f
            lines.forEachIndexed { i, line -> canvas.drawText(line, t.x * w, top + i * lineH - (paint.ascent() + paint.descent()) / 2f, paint) }
        }
    }
}
