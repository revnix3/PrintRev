package com.printrev.app.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import com.printrev.core.model.ScanPage
import com.printrev.core.scan.DocFilter
import com.printrev.core.scan.DocumentDetector
import com.printrev.core.scan.DocumentFilter
import com.printrev.core.scan.Quad
import kotlinx.serialization.Serializable
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/** A camera photo waiting for the user to check its corners and pick a look. Kept on disk so it survives rotation. */
@Serializable
data class DocCapture(
    /** Upright JPEG of the photo in the app's cache. */
    val path: String,
    val width: Int,
    val height: Int,
    /** Corners of the page, normalised 0..1. */
    val quad: Quad,
    /** True when the corners were found by the detector (false: whole photo offered). */
    val detected: Boolean,
    val filter: DocFilter = DocFilter.DOCUMENT,
)

/**
 * Document scanning with the phone camera, without closed libraries: find the page
 * ([DocumentDetector]), straighten it with a perspective warp (Android's own Matrix.setPolyToPoly),
 * then even out the light and clean the paper ([DocumentFilter]) so it prints white, not grey.
 */
object DocScan {
    private const val DETECT_SIDE = 400

    /** Saves the photo upright and looks for the page. */
    fun capture(context: Context, uri: Uri): DocCapture {
        val bmp = ScanImages.downscale(ScanImages.decodeUpright(context, uri), ScanImages.MAX_IMPORT_SIDE)
        val dir = File(context.cacheDir, "doc_capture").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val f = File(dir, "capture_${System.currentTimeMillis()}.jpg")
        f.writeBytes(ScanImages.encode(bmp, 92))
        val quad = detect(bmp)
        val c = DocCapture(f.absolutePath, bmp.width, bmp.height, quad ?: Quad.full(0.04), quad != null)
        bmp.recycle()
        return c
    }

    fun detect(bmp: Bitmap): Quad? {
        val s = DETECT_SIDE.toFloat() / max(bmp.width, bmp.height)
        val small = if (s < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * s).roundToInt().coerceAtLeast(16), (bmp.height * s).roundToInt().coerceAtLeast(16), true) else bmp
        val px = IntArray(small.width * small.height)
        small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)
        val q = runCatching { DocumentDetector.detect(DocumentDetector.luminance(px), small.width, small.height) }.getOrNull()
        if (small !== bmp) small.recycle()
        return q
    }

    /** A copy of the photo for the corner editor, long side at most [maxSide]. */
    fun preview(c: DocCapture, maxSide: Int): Bitmap? {
        var sample = 1
        while (max(c.width, c.height) / (sample * 2) >= maxSide) sample *= 2
        return BitmapFactory.decodeFile(c.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    /** The straightened, cleaned page at [maxSide] (small for the live preview, full for the stack). */
    fun render(c: DocCapture, quad: Quad, filter: DocFilter, maxSide: Int = ScanImages.MAX_IMPORT_SIDE): Bitmap {
        val src = if (maxSide >= max(c.width, c.height)) BitmapFactory.decodeFile(c.path) else preview(c, maxSide)
        src ?: throw IllegalStateException("capture missing")
        val q = quad.ordered()
        val (ow0, oh0) = q.outputSize(src.width, src.height)
        val k = minOf(1.0, maxSide.toDouble() / max(ow0, oh0))
        val ow = (ow0 * k).roundToInt().coerceAtLeast(1)
        val oh = (oh0 * k).roundToInt().coerceAtLeast(1)
        val p = q.scaled(src.width.toDouble(), src.height.toDouble())
        val from = floatArrayOf(p.tl.x.toFloat(), p.tl.y.toFloat(), p.tr.x.toFloat(), p.tr.y.toFloat(), p.br.x.toFloat(), p.br.y.toFloat(), p.bl.x.toFloat(), p.bl.y.toFloat())
        val to = floatArrayOf(0f, 0f, ow.toFloat(), 0f, ow.toFloat(), oh.toFloat(), 0f, oh.toFloat())
        val m = Matrix()
        if (!m.setPolyToPoly(from, 0, to, 0, 4)) throw IllegalStateException("corners do not make a page")
        val out = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888)
        Canvas(out).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)) }
        src.recycle()
        applyFilter(out, filter)
        return out
    }

    /** Runs [filter] over [bmp] in place, in strips, with the paper light estimated from a small copy. */
    fun applyFilter(bmp: Bitmap, filter: DocFilter) {
        if (filter == DocFilter.ORIGINAL) return
        val sw = 200.coerceAtMost(bmp.width)
        val sh = (bmp.height.toLong() * sw / bmp.width).toInt().coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(bmp, sw, sh, true)
        val px = IntArray(sw * sh).also { small.getPixels(it, 0, sw, 0, 0, sw, sh) }
        if (small !== bmp) small.recycle()
        val light = DocumentFilter.estimateLight(px, sw, sh)
        val w = bmp.width
        val strip = 64
        val row = IntArray(w * strip)
        var y = 0
        while (y < bmp.height) {
            val h = minOf(strip, bmp.height - y)
            bmp.getPixels(row, 0, w, 0, y, w, h)
            DocumentFilter.apply(filter, row, w, bmp.height, y, h, light)
            bmp.setPixels(row, 0, w, 0, y, w, h)
            y += h
        }
    }

    /** Straightens and cleans the photo at full size and stores it as a page of the stack. */
    fun finish(context: Context, c: DocCapture, quad: Quad, filter: DocFilter): ScanPage {
        val bmp = render(c, quad, filter)
        // Photos have no real resolution: size the page so it comes out A4 wide (or A4 long when landscape).
        val dpi = if (bmp.width <= bmp.height) (bmp.width / 8.27).roundToInt() else (bmp.width / 11.69).roundToInt()
        val jpeg = ScanImages.encode(bmp, if (filter == DocFilter.BW) 88 else 90)
        bmp.recycle()
        File(c.path).delete()
        return ScanImages.writePage(context, jpeg, dpi.coerceIn(72, 600), "camera")
    }

    fun discard(c: DocCapture) { File(c.path).delete() }
}
