package com.printrev.app.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.text.Html
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextDirectionHeuristics
import androidx.exifinterface.media.ExifInterface
import com.printrev.core.model.SourceKind
import java.io.Closeable
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Thrown when a document can't be opened; [key] picks the Arabic/English message. */
class DocumentException(val key: String, cause: Throwable? = null) : Exception(key, cause)

/** Anything that can be printed: a page count, physical page sizes, and page rendering. */
interface PrintableDocument : Closeable {
    val pageCount: Int
    /** Physical size of page [i] in millimetres (width, height). */
    fun pageSizeMm(i: Int): Pair<Double, Double>
    /** Renders page [i] to a white-backed bitmap of exactly [w] x [h] pixels. */
    fun render(i: Int, w: Int, h: Int): Bitmap
}

object Documents {
    fun kindFor(mime: String?, name: String): SourceKind {
        val m = mime ?: ""
        val n = name.lowercase()
        return when {
            m == "application/pdf" || n.endsWith(".pdf") -> SourceKind.PDF
            m.startsWith("image/") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp") ||
                n.endsWith(".heic") || n.endsWith(".heif") || n.endsWith(".gif") || n.endsWith(".bmp") -> SourceKind.IMAGE
            else -> SourceKind.TEXT
        }
    }

    fun open(context: Context, uri: Uri, kind: SourceKind, mime: String?, password: String? = null): PrintableDocument = when (kind) {
        SourceKind.PDF -> PdfDoc(context, uri, password)
        SourceKind.IMAGE -> ImageDoc(context, uri)
        SourceKind.TEXT -> TextDoc.from(context, uri, mime)
        SourceKind.TEST_PAGE -> TestPages.open(context, uri)
    }
}

/** PDF through the platform PdfRenderer. Password-protected PDFs need Android 15 (API 35). */
class PdfDoc(context: Context, uri: Uri, password: String?) : PrintableDocument {
    private val pfd: ParcelFileDescriptor
    private val renderer: PdfRenderer
    /** Page sizes, read when first asked for: opening every page of a long book up front takes seconds. */
    private val sizes: Array<Pair<Double, Double>?>

    init {
        pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: throw DocumentException("cannot_open")
        renderer = try {
            if (password != null && Build.VERSION.SDK_INT >= 35) {
                PdfRenderer(pfd, android.graphics.pdf.LoadParams.Builder().setPassword(password).build())
            } else PdfRenderer(pfd)
        } catch (e: SecurityException) {
            pfd.close()
            throw DocumentException(if (Build.VERSION.SDK_INT >= 35) "pdf_password" else "pdf_password_old_android", e)
        } catch (e: Exception) {
            pfd.close(); throw DocumentException("pdf_broken", e)
        }
        sizes = arrayOfNulls(renderer.pageCount)
    }

    override val pageCount: Int get() = sizes.size

    @Synchronized
    override fun pageSizeMm(i: Int): Pair<Double, Double> = sizes[i]
        ?: renderer.openPage(i).use { p -> p.width * 25.4 / 72.0 to p.height * 25.4 / 72.0 }.also { sizes[i] = it }

    @Synchronized
    override fun render(i: Int, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(max(1, w), max(1, h), Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        renderer.openPage(i).use { page ->
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
        }
        return bmp
    }

    override fun close() { renderer.close(); pfd.close() }
}

/**
 * A photo or picture. HEIC/HEIF and animated GIF/WebP (first frame) decode through ImageDecoder on
 * Android 9+; older versions use BitmapFactory and read the EXIF rotation themselves.
 * Physical size: pictures carry no reliable print size, so a large photo is treated as a 10x15 cm print
 * (its long side = 152.4 mm) and small graphics as 300 dpi. FIT/FILL only use the aspect ratio anyway.
 */
class ImageDoc(private val context: Context, private val uri: Uri) : PrintableDocument {
    private val widthPx: Int
    private val heightPx: Int
    private val exifRotation: Int

    init {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        exifRotation = if (Build.VERSION.SDK_INT >= 28) 0 else readExifRotation()
        var w = o.outWidth; var h = o.outHeight
        if ((w <= 0 || h <= 0) && Build.VERSION.SDK_INT >= 28) {
            // HEIC on some devices: BitmapFactory can't read bounds, ImageDecoder can.
            val src = ImageDecoder.createSource(context.contentResolver, uri)
            var ww = 0; var hh = 0
            ImageDecoder.decodeBitmap(src) { d, info, _ -> ww = info.size.width; hh = info.size.height; d.setTargetSize(1, 1) }
            w = ww; h = hh
        }
        if (w <= 0 || h <= 0) throw DocumentException("image_broken")
        if (Build.VERSION.SDK_INT >= 28) {
            // ImageDecoder applies EXIF rotation, so report the rotated size.
            val rot = readExifRotation()
            if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
        } else if (exifRotation == 90 || exifRotation == 270) { val t = w; w = h; h = t }
        widthPx = w; heightPx = h
    }

    private fun readExifRotation(): Int = try {
        context.contentResolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
    } catch (_: Exception) { 0 }

    override val pageCount: Int get() = 1

    override fun pageSizeMm(i: Int): Pair<Double, Double> {
        val long = max(widthPx, heightPx)
        val mmPerPx = if (long >= 1800) 152.4 / long else 25.4 / 300.0
        return widthPx * mmPerPx to heightPx * mmPerPx
    }

    override fun render(i: Int, w: Int, h: Int): Bitmap {
        val decoded = decode(max(w, h))
        val out = Bitmap.createBitmap(max(1, w), max(1, h), Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        c.drawBitmap(decoded, null, android.graphics.Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        decoded.recycle()
        return out
    }

    private fun decode(targetLong: Int): Bitmap {
        val scale = min(1.0, targetLong.toDouble() / max(widthPx, heightPx))
        if (Build.VERSION.SDK_INT >= 28) {
            val src = ImageDecoder.createSource(context.contentResolver, uri)
            return ImageDecoder.decodeBitmap(src) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                d.isMutableRequired = false
                if (scale < 1.0) d.setTargetSize(max(1, (info.size.width * scale).roundToInt()), max(1, (info.size.height * scale).roundToInt()))
            }
        }
        var sample = 1
        while (max(widthPx, heightPx) / (sample * 2) >= targetLong) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: throw DocumentException("image_broken")
        if (exifRotation == 0) return raw
        val m = Matrix().apply { postRotate(exifRotation.toFloat()) }
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).also { if (it != raw) raw.recycle() }
    }

    override fun close() {}
}

/**
 * Plain text or simple HTML laid out on A4 pages (15 mm margins, 11 pt). Arabic text is laid out
 * right-to-left automatically by the first strong character.
 */
class TextDoc private constructor(private val text: CharSequence) : PrintableDocument {
    private val pageWmm = 210.0
    private val pageHmm = 297.0
    private val marginMm = 15.0
    private val layoutDpi = 150
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 11f / 72f * layoutDpi }
    private val layout: StaticLayout
    private val pageStarts: List<Int>

    init {
        val widthPx = ((pageWmm - 2 * marginMm) / 25.4 * layoutDpi).roundToInt()
        layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, widthPx)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setLineSpacing(0f, 1.15f)
            .build()
        val pageH = ((pageHmm - 2 * marginMm) / 25.4 * layoutDpi).roundToInt()
        val starts = mutableListOf(0)
        var top = 0
        for (line in 0 until layout.lineCount) {
            if (layout.getLineBottom(line) - top > pageH) { starts += line; top = layout.getLineTop(line) }
        }
        pageStarts = starts
    }

    override val pageCount: Int get() = pageStarts.size
    override fun pageSizeMm(i: Int) = pageWmm to pageHmm

    override fun render(i: Int, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(max(1, w), max(1, h), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        val scale = w / (pageWmm / 25.4 * layoutDpi).toFloat()
        c.scale(scale, scale)
        val margin = (marginMm / 25.4 * layoutDpi).toFloat()
        val firstLine = pageStarts[i]
        val lastLine = if (i + 1 < pageStarts.size) pageStarts[i + 1] - 1 else layout.lineCount - 1
        val top = layout.getLineTop(firstLine).toFloat()
        val bottom = layout.getLineBottom(lastLine).toFloat()
        c.translate(margin, margin - top)
        c.clipRect(0f, top, layout.width.toFloat(), bottom)
        layout.draw(c)
        return bmp
    }

    override fun close() {}

    companion object {
        fun from(context: Context, uri: Uri, mime: String?): TextDoc {
            val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw DocumentException("cannot_open")
            if (raw.size > 5_000_000) throw DocumentException("text_too_big")
            val s = String(raw, Charsets.UTF_8)
            val isHtml = mime == "text/html" || s.trimStart().startsWith("<")
            val text: CharSequence = if (isHtml) Html.fromHtml(s, Html.FROM_HTML_MODE_COMPACT) else s
            return TextDoc(text.ifEmpty { " " })
        }
        fun ofText(s: String) = TextDoc(s.ifEmpty { " " })
    }
}

/** Copies a shared file into app storage so the queue can reopen it after the sharing app's permission ends. */
object LocalCopies {
    fun copy(context: Context, uri: Uri, name: String): Uri {
        val dir = File(context.filesDir, "queue_files").apply { mkdirs() }
        val safe = name.replace(Regex("[^\\p{L}\\p{N}._-]"), "_").take(80)
        val f = File(dir, System.currentTimeMillis().toString() + "_" + safe)
        context.contentResolver.openInputStream(uri)?.use { input -> f.outputStream().use { input.copyTo(it) } }
            ?: throw DocumentException("cannot_open")
        return Uri.fromFile(f)
    }

    fun delete(uri: String) {
        val u = Uri.parse(uri)
        if (u.scheme == "file") u.path?.let { File(it).delete() }
    }
}
