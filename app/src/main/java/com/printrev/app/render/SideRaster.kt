package com.printrev.app.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.printrev.core.color.ByteLut
import com.printrev.core.duplex.PageRef
import com.printrev.core.layout.PlacedPage
import com.printrev.core.layout.SheetFormat
import com.printrev.core.layout.SideSpec
import com.printrev.core.raster.PageRaster
import java.io.Closeable
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Renders one side of a sheet in horizontal bands, so a full A4 page at 600 dpi never has to sit in
 * memory at once. Each source page is rendered once (at most [maxSourcePx] on its long side) and then
 * drawn into every band it touches.
 */
class SideRaster(
    private val spec: SideSpec,
    private val fmt: SheetFormat,
    private val docFor: (Int) -> PrintableDocument,
    private val rotate180: Boolean = false,
    private val mirror: Boolean = false,
    private val lut: ByteLut? = null,
    private val watermark: String? = null,
    private val bandHeight: Int = 256,
    private val maxSourcePx: Int = 4200,
) : PageRaster, Closeable {
    override val widthPx: Int = fmt.widthPx
    override val heightPx: Int = fmt.heightPx

    private val band = Bitmap.createBitmap(widthPx, bandHeight, Bitmap.Config.ARGB_8888)
    private val bandCanvas = Canvas(band)
    private val rowPixels = IntArray(widthPx)
    private var bandTop = -1
    private val sources = HashMap<String, Bitmap>()
    private val filter = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    override fun readRgb(y: Int, rows: Int, out: ByteArray) {
        var o = 0
        for (r in y until y + rows) {
            val top = (r / bandHeight) * bandHeight
            if (top != bandTop) renderBand(top)
            band.getPixels(rowPixels, 0, widthPx, 0, r - top, widthPx, 1)
            val rowStart = o
            for (x in 0 until widthPx) {
                val p = rowPixels[x]
                out[o] = (p shr 16).toByte(); out[o + 1] = (p shr 8).toByte(); out[o + 2] = p.toByte()
                o += 3
            }
            lut?.applyRgb(out, rowStart, widthPx)
        }
    }

    private fun renderBand(top: Int) {
        bandTop = top
        bandCanvas.save()
        bandCanvas.drawColor(Color.WHITE)
        bandCanvas.translate(0f, -top.toFloat())
        drawSide(bandCanvas, 1.0, whole = false)
        bandCanvas.restore()
    }

    /** Draws the side in sheet pixels; [detail] scales the source pages, [whole] draws all of it, not one band. */
    private fun drawSide(canvas: Canvas, detail: Double, whole: Boolean) {
        if (rotate180) canvas.rotate(180f, widthPx / 2f, heightPx / 2f)
        if (mirror) canvas.scale(-1f, 1f, widthPx / 2f, 0f)
        for (p in spec.pages) drawPlaced(canvas, p, detail, whole)
        drawDecorations(canvas)
    }

    private fun drawPlaced(canvas: Canvas, p: PlacedPage, detail: Double, whole: Boolean) {
        val d = p.placement.dest
        val clip = p.placement.clip
        // Skip pages that don't touch this band (cheap test in sheet coordinates; skipped when rotated180).
        if (!whole && !rotate180 && (clip.bottom < bandTop || clip.top > bandTop + bandHeight)) return
        val contentW = if (p.placement.rotate90) d.height else d.width
        val contentH = if (p.placement.rotate90) d.width else d.height
        val bmp = source(p.ref, contentW * detail, contentH * detail)
        canvas.save()
        canvas.clipRect(clip.left.toFloat(), clip.top.toFloat(), clip.right.toFloat(), clip.bottom.toFloat())
        val src = p.crop?.let {
            android.graphics.Rect((it.left * bmp.width).roundToInt(), (it.top * bmp.height).roundToInt(),
                (it.right * bmp.width).roundToInt(), (it.bottom * bmp.height).roundToInt())
        }
        if (p.placement.rotate90) {
            canvas.translate(d.centerX.toFloat(), d.centerY.toFloat())
            canvas.rotate(90f)
            canvas.drawBitmap(bmp, src, RectF((-contentW / 2).toFloat(), (-contentH / 2).toFloat(), (contentW / 2).toFloat(), (contentH / 2).toFloat()), filter)
        } else {
            canvas.drawBitmap(bmp, src, RectF(d.left.toFloat(), d.top.toFloat(), d.right.toFloat(), d.bottom.toFloat()), filter)
        }
        canvas.restore()
    }

    private fun source(ref: PageRef, w: Double, h: Double): Bitmap {
        val scale = min(1.0, maxSourcePx / max(w, h))
        val bw = max(1, (w * scale).roundToInt()); val bh = max(1, (h * scale).roundToInt())
        val key = "${ref.file}:${ref.page}:$bw:$bh"
        sources[key]?.let { return it }
        return try {
            docFor(ref.file).render(ref.page, bw, bh).also { sources[key] = it }
        } catch (e: OutOfMemoryError) {
            // Try once more at half size. If that fails too the job stops with a message: a page must never print blank.
            sources.values.forEach { it.recycle() }; sources.clear()
            docFor(ref.file).render(ref.page, max(1, bw / 2), max(1, bh / 2)).also { sources[key] = it }
        }
    }

    private fun drawDecorations(canvas: Canvas) {
        val pxPerMm = fmt.dpi / 25.4f
        if (spec.cutGuides.isNotEmpty()) {
            val guide = Paint().apply { color = Color.rgb(180, 180, 180); style = Paint.Style.STROKE; strokeWidth = max(1f, pxPerMm * 0.1f) }
            for (g in spec.cutGuides) {
                val l = g.left.toFloat(); val t = g.top.toFloat(); val r = g.right.toFloat(); val b = g.bottom.toFloat()
                val len = 3 * pxPerMm
                // Short corner ticks outside each photo: easy to cut, invisible on the photo.
                for ((x, y, dx, dy) in listOf(
                    listOf(l, t, -1f, -1f), listOf(r, t, 1f, -1f), listOf(l, b, -1f, 1f), listOf(r, b, 1f, 1f))) {
                    canvas.drawLine(x, y + dy * pxPerMm, x, y + dy * (pxPerMm + len), guide)
                    canvas.drawLine(x + dx * pxPerMm, y, x + dx * (pxPerMm + len), y, guide)
                }
            }
        }
        if (spec.frames.isNotEmpty()) {
            val frame = Paint().apply { color = Color.GRAY; style = Paint.Style.STROKE; strokeWidth = max(1f, pxPerMm * 0.2f) }
            spec.frames.forEach { canvas.drawRect(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat(), frame) }
        }
        spec.pageNumber?.let { n ->
            val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.DKGRAY; textSize = 3.5f * pxPerMm; textAlign = Paint.Align.CENTER }
            val y = fmt.printable.bottom.toFloat() - 1.5f * pxPerMm
            canvas.drawText(n.toString(), widthPx / 2f, y, t)
        }
        spec.label?.let { l ->
            val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.GRAY; textSize = 3f * pxPerMm }
            canvas.drawText(l, fmt.printable.left.toFloat() + pxPerMm, fmt.printable.bottom.toFloat() - pxPerMm, t)
        }
        watermark?.takeIf { it.isNotBlank() }?.let { text ->
            val t = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(48, 120, 120, 120); textSize = min(widthPx, heightPx) / 8f; textAlign = Paint.Align.CENTER; isFakeBoldText = true
            }
            canvas.save()
            canvas.rotate(-35f, widthPx / 2f, heightPx / 2f)
            canvas.drawText(text, widthPx / 2f, heightPx / 2f, t)
            canvas.restore()
        }
    }

    /** Whole side as one bitmap (used for JPEG/PDF output and previews), drawn directly at [scale]. */
    fun toBitmap(scale: Float = 1f): Bitmap {
        val w = max(1, (widthPx * scale).roundToInt()); val h = max(1, (heightPx * scale).roundToInt())
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        c.scale(w / widthPx.toFloat(), h / heightPx.toFloat())
        drawSide(c, scale.toDouble().coerceAtMost(1.0), whole = true)
        lut?.let { table ->
            val row = IntArray(w); val rgb = ByteArray(w * 3)
            for (y in 0 until h) {
                out.getPixels(row, 0, w, 0, y, w, 1)
                for (x in 0 until w) { val p = row[x]; rgb[x * 3] = (p shr 16).toByte(); rgb[x * 3 + 1] = (p shr 8).toByte(); rgb[x * 3 + 2] = p.toByte() }
                table.applyRgb(rgb, 0, w)
                for (x in 0 until w) row[x] = Color.rgb(rgb[x * 3].toInt() and 0xFF, rgb[x * 3 + 1].toInt() and 0xFF, rgb[x * 3 + 2].toInt() and 0xFF)
                out.setPixels(row, 0, w, 0, y, w, 1)
            }
        }
        return out
    }

    override fun close() {
        sources.values.forEach { it.recycle() }
        sources.clear()
        band.recycle()
    }
}
