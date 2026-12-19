package com.printrev.app.files

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import java.io.File
import java.io.OutputStream
import kotlin.math.min

/** One page of a file being organized: where it came from and how far it is turned. */
data class PageOp(val index: Int, val rotation: Int = 0)

class PdfToolException(val key: String, val name: String = "") : Exception(key)

/**
 * Merge, split and reorder files without printing them to pictures: PDF pages are copied as they are,
 * so text stays sharp and selectable. Photos become one page each, sized to fit A4.
 */
object PdfTools {
    @Volatile private var ready = false

    private fun init(context: Context) {
        if (!ready) synchronized(this) { if (!ready) { PDFBoxResourceLoader.init(context.applicationContext); ready = true } }
    }

    fun displayName(context: Context, uri: Uri): String =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"

    fun isPdf(context: Context, uri: Uri): Boolean {
        val mime = context.contentResolver.getType(uri)
        return mime == "application/pdf" || displayName(context, uri).endsWith(".pdf", ignoreCase = true)
    }

    private fun load(context: Context, uri: Uri): PDDocument {
        init(context)
        val name = displayName(context, uri)
        val input = context.contentResolver.openInputStream(uri) ?: throw PdfToolException("pdf_cannot_open", name)
        return try {
            input.use { PDDocument.load(it) }.also { if (it.isEncrypted) { it.close(); throw PdfToolException("pdf_locked", name) } }
        } catch (e: PdfToolException) { throw e } catch (e: Exception) { throw PdfToolException("pdf_cannot_open", name) }
    }

    fun pageCount(context: Context, uri: Uri): Int =
        context.contentResolver.openFileDescriptor(uri, "r")?.use { fd -> PdfRenderer(fd).use { it.pageCount } } ?: 0

    /** A small picture of page [index] for the organizer, [width] pixels wide. */
    fun thumbnail(context: Context, uri: Uri, index: Int, width: Int): Bitmap? = try {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
            PdfRenderer(fd).use { r ->
                r.openPage(index).use { p ->
                    val h = (width.toFloat() * p.height / p.width).toInt().coerceAtLeast(1)
                    Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888).also { b ->
                        b.eraseColor(android.graphics.Color.WHITE)
                        p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            }
        }
    } catch (_: Exception) { null }

    /** Joins [sources] (PDFs and pictures, in this order) into one PDF written to [out]. */
    fun merge(context: Context, sources: List<Uri>, out: OutputStream) {
        init(context)
        PDDocument().use { target ->
            val opened = mutableListOf<PDDocument>()
            try {
                for (u in sources) {
                    if (isPdf(context, u)) {
                        val src = load(context, u).also { opened += it }
                        for (page in src.pages) target.importPage(page)
                    } else addPicturePage(context, target, u)
                }
                target.save(out)
            } finally { opened.forEach { runCatching { it.close() } } }
        }
    }

    private fun addPicturePage(context: Context, doc: PDDocument, uri: Uri) {
        val name = displayName(context, uri)
        val bmp = decodeUpright(context, uri, 2400) ?: throw PdfToolException("pdf_cannot_open", name)
        val landscape = bmp.width > bmp.height
        val box = if (landscape) PDRectangle(PDRectangle.A4.height, PDRectangle.A4.width) else PDRectangle.A4
        val page = PDPage(box)
        doc.addPage(page)
        val img = JPEGFactory.createFromImage(doc, bmp, 0.9f)
        val margin = 18f
        val k = min((box.width - 2 * margin) / bmp.width, (box.height - 2 * margin) / bmp.height)
        val w = bmp.width * k; val h = bmp.height * k
        PDPageContentStream(doc, page).use { it.drawImage(img, (box.width - w) / 2, (box.height - h) / 2, w, h) }
        bmp.recycle()
    }

    private fun decodeUpright(context: Context, uri: Uri, maxSide: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        if (opts.outWidth <= 0) return null
        var sample = 1
        while (maxOf(opts.outWidth, opts.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val raw = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
        val angle = try {
            context.contentResolver.openInputStream(uri)?.use {
                when (androidx.exifinterface.media.ExifInterface(it).getAttributeInt(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION, 1)) {
                    6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f
                }
            } ?: 0f
        } catch (_: Exception) { 0f }
        if (angle == 0f) return raw
        val m = android.graphics.Matrix().apply { postRotate(angle) }
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).also { if (it !== raw) raw.recycle() }
    }

    /** Writes a new PDF with the pages of [source] in the order, and turned as, [ops] say. */
    fun organize(context: Context, source: Uri, ops: List<PageOp>, out: OutputStream) {
        load(context, source).use { src ->
            PDDocument().use { target ->
                for (op in ops) {
                    val p = target.importPage(src.getPage(op.index))
                    p.rotation = ((src.getPage(op.index).rotation + op.rotation) % 360 + 360) % 360
                }
                target.save(out)
            }
        }
    }

    /**
     * Splits [source] into one PDF per range (0-based, inclusive) and stores them in the folder [tree]
     * picked by the user. Returns how many files were written.
     */
    fun split(context: Context, source: Uri, ranges: List<IntRange>, tree: Uri): Int {
        val base = displayName(context, source).substringBeforeLast('.')
        val dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        var written = 0
        load(context, source).use { src ->
            ranges.forEachIndexed { n, r ->
                PDDocument().use { part ->
                    for (i in r) if (i in 0 until src.numberOfPages) part.importPage(src.getPage(i))
                    if (part.numberOfPages == 0) return@use
                    val label = if (r.first == r.last) "p${r.first + 1}" else "p${r.first + 1}-${r.last + 1}"
                    val file = DocumentsContract.createDocument(context.contentResolver, dir, "application/pdf", "$base $label")
                        ?: throw PdfToolException("pdf_cannot_save")
                    context.contentResolver.openOutputStream(file)?.use { part.save(it) } ?: throw PdfToolException("pdf_cannot_save")
                    written++
                }
            }
        }
        return written
    }

    /** Saves a copy in the app's queue folder, so the result can be printed straight away. */
    fun keepCopy(context: Context, name: String, write: (OutputStream) -> Unit): Uri {
        val dir = File(context.filesDir, "queue_files").apply { mkdirs() }
        val f = File(dir, "${System.currentTimeMillis()}_${name.replace(Regex("[^\\p{L}\\p{N}._ -]"), "_")}")
        f.outputStream().use(write)
        return Uri.fromFile(f)
    }
}

/**
 * Reads page ranges typed by a person, 1-based: "1-3, 5, 8-". An open end runs to the last page.
 * Returns 0-based ranges, or null if something cannot be read.
 */
fun parseRanges(text: String, pageCount: Int): List<IntRange>? {
    val out = mutableListOf<IntRange>()
    val latin = text.map { c -> if (c in '٠'..'٩') '0' + (c - '٠') else if (c in '۰'..'۹') '0' + (c - '۰') else c }.joinToString("")
    for (raw in latin.replace('،', ',').split(',').map { it.trim() }.filter { it.isNotEmpty() }) {
        val parts = raw.split('-').map { it.trim() }
        val a = parts[0].toIntOrNull() ?: return null
        val b = when {
            parts.size == 1 -> a
            parts[1].isEmpty() -> pageCount
            else -> parts[1].toIntOrNull() ?: return null
        }
        if (a < 1 || b < a || a > pageCount) return null
        out += (a - 1)..(minOf(b, pageCount) - 1)
    }
    return out.takeIf { it.isNotEmpty() }
}
