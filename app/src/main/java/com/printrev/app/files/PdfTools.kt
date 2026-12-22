package com.printrev.app.files

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.printrev.app.render.StampPainter
import com.printrev.core.model.Stamp
import com.printrev.core.model.StampSpot
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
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

    /** Writes a copy of [source] (a PDF or a picture) with the watermark [s] on its pages. */
    fun stamp(context: Context, source: Uri, s: Stamp, out: OutputStream) {
        val art = StampPainter.art(s) ?: throw PdfToolException("stamp_empty")
        val doc = if (isPdf(context, source)) load(context, source) else { init(context); PDDocument().also { addPicturePage(context, it, source) } }
        doc.use {
            val wanted = if (s.pages.isBlank()) null else (parseRanges(s.pages, doc.numberOfPages) ?: throw PdfToolException("stamp_pages")).flatten().toSet()
            // One picture shared by every page keeps the file small.
            val img = LosslessFactory.createFromImage(doc, art)
            val see = PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = s.opacity.coerceIn(0f, 1f); alphaSourceFlag = false }
            val mm = 72.0 / 25.4
            doc.pages.forEachIndexed { i, page ->
                if (wanted != null && i !in wanted) return@forEachIndexed
                val box = page.cropBox
                val turn = ((page.rotation % 360) + 360) % 360
                val side = turn == 90 || turn == 270
                val pw = (if (side) box.height else box.width).toDouble(); val ph = (if (side) box.width else box.height).toDouble()
                val sw = pw * s.size; val sh = sw * art.height / art.width
                val mode = if (s.behind) PDPageContentStream.AppendMode.PREPEND else PDPageContentStream.AppendMode.APPEND
                PDPageContentStream(doc, page, mode, true, true).use { c ->
                    c.setGraphicsStateParameters(see)
                    for ((xMm, yMm) in s.places(pw / mm, ph / mm, art.height.toDouble() / art.width)) {
                        // From the page as it is seen (origin top left) to the page as it is stored.
                        val u = xMm * mm; val v = ph - yMm * mm
                        val (x, y) = when (turn) { 90 -> box.width - v to u; 180 -> box.width - u to box.height - v; 270 -> v to box.height - u; else -> u to v }
                        val m = Matrix.getTranslateInstance((box.lowerLeftX + x).toFloat(), (box.lowerLeftY + y).toFloat())
                        m.rotate(Math.toRadians((s.angle + turn).toDouble()))
                        m.translate((-sw / 2).toFloat(), (-sh / 2).toFloat())
                        m.scale(sw.toFloat(), sh.toFloat())
                        c.drawImage(img, m)
                    }
                }
            }
            doc.save(out)
        }
    }

    /** Size of a PDF page in mm as it is seen, or null for a file that is not a PDF. */
    fun pageSizeMm(context: Context, uri: Uri, index: Int): Pair<Float, Float>? = try {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
            PdfRenderer(fd).use { r -> r.openPage(index).use { it.width * 25.4f / 72 to it.height * 25.4f / 72 } }
        }
    } catch (_: Exception) { null }

    /** A picture as [addPicturePage] will lay it on its page, [width] pixels wide, for previews. */
    fun pictureOnPage(context: Context, uri: Uri, width: Int): Bitmap? = try {
        decodeUpright(context, uri, width)?.let { b ->
            val flat = b.width > b.height
            val w = width; val h = if (flat) (w * 210 / 297) else (w * 297 / 210)
            val m = 18f / (if (flat) PDRectangle.A4.height else PDRectangle.A4.width) * w
            val k = min((w - 2 * m) / b.width, (h - 2 * m) / b.height)
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { out ->
                out.eraseColor(android.graphics.Color.WHITE)
                val dw = b.width * k; val dh = b.height * k
                android.graphics.Canvas(out).drawBitmap(b, null, android.graphics.RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                b.recycle()
            }
        }
    } catch (_: Exception) { null }

    /** Writes page numbers from [start] on; [total] adds "of how many", [skipFirst] leaves a cover without one. */
    fun number(context: Context, source: Uri, spot: StampSpot, start: Int, total: Boolean, skipFirst: Boolean, out: OutputStream) {
        load(context, source).use { doc ->
            val last = start + doc.numberOfPages - 1 - (if (skipFirst) 1 else 0)
            doc.pages.forEachIndexed { i, page ->
                if (skipFirst && i == 0) return@forEachIndexed
                val n = start + i - (if (skipFirst) 1 else 0)
                val text = if (total) "$n / $last" else "$n"
                val font = PDType1Font.HELVETICA; val pt = 10f
                val tw = font.getStringWidth(text) / 1000 * pt
                val box = page.cropBox
                val turn = ((page.rotation % 360) + 360) % 360
                val side = turn == 90 || turn == 270
                val pw = if (side) box.height else box.width; val ph = if (side) box.width else box.height
                val u = when (spot.h) { -1 -> 34f; 1 -> pw - 34f - tw; else -> (pw - tw) / 2 }
                val v = if (spot.v < 0) ph - 28f else 22f
                val (x, y) = when (turn) { 90 -> box.width - v to u; 180 -> box.width - u to box.height - v; 270 -> v to box.height - u; else -> u to v }
                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { c ->
                    c.beginText(); c.setFont(font, pt); c.setNonStrokingColor(60, 60, 60)
                    c.setTextMatrix(Matrix.getRotateInstance(Math.toRadians(turn.toDouble()), box.lowerLeftX + x, box.lowerLeftY + y))
                    c.showText(text); c.endText()
                }
            }
            doc.save(out)
        }
    }

    /**
     * Makes a PDF smaller by storing its pictures at most [maxSide] pixels long, as JPEG. Words and line drawings
     * are not touched. A picture that would not get smaller, or that has see-through parts, stays as it is.
     */
    fun shrink(context: Context, source: Uri, maxSide: Int, quality: Float, grey: Boolean, out: OutputStream) {
        load(context, source).use { doc ->
            val done = HashMap<Any, PDImageXObject?>()
            fun walk(res: PDResources?, depth: Int) {
                res ?: return
                for (name in res.xObjectNames.toList()) {
                    val x = runCatching { res.getXObject(name) }.getOrNull() ?: continue
                    if (x is PDFormXObject) { if (depth < 4) walk(x.resources, depth + 1); continue }
                    if (x !is PDImageXObject || x.isStencil || x.cosObject.containsKey(COSName.SMASK) || x.cosObject.containsKey(COSName.MASK)) continue
                    val smaller = done.getOrPut(x.cosObject) { smaller(doc, x, maxSide, quality, grey) }
                    if (smaller != null) res.put(name, smaller)
                }
            }
            for (page in doc.pages) walk(page.resources, 0)
            doc.save(out)
        }
    }

    private fun smaller(doc: PDDocument, x: PDImageXObject, maxSide: Int, quality: Float, grey: Boolean): PDImageXObject? {
        val long = maxOf(x.width, x.height)
        // Tiny pictures and one-bit scans (fax pages) are already as small as they get.
        if (long < 200 || x.bitsPerComponent == 1) return null
        val src = x.image ?: return null
        val k = min(1f, maxSide.toFloat() / long)
        val w = (src.width * k).toInt().coerceAtLeast(1); val h = (src.height * k).toInt().coerceAtLeast(1)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        b.eraseColor(android.graphics.Color.WHITE)
        val p = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        if (grey) p.colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setSaturation(0f) })
        android.graphics.Canvas(b).drawBitmap(src, null, android.graphics.Rect(0, 0, w, h), p)
        src.recycle()
        val made = JPEGFactory.createFromImage(doc, b, quality)
        b.recycle()
        return made.takeIf { grey || it.cosObject.length < x.cosObject.length }
    }

    /** Saves [pages] of [source] as JPEG pictures at [dpi] in the folder [tree]. */
    fun toPictures(context: Context, source: Uri, pages: List<Int>, dpi: Int, tree: Uri) {
        val base = displayName(context, source).substringBeforeLast('.')
        val dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val fd = context.contentResolver.openFileDescriptor(source, "r") ?: throw PdfToolException("pdf_cannot_open")
        fd.use {
            PdfRenderer(fd).use { r ->
                for (i in pages) {
                    val b = r.openPage(i).use { p ->
                        val k = min(dpi / 72f, 5000f / maxOf(p.width, p.height))
                        Bitmap.createBitmap((p.width * k).toInt().coerceAtLeast(1), (p.height * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { b ->
                            b.eraseColor(android.graphics.Color.WHITE); p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                    val file = DocumentsContract.createDocument(context.contentResolver, dir, "image/jpeg", "$base p${i + 1}") ?: throw PdfToolException("pdf_cannot_save")
                    context.contentResolver.openOutputStream(file)?.use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) } ?: throw PdfToolException("pdf_cannot_save")
                    b.recycle()
                }
            }
        }
    }

    /** Writes a copy that asks for [password] before it opens (AES). */
    fun lock(context: Context, source: Uri, password: String, out: OutputStream) {
        load(context, source).use { doc ->
            doc.protect(StandardProtectionPolicy(password, password, AccessPermission()).apply { encryptionKeyLength = 128; isPreferAES = true })
            doc.save(out)
        }
    }

    /** Writes a copy without the password, for someone who knows it. */
    fun unlock(context: Context, source: Uri, password: String, out: OutputStream) {
        init(context)
        val doc = try {
            context.contentResolver.openInputStream(source)!!.use { PDDocument.load(it, password) }
        } catch (e: InvalidPasswordException) { throw PdfToolException("pdf_wrong_password") } catch (e: Exception) { throw PdfToolException("pdf_cannot_open") }
        doc.use { it.isAllSecurityToBeRemoved = true; it.save(out) }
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
