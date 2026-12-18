package com.printpro.app.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.printpro.core.color.ByteLut
import com.printpro.core.duplex.PageRef
import com.printpro.core.layout.PlacedPage
import com.printpro.core.layout.SheetFormat
import com.printpro.core.layout.SideSpec
import com.printpro.core.raster.PageRaster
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
    private val canvas = Canvas(band)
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
        canvas.save()
        canvas.drawColor(Color.WHITE)
        canvas.translate(0f, -top.toFloat())
        if (rotate180) canvas.rotate(180f, widthPx / 2f, heightPx / 2f)
        if (mirror) canvas.scale(-1f, 1f, widthPx / 2f, 0f)
        for (p in spec.pages) drawPlaced(p)
        drawDecorations()
        canvas.restore()
    }

    private fun drawPlaced(p: PlacedPage) {
        val d = p.placement.dest
        val clip = p.placement.clip
        // Skip pages that don't touch this band (cheap test in sheet coordinates; skipped when rotated180).
        if (!rotate180 && (clip.bottom < bandTop || clip.top > bandTop + bandHeight)) return
        val contentW = if (p.placement.rotate90) d.height else d.width
        val contentH = if (p.placement.rotate90) d.width else d.height
        val bmp = source(p.ref, contentW, contentH, p) ?: return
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

    private fun source(ref: PageRef, w: Double, h: Double, p: PlacedPage): Bitmap? {
        val scale = min(1.0, maxSourcePx / max(w, h))
        val bw = max(1, (w * scale).roundToInt()); val bh = max(1, (h * scale).roundToInt())
        val key = "${ref.file}:${ref.page}:$bw:$bh"
        sources[key]?.let { return it }
        return try {
            docFor(ref.file).render(ref.page, bw, bh).also { sources[key] = it }
        } catch (e: OutOfMemoryError) {
            // Try once more at half size before giving up on the page.
            sources.values.forEach { it.recycle() }; sources.clear()
            try { docFor(ref.file).render(ref.page, bw / 2, bh / 2).also { sources[key] = it } } catch (_: Throwable) { null }
        }
    }

    private fun drawDecorations() {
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

    /** Whole side as one bitmap (used for JPEG/PDF output and previews). Only call for small sides. */
    fun toBitmap(scale: Float = 1f): Bitmap {
        val w = max(1, (widthPx * scale).roundToInt()); val h = max(1, (heightPx * scale).roundToInt())
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val rgb = ByteArray(widthPx * 3)
        val row = IntArray(widthPx)
        val full = if (abs(scale - 1f) < 1e-3) out else Bitmap.createBitmap(widthPx, 1, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        for (y in 0 until heightPx) {
            readRgb(y, 1, rgb)
            for (x in 0 until widthPx) row[x] = Color.rgb(rgb[x * 3].toInt() and 0xFF, rgb[x * 3 + 1].toInt() and 0xFF, rgb[x * 3 + 2].toInt() and 0xFF)
            if (full === out) out.setPixels(row, 0, widthPx, 0, y, widthPx, 1)
            else {
                full.setPixels(row, 0, widthPx, 0, 0, widthPx, 1)
                val ty = y * scale
                c.drawBitmap(full, null, RectF(0f, ty, w.toFloat(), ty + max(1f, scale)), p)
            }
        }
        if (full !== out) full.recycle()
        return out
    }

    override fun close() {
        sources.values.forEach { it.recycle() }
        sources.clear()
        band.recycle()
    }
}
