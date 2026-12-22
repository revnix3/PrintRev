package com.printrev.app.translate

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import com.printrev.app.files.PdfTools
import com.printrev.translate.Catalog
import com.printrev.translate.Gray
import com.printrev.translate.LangDetect
import com.printrev.translate.LineFinder
import com.printrev.translate.LineReader
import com.printrev.translate.Lines
import com.printrev.translate.PdfWord
import com.printrev.translate.TextLine
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File

/**
 * The text detector: finds the lines of text in a PDF or a picture.
 *
 * A PDF that carries text gives its lines directly, with their places on the page. Pages that are only
 * a picture (scans, phone photos saved as PDF) and picture files are read with the offline text reader.
 * The reader is picked from the script on the page: the Arabic one, or the Latin one for English, French...
 */
class DocText(private val ctx: Context, private val store: PackStore) {

    /** [pageSizes] are in the same units as the line positions: PDF points, or picture pixels. */
    class Result(val lines: List<TextLine>, val lang: String, val scannedPages: Int, val missingOcr: Boolean,
                 val pageSizes: List<Pair<Float, Float>> = emptyList(), val isPdf: Boolean = true)

    fun read(uri: Uri, hintLang: String?, progress: (Int, Int) -> Unit, cancelled: () -> Boolean): Result =
        if (PdfTools.isPdf(ctx, uri)) readPdf(uri, hintLang, progress, cancelled) else readImage(uri, hintLang)

    private fun readPdf(uri: Uri, hintLang: String?, progress: (Int, Int) -> Unit, cancelled: () -> Boolean): Result {
        PDFBoxResourceLoader.init(ctx.applicationContext)
        val lines = ArrayList<TextLine>()
        val needOcr = ArrayList<Int>()
        val pages: Int
        ctx.contentResolver.openInputStream(uri)!!.use { input ->
            PDDocument.load(input).use { doc ->
                pages = doc.numberOfPages
                for (i in 0 until pages) {
                    if (cancelled()) break
                    progress(i, pages)
                    val found = PageLines(i).run(doc)
                    if (found.sumOf { it.text.length } < 20) needOcr += i else lines += found
                }
            }
        }
        var missing = false
        if (needOcr.isNotEmpty()) {
            val fd = ctx.contentResolver.openFileDescriptor(uri, "r") ?: return Result(lines, guess(lines, hintLang), 0, false)
            fd.use { pfd ->
                PdfRenderer(pfd).use { r ->
                    for (i in needOcr) {
                        if (cancelled()) break
                        progress(i, pages)
                        val page = r.openPage(i)
                        // About 200 dpi: enough for the reader, small enough for an older phone.
                        val scale = 200f / 72f
                        val bmp = Bitmap.createBitmap((page.width * scale).toInt(), (page.height * scale).toInt(), Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        page.close()
                        val ocr = ocrBitmap(bmp, i, hintLang, page.width.toFloat() / bmp.width)
                        bmp.recycle()
                        if (ocr == null) { missing = true; break }
                        lines += ocr
                    }
                }
            }
        }
        // Pages in order; inside a page the lines already come in reading order.
        lines.sortBy { it.page }
        val sizes = ctx.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            PdfRenderer(pfd).use { r -> (0 until r.pageCount).map { i -> r.openPage(i).use { it.width.toFloat() to it.height.toFloat() } } }
        }.orEmpty()
        return Result(lines, guess(lines, hintLang), needOcr.size, missing, sizes, true)
    }

    private fun readImage(uri: Uri, hintLang: String?): Result {
        val bmp = loadUpright(ctx, uri, MAX_PICTURE) ?: return Result(emptyList(), hintLang ?: "und", 1, false, isPdf = false)
        val ocr = ocrBitmap(bmp, 0, hintLang, 1f)
        val size = bmp.width.toFloat() to bmp.height.toFloat()
        bmp.recycle()
        return Result(ocr.orEmpty(), guess(ocr.orEmpty(), hintLang), 1, ocr == null, listOf(size), false)
    }

    private fun guess(lines: List<TextLine>, hint: String?) =
        hint ?: LangDetect.detect(lines.take(80).joinToString(" ") { it.text })

    /** Reads a page picture; null when no reader pack is installed. */
    private fun ocrBitmap(bmp: Bitmap, page: Int, hintLang: String?, unit: Float): List<TextLine>? {
        val gray = toGray(bmp)
        val boxes = LineFinder.lines(gray)
        if (boxes.isEmpty()) return emptyList()
        val ar = Catalog.ocrFor("ar"); val lat = Catalog.ocrFor("en")
        val haveAr = store.installed(ar); val haveLat = store.installed(lat)
        if (!haveAr && !haveLat) return null
        val useArabic = when {
            hintLang == "ar" || hintLang == "fa" || hintLang == "ur" -> haveAr
            hintLang != null -> !haveLat
            !haveAr -> false
            !haveLat -> true
            else -> {
                // Read the three longest lines with the Arabic reader: Arabic letters in the result mean Arabic.
                LineReader(store.dir(ar), 2, rtl = true).use { r ->
                    val sample = boxes.sortedByDescending { it.w }.take(3).joinToString(" ") { r.read(gray, it) }
                    LangDetect.detect(sample) == "ar"
                }
            }
        }
        val pack = if (useArabic) ar else lat
        // With Arabic text the Latin reader also helps: it picks up the digits the Arabic reader skips.
        val latin = if (useArabic && haveLat) LineReader(store.dir(lat), 2, rtl = false) else null
        return try {
            LineReader(store.dir(pack), 2, rtl = useArabic).use { r ->
                boxes.mapNotNull { b ->
                    val t = r.readMixed(gray, b, latin)
                    if (t.isBlank()) null else TextLine(t, page, b.left * unit, b.top * unit, b.right * unit, b.bottom * unit)
                }
            }
        } finally { latin?.close() }
    }

    private fun toGray(bmp: Bitmap): Gray {
        val w = bmp.width; val h = bmp.height
        val row = IntArray(w)
        val px = ByteArray(w * h)
        for (y in 0 until h) {
            bmp.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                val c = row[x]
                px[y * w + x] = ((((c shr 16) and 0xFF) * 77 + ((c shr 8) and 0xFF) * 150 + (c and 0xFF) * 29) shr 8).toByte()
            }
        }
        return Gray(w, h, px)
    }

    /** PDFBox's text reader, keeping each line with where it sits on the page. */
    internal class PageLines(val page: Int) : PDFTextStripper() {
        private val words = ArrayList<PdfWord>()
        init { sortByPosition = true }

        fun run(doc: PDDocument): List<TextLine> {
            startPage = page + 1; endPage = page + 1
            getText(doc)
            return Lines.build(words, page)
        }

        override fun writeString(text: String, positions: MutableList<TextPosition>) {
            if (text.isBlank() || positions.isEmpty()) return
            var l = Float.MAX_VALUE; var r = 0f; var t = Float.MAX_VALUE; var b = 0f
            for (p in positions) {
                if (p.unicode.isNullOrBlank()) continue
                // The font size gives the real line; some files write it as 1 and scale the page instead.
                val size = (if (p.fontSizeInPt >= maxOf(4f, p.heightDir * 0.9f)) p.fontSizeInPt else maxOf(p.heightDir * 1.35f, 4f)).coerceAtMost(120f)
                l = minOf(l, p.xDirAdj); r = maxOf(r, p.xDirAdj + p.widthDirAdj)
                t = minOf(t, p.yDirAdj - size * 0.82f); b = maxOf(b, p.yDirAdj + size * 0.22f)
            }
            if (r <= l || b <= t) return
            val font = runCatching { positions.first().font }.getOrNull()
            val name = runCatching { font?.name }.getOrNull().orEmpty().lowercase()
            val mono = monoFonts.any { it in name } || runCatching { font?.fontDescriptor?.isFixedPitch }.getOrNull() == true
            val bold = "bold" in name || "black" in name || "heavy" in name || runCatching { font?.fontDescriptor?.isForceBold }.getOrNull() == true
            words += PdfWord(if (text.any { it.code in 0x600..0x6FF }) arabicWord(positions) else text, l, t, r, b, mono, bold)
        }

        /**
         * An Arabic word from its placed letters, right to left. The stripper turns words around letter by letter,
         * which also turns joined letters such as "لا" into "ال"; taking whole glyphs keeps them right.
         */
        private fun arabicWord(positions: List<TextPosition>): String {
            val sb = StringBuilder(); val run = ArrayList<String>()
            for (p in positions.filter { it.unicode != null }.sortedByDescending { it.xDirAdj }) {
                val u = java.text.Normalizer.normalize(p.unicode, java.text.Normalizer.Form.NFKC)
                if (u.any { it.isDigit() || it in 'A'..'z' }) { run.add(0, u); continue }
                run.forEach { sb.append(it) }; run.clear(); sb.append(u)
            }
            run.forEach { sb.append(it) }
            return sb.toString()
        }

        private companion object { val monoFonts = listOf("mono", "courier", "consol", "typewriter", "menlo", "cmtt", "lettergothic", "ocr", "code") }
    }

    companion object {
        const val MAX_PICTURE = 2400

        fun loadUpright(ctx: Context, uri: Uri, maxLong: Int): Bitmap? {
            val cr = ctx.contentResolver
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
            if (o.outWidth <= 0) return null
            var sample = 1
            while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= maxLong) sample *= 2
            val bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
            val deg = runCatching { cr.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0 }.getOrDefault(0)
            if (deg == 0) return bmp
            val m = Matrix().apply { postRotate(deg.toFloat()) }
            return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true).also { if (it !== bmp) bmp.recycle() }
        }
    }
}
