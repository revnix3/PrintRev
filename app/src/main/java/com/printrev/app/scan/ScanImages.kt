package com.printrev.app.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.printrev.core.model.ScanColor
import com.printrev.core.model.ScanPage
import com.printrev.core.pdf.Jpeg
import com.printrev.core.pdf.JpegPdfWriter
import com.printrev.core.pdf.PdfImagePage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/** Files and pixels of the scan stack: everything is kept as JPEG in the app's private storage. */
object ScanImages {
    internal const val MAX_IMPORT_SIDE = 3508 // A4 long side at 300 dpi

    fun dir(context: Context) = File(context.filesDir, "scans").apply { mkdirs() }

    /** Stores a page that came from the scanner, cleaning it to black and white when asked. */
    fun saveScanned(context: Context, bytes: ByteArray, dpi: Int, color: ScanColor): ScanPage {
        val isJpeg = Jpeg.info(bytes) != null
        val jpeg = when {
            color == ScanColor.BW -> encode(toBlackAndWhite(decodeMutable(bytes)), 90)
            !isJpeg -> encode(BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: throw IllegalStateException("bad image"), 92)
            else -> bytes
        }
        return writePage(context, jpeg, dpi, "scanner")
    }

    /** Imports a photo from the camera or the gallery, upright, at most A4 at 300 dpi. */
    fun importImage(context: Context, uri: Uri, source: String): ScanPage {
        val bmp = decodeUpright(context, uri)
        val scaled = downscale(bmp, MAX_IMPORT_SIDE)
        val jpeg = encode(scaled, 90)
        // A photo has no real resolution: size it so the page comes out A4 wide (or A4 long for landscape).
        val dpi = if (scaled.width <= scaled.height) (scaled.width / 8.27).roundToInt() else (scaled.width / 11.69).roundToInt()
        return writePage(context, jpeg, dpi.coerceIn(72, 600), source)
    }

    internal fun writePage(context: Context, jpeg: ByteArray, dpi: Int, source: String): ScanPage {
        val info = Jpeg.info(jpeg) ?: throw IllegalStateException("not a JPEG")
        val f = File(dir(context), UUID.randomUUID().toString() + ".jpg")
        f.writeBytes(jpeg)
        return ScanPage(UUID.randomUUID().toString(), f.absolutePath, info.width, info.height, dpi, source = source, addedAt = System.currentTimeMillis())
    }

    /** The page as JPEG bytes with its rotation applied (the original file is returned untouched when not rotated). */
    fun pageJpeg(page: ScanPage): ByteArray {
        val bytes = File(page.path).readBytes()
        val filtered = page.filter != com.printrev.core.scan.DocFilter.ORIGINAL
        if (page.rotation % 360 == 0 && !filtered) return bytes
        val bmp = if (filtered) runCatching { decodeMutable(bytes) }.getOrNull() ?: return bytes
            else BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return bytes
        if (filtered) DocScan.applyFilter(bmp, page.filter)
        return encode(if (page.rotation % 360 == 0) bmp else rotate(bmp, page.rotation), 92)
    }

    /** Writes the pages as one PDF, each page at its real paper size. */
    fun writePdf(pages: List<ScanPage>, out: OutputStream, title: String) {
        JpegPdfWriter.write(pages.map { PdfImagePage.atDpi(pageJpeg(it), it.dpi) }, out, title)
    }

    /** A small upright bitmap for the stack grid (long side at most [maxSide] pixels). */
    fun thumbnail(page: ScanPage, maxSide: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(page.path, opts)
        var sample = 1
        while (max(opts.outWidth, opts.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val bmp = BitmapFactory.decodeFile(page.path, BitmapFactory.Options().apply { inSampleSize = sample; inMutable = true }) ?: return null
        if (page.filter != com.printrev.core.scan.DocFilter.ORIGINAL) DocScan.applyFilter(bmp, page.filter)
        return if (page.rotation % 360 == 0) bmp else rotate(bmp, page.rotation)
    }

    fun delete(page: ScanPage) { File(page.path).delete() }

    // ------------------------------------------------------------------ pixels

    private fun decodeMutable(bytes: ByteArray): Bitmap =
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inMutable = true; inPreferredConfig = Bitmap.Config.ARGB_8888 })
            ?: throw IllegalStateException("bad image")

    /**
     * Clean black-and-white document: grey levels below 110 become black, above 190 white, with a short
     * smooth ramp between so letters keep soft edges. Done in strips to keep memory low on A4 at 600 dpi.
     */
    fun toBlackAndWhite(bmp: Bitmap): Bitmap {
        val w = bmp.width
        val strip = 64
        val row = IntArray(w * strip)
        var y = 0
        while (y < bmp.height) {
            val h = minOf(strip, bmp.height - y)
            bmp.getPixels(row, 0, w, 0, y, w, h)
            for (i in 0 until w * h) {
                val p = row[i]
                val lum = (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
                val v = when { lum <= 110 -> 0; lum >= 190 -> 255; else -> (lum - 110) * 255 / 80 }
                row[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            }
            bmp.setPixels(row, 0, w, 0, y, w, h)
            y += h
        }
        return bmp
    }

    private fun rotate(bmp: Bitmap, degrees: Int): Bitmap =
        Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)

    internal fun downscale(bmp: Bitmap, maxSide: Int): Bitmap {
        val long = max(bmp.width, bmp.height)
        if (long <= maxSide) return bmp
        val s = maxSide.toFloat() / long
        return Bitmap.createScaledBitmap(bmp, (bmp.width * s).roundToInt(), (bmp.height * s).roundToInt(), true)
    }

    internal fun encode(bmp: Bitmap, quality: Int): ByteArray =
        ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()

    /** Decodes with the photo's EXIF orientation applied (ImageDecoder does it itself on Android 9+). */
    internal fun decodeUpright(context: Context, uri: Uri): Bitmap {
        val cr = context.contentResolver
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(cr, uri)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val long = max(info.size.width, info.size.height)
                if (long > MAX_IMPORT_SIDE * 2) d.setTargetSampleSize(long / MAX_IMPORT_SIDE)
            }
        }
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        var sample = 1
        while (max(opts.outWidth, opts.outHeight) / (sample * 2) >= MAX_IMPORT_SIDE) sample *= 2
        val bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            ?: throw IllegalStateException("cannot open image")
        val orientation = cr.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
            ?: ExifInterface.ORIENTATION_NORMAL
        val deg = when (orientation) { ExifInterface.ORIENTATION_ROTATE_90 -> 90; ExifInterface.ORIENTATION_ROTATE_180 -> 180; ExifInterface.ORIENTATION_ROTATE_270 -> 270; else -> 0 }
        return if (deg == 0) bmp else rotate(bmp, deg)
    }
}
