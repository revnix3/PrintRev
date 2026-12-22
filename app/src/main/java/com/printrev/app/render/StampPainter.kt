package com.printrev.app.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.util.LruCache
import com.printrev.core.model.Stamp
import kotlin.math.ceil
import kotlin.math.max

/** Draws watermarks: the same picture of the words (or the logo) goes on previews, prints and PDF files. */
object StampPainter {
    private const val LONG_PX = 1800
    private val made = LruCache<String, Bitmap>(4)

    /** The watermark itself on a clear background, at full strength; null when there is nothing to draw. */
    fun art(s: Stamp): Bitmap? {
        if (s.isEmpty) return null
        val key = s.imageUri ?: "${s.text}|${s.color}|${s.font}|${s.bold}"
        made.get(key)?.let { return it }
        val b = s.imageUri?.let { loadPicture(Uri.parse(it).path, LONG_PX) } ?: words(s) ?: return null
        made.put(key, b)
        return b
    }

    private fun words(s: Stamp): Bitmap? {
        val lines = s.text.trim().lines().map { it.trim() }.filter { it.isNotEmpty() }.take(4)
        if (lines.isEmpty()) return null
        val font = TextFont.entries.firstOrNull { it.name == s.font } ?: TextFont.SANS
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = s.color; textAlign = Paint.Align.CENTER; textSize = 200f
            val face = EditFonts.resolve(font) ?: when (font) { TextFont.SERIF -> Typeface.SERIF; TextFont.MONO -> Typeface.MONOSPACE; else -> Typeface.SANS_SERIF }
            typeface = Typeface.create(face, if (s.bold) Typeface.BOLD else Typeface.NORMAL)
        }
        p.textSize = (200f * LONG_PX / lines.maxOf { p.measureText(it) }.coerceAtLeast(1f)).coerceAtMost(900f)
        // Trimmed to the ink, so "at the edge" means the words and not the font's empty space.
        val boxes = lines.map { l -> Rect().also { p.getTextBounds(l, 0, l.length, it) } }
        val step = p.fontSpacing
        val top = boxes.first().top; val bottom = step * (lines.size - 1) + boxes.last().bottom
        val w = ceil(max(lines.maxOf { p.measureText(it) }, boxes.maxOf { it.width() }.toFloat())).toInt() + 8
        val h = ceil(bottom - top).toInt() + 8
        val out = Bitmap.createBitmap(max(1, w), max(1, h), Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        lines.forEachIndexed { i, l -> c.drawText(l, w / 2f, 4f - top + i * step, p) }
        return out
    }

    /** Draws [s] on a page of [w] x [h] pixels with [pxPerMm]. */
    fun draw(c: Canvas, w: Float, h: Float, pxPerMm: Float, s: Stamp) {
        val art = art(s) ?: return
        val sw = w * s.size; val sh = sw * art.height / art.width
        val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { alpha = (s.opacity.coerceIn(0f, 1f) * 255).toInt() }
        for ((x, y) in s.places((w / pxPerMm).toDouble(), (h / pxPerMm).toDouble(), art.height.toDouble() / art.width)) {
            c.save()
            c.translate(x.toFloat() * pxPerMm, y.toFloat() * pxPerMm)
            c.rotate(-s.angle)
            c.drawBitmap(art, null, RectF(-sw / 2, -sh / 2, sw / 2, sh / 2), p)
            c.restore()
        }
    }

    /** Reads a picture kept by the app with its see-through parts, at most about [long] pixels on its long side. */
    fun loadPicture(path: String?, long: Int): Bitmap? {
        path ?: return null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        if (o.outWidth <= 0) return null
        var sample = 1
        while (max(o.outWidth, o.outHeight) / (sample * 2) >= long) sample *= 2
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    /**
     * A signature photographed on paper, ready to lie on a page: the paper turns clear, soft edges stay soft,
     * and with [ink] set the strokes take that colour.
     */
    fun cutOut(src: Bitmap, ink: Int, removePaper: Boolean): Bitmap {
        if (!removePaper && ink == 0) return src
        val w = src.width; val h = src.height
        val px = IntArray(w * h).also { src.getPixels(it, 0, w, 0, 0, w, h) }
        // The paper's own brightness: the 80th percentile of the picture, so a grey photo works as well as a scan.
        val hist = IntArray(256); var solid = 0
        fun dark(p: Int) = minOf(p shr 16 and 255, p shr 8 and 255, p and 255)
        for (p in px) if (p ushr 24 > 200) { hist[dark(p)]++; solid++ }
        var paper = 255; var n = 0
        while (paper > 0 && n + hist[paper] < solid * 0.2) { n += hist[paper]; paper-- }
        val clear = paper * 0.9f; val full = paper * 0.55f
        for (i in px.indices) {
            val p = px[i]
            var a = p ushr 24
            if (removePaper && solid > px.size / 2) a = (a * ((clear - dark(p)) / (clear - full).coerceAtLeast(1f)).coerceIn(0f, 1f)).toInt()
            px[i] = if (ink != 0) (a shl 24) or (ink and 0xFFFFFF) else (a shl 24) or (p and 0xFFFFFF)
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }
}
