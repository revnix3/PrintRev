package com.printrev.app.translate

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import com.printrev.app.render.EditFonts
import com.printrev.app.render.TextFont
import com.printrev.translate.Block
import com.printrev.translate.TextKit
import com.printrev.translate.TextLine
import java.io.OutputStream

/**
 * Writes the translation onto the original pages, so the file keeps its own look: its fonts, pictures,
 * tables, margins and page count.
 *
 * Under: each line of the original gets its share of the paragraph's translation right below it, in small
 * type on a soft highlight. To make room, the page is cut between lines and the pieces move down a little;
 * the whole page is shrunk slightly so it still fits on one sheet.
 * In place: each line is covered with the paper's own colour and its translation is written in that space.
 */
object OverlayPdf {
    private const val INK = 0xFF16171C.toInt()
    private const val DPI = 200f

    /** Units of [lines] and [pageSizes]: PDF points for a PDF, pixels for a picture. */
    fun write(
        ctx: Context, source: Uri, isPdf: Boolean, pageSizes: List<Pair<Float, Float>>,
        blocks: List<Block>, translations: List<String?>, mode: TrMode, mark: TrMark, to: String, out: OutputStream,
        progress: (Int, Int) -> Unit = { _, _ -> },
    ) {
        val chunks = HashMap<TextLine, String>()
        val spans = HashMap<TextLine, Pair<Float, Float>>()
        blocks.forEachIndexed { i, b ->
            val t = translations.getOrNull(i)
            if (!b.keep && t != null && b.lines.isNotEmpty()) {
                chunks += TextKit.share(t, b.lines)
                val span = b.lines.minOf { it.left } to b.lines.maxOf { it.right }
                b.lines.forEach { spans[it] = span }
            }
        }
        val byPage = chunks.keys.groupBy { it.page }
        val doc = PdfDocument()
        var outPage = 0
        fun pageCanvas(w: Int, h: Int, draw: (Canvas) -> Unit) {
            val p = doc.startPage(PdfDocument.PageInfo.Builder(w, h, ++outPage).create())
            draw(p.canvas); doc.finishPage(p)
        }
        if (isPdf) {
            ctx.contentResolver.openFileDescriptor(source, "r")!!.use { pfd ->
                PdfRenderer(pfd).use { r ->
                    for (i in 0 until r.pageCount) {
                        progress(i, r.pageCount)
                        val page = r.openPage(i)
                        val w = page.width; val h = page.height
                        val k = DPI / 72f
                        val bmp = Bitmap.createBitmap((w * k).toInt(), (h * k).toInt(), Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        page.close()
                        // Page units are points here; the picture is k pixels per point.
                        layoutPage(bmp, k, w.toFloat(), h.toFloat(), byPage[i].orEmpty(), chunks, spans, mode, mark, to, 1f) { cw, ch, d -> pageCanvas(cw, ch, d) }
                        bmp.recycle()
                    }
                }
            }
        } else {
            val bmp = DocText.loadUpright(ctx, source, DocText.MAX_PICTURE) ?: error("cannot open")
            val (pw, ph) = pageSizes.firstOrNull() ?: (bmp.width.toFloat() to bmp.height.toFloat())
            // A picture becomes an A4-wide page; its lines were found in its own pixels.
            val toPt = 595f / pw
            layoutPage(bmp, bmp.width / pw, pw, ph, byPage[0].orEmpty(), chunks, spans, mode, mark, to, toPt) { cw, ch, d -> pageCanvas(cw, ch, d) }
            bmp.recycle()
        }
        doc.writeTo(out)
        doc.close()
    }

    private fun isRtl(lang: String) = lang == "ar" || lang == "fa" || lang == "he" || lang == "ur"

    private fun small(text: String, width: Int, size: Float, to: String): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; color = INK
            typeface = (if (isRtl(to)) EditFonts.resolve(TextFont.NASKH) else null) ?: Typeface.SERIF
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(20))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(if (isRtl(to)) TextDirectionHeuristics.RTL else TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setIncludePad(false).setLineSpacing(0f, 1f)
            .build()
    }

    /** One original page. Units: page units (u); [k] picture pixels per u; [toPt] points per u. */
    internal fun layoutPage(
        bmp: Bitmap, k: Float, pw: Float, ph: Float, lines: List<TextLine>, chunks: Map<TextLine, String>,
        spans: Map<TextLine, Pair<Float, Float>>, mode: TrMode, mark: TrMark, to: String, toPt: Float, emit: (Int, Int, (Canvas) -> Unit) -> Unit,
    ) {
        val wPt = (pw * toPt).toInt(); val hPt = (ph * toPt).toInt()
        val filter = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        if (mode == TrMode.REPLACE || lines.isEmpty()) {
            emit(wPt, hPt) { c ->
                c.scale(toPt, toPt)
                c.drawBitmap(bmp, null, RectF(0f, 0f, pw, ph), filter)
                if (mode == TrMode.REPLACE) for (l in lines) replaceLine(c, bmp, k, l, chunks[l] ?: continue, spans[l] ?: (l.left to l.right), to)
            }
            return
        }
        // Bands: lines that share height (columns side by side) get their translations in one strip.
        val sorted = lines.sortedBy { it.top }
        val bands = ArrayList<MutableList<TextLine>>()
        for (l in sorted) {
            val b = bands.lastOrNull()
            if (b != null && l.top < b.maxOf { it.bottom } - 0.3f * l.height) b += l else bands += mutableListOf(l)
        }
        class Band(val bottom: Float, val height: Float, val items: List<Pair<TextLine, StaticLayout>>)
        val laid = bands.map { band ->
            val items = band.map { l ->
                val size = (l.height * 0.58f).coerceIn(5f / toPt, 9.5f / toPt)
                // Each piece may use the whole width of its paragraph, so short lines do not squeeze it.
                val (a, b) = spans[l] ?: (l.left to l.right)
                l to small(chunks.getValue(l), (b - a).toInt().coerceAtLeast(40), size, to)
            }
            Band(band.maxOf { it.bottom }, items.maxOf { it.second.height }.toFloat() + 3f / toPt, items)
        }
        val extra = laid.sumOf { it.height.toDouble() }.toFloat()
        // Shrink the page just enough to keep one sheet per page, but never below 78 %.
        val s = (ph / (ph + extra)).coerceAtLeast(0.78f)
        val capacity = ph / s
        val x0 = (pw - pw * s) / 2f / s     // centre the narrower page

        val ops = ArrayList<(Canvas) -> Unit>()
        var y = 0f
        fun flush() {
            val list = ops.toList(); ops.clear()
            emit(wPt, hPt) { c -> c.scale(toPt * s, toPt * s); c.translate(x0, 0f); list.forEach { it(c) } }
            y = 0f
        }
        fun strip(from: Float, to: Float) {
            var a = from
            while (a < to - 0.01f) {
                if (y >= capacity - 1f) flush()
                val take = minOf(to - a, capacity - y)
                val src = Rect(0, (a * k).toInt(), bmp.width, ((a + take) * k).toInt().coerceAtMost(bmp.height))
                val dst = RectF(0f, y, pw, y + take)
                ops += { c -> c.drawBitmap(bmp, src, dst, filter) }
                y += take; a += take
            }
        }
        var cut = 0f
        for (b in laid) {
            val end = (b.bottom + 1.5f / toPt).coerceAtMost(ph)
            if (y + (end - cut) + b.height > capacity && y > 0f) flush()
            strip(cut, end); cut = end
            val top = y
            for ((l, lay) in b.items) {
                val (a, _) = spans[l] ?: (l.left to l.right)
                val textW = (0 until lay.lineCount).maxOf { lay.getLineWidth(it) }
                val rtl = isRtl(to)
                ops += { c ->
                    val boxL = if (rtl) a + lay.width - textW else a
                    val box = RectF(boxL - 2f / toPt, top, boxL + textW + 2f / toPt, top + lay.height + 2f / toPt)
                    c.drawRoundRect(box, 2f / toPt, 2f / toPt, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mark.fill; alpha = 210 })
                    val edge = if (rtl) box.right else box.left
                    c.drawRect(edge - 0.7f / toPt, box.top + 1f / toPt, edge + 0.7f / toPt, box.bottom - 1f / toPt, Paint().apply { color = mark.edge })
                    c.save(); c.translate(a, top + 1f / toPt); lay.draw(c); c.restore()
                }
            }
            y += b.height
        }
        strip(cut, ph)
        flush()
    }

    /** Covers one line with the paper colour around it and writes the translation in that place. */
    private fun replaceLine(c: Canvas, bmp: Bitmap, k: Float, l: TextLine, text: String, span: Pair<Float, Float>, to: String) {
        val paper = paperAround(bmp, k, l)
        val box = RectF(l.left - 1f, l.top - 0.5f, l.right + 1f, l.bottom + 0.5f)
        c.drawRect(box, Paint().apply { color = paper })
        // The translation may use the paragraph's full width, so it keeps a readable size; it starts on
        // the side its own language reads from.
        val width = (span.second - span.first).toInt().coerceAtLeast(40)
        var size = l.height * 0.72f
        var lay = small(text, width, size, to)
        while (lay.lineCount > 1 && size > l.height * 0.5f) { size *= 0.92f; lay = small(text, width, size, to) }
        if (lay.lineCount > 1) {
            // Still too long for one line: let the line's own box grow a little downward.
            c.drawRect(RectF(span.first - 1f, l.bottom, span.second + 1f, l.top + lay.height + 1f), Paint().apply { color = paper })
        }
        c.save(); c.translate(span.first, l.top + ((l.height - lay.height) / 2f).coerceAtLeast(0f)); lay.draw(c); c.restore()
    }

    private fun paperAround(bmp: Bitmap, k: Float, l: TextLine): Int {
        val xs = listOf(l.left - 2f, (l.left + l.right) / 2f, l.right + 2f)
        val ys = listOf(l.top - 2f, l.bottom + 2f)
        var r = 0; var g = 0; var b = 0; var n = 0
        for (x in xs) for (y in ys) {
            val px = (x * k).toInt().coerceIn(0, bmp.width - 1); val py = (y * k).toInt().coerceIn(0, bmp.height - 1)
            val c = bmp.getPixel(px, py); r += Color.red(c); g += Color.green(c); b += Color.blue(c); n++
        }
        return Color.rgb(r / n, g / n, b / n)
    }
}
