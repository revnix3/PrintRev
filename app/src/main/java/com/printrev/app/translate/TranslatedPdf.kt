package com.printrev.app.translate

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import com.printrev.app.render.EditFonts
import com.printrev.app.render.TextFont
import com.printrev.translate.Block
import java.io.OutputStream

enum class TrMode { REPLACE, UNDER }
enum class TrMark(val fill: Int, val edge: Int) {
    YELLOW(0xFFFFF3A6.toInt(), 0xFFE8C21A.toInt()),
    RED(0xFFFFD7D9.toInt(), 0xFFC8102E.toInt()),
    BLUE(0xFFD6E9FF.toInt(), 0xFF2F6FB5.toInt()),
    /** No highlight: the translation is written in blue ink instead. */
    NONE(0x00FFFFFF, 0xFF1B4C96.toInt()),
}

/**
 * Writes the translated document as an A4 PDF that prints well: in place of the original text, or with
 * each paragraph's translation right under it on a soft highlight. Equations and number lines stay as
 * they were. Arabic is set right to left in Naskh, other languages in the regular face.
 */
object TranslatedPdf {
    private const val W = 595; private const val H = 842
    private const val M = 50f
    private const val INK = 0xFF16171C.toInt()
    private const val RED_INK = 0xFFC8102E.toInt()

    /** Where pages go: a PDF file, or pictures for a preview. Sizes are A4 in points. */
    interface Sink { fun start(n: Int, w: Int, h: Int): Canvas; fun end() }

    fun write(blocks: List<Block>, translations: List<String?>, mode: TrMode, mark: TrMark, from: String, to: String, out: OutputStream) {
        val doc = PdfDocument()
        var cur: PdfDocument.Page? = null
        draw(blocks, translations, mode, mark, from, to, object : Sink {
            override fun start(n: Int, w: Int, h: Int): Canvas = doc.startPage(PdfDocument.PageInfo.Builder(w, h, n).create()).also { cur = it }.canvas
            override fun end() { cur?.let { doc.finishPage(it) }; cur = null }
        })
        doc.writeTo(out)
        doc.close()
    }

    fun draw(blocks: List<Block>, translations: List<String?>, mode: TrMode, mark: TrMark, from: String, to: String, sink: Sink) {
        class P(val canvas: Canvas)
        var pageNo = 0
        var page: P? = null
        var y = 0f
        val width = (W - 2 * M).toInt()

        fun finish() { page?.let { footer(it.canvas, pageNo, from, to); sink.end() }; page = null }
        fun newPage() {
            finish(); pageNo++
            page = P(sink.start(pageNo, W, H))
            y = M
        }
        fun need(h: Float) { if (page == null || y + h > H - M - 18) newPage() }

        var lastSourcePage = -1
        for ((i, b) in blocks.withIndex()) {
            if (b.page != lastSourcePage && lastSourcePage >= 0) {
                // A thin rule marks where the next page of the original begins.
                need(22f)
                val c = page!!.canvas
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000; strokeWidth = 0.6f }
                c.drawLine(M, y + 8, W - M, y + 8, p)
                y += 18f
            }
            lastSourcePage = b.page
            val tr = translations.getOrNull(i)
            if (b.keep || tr == null) {
                val l = layout(b.text, from, width, 10.5f, if (b.keep) Typeface.MONOSPACE else null, INK, center = b.keep)
                need(l.height + 8f); draw(page!!.canvas, l, M, y); y += l.height + 8f
                continue
            }
            if (mode == TrMode.REPLACE) {
                val l = layout(tr, to, width, 11f, null, INK)
                need(l.height + 10f); draw(page!!.canvas, l, M, y); y += l.height + 10f
            } else {
                val orig = layout(b.text, from, width, 10.5f, null, INK)
                val trl = layout(tr, to, width - 16, 10.5f, null, if (mark == TrMark.NONE) mark.edge else INK)
                val total = orig.height + 4f + trl.height + 10f + 12f
                need(minOf(total, (H - 2 * M - 18)))
                draw(page!!.canvas, orig, M, y); y += orig.height + 4f
                if (y + trl.height + 10f > H - M - 18) newPage()
                val c = page!!.canvas
                val box = RectF(M - 2, y, W - M + 2, y + trl.height + 10f)
                c.drawRoundRect(box, 5f, 5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mark.fill })
                val rtl = isRtl(to)
                val edgeX = if (rtl) box.right - 2.5f else box.left + 2.5f
                c.drawRect(edgeX - 1.5f, box.top + 3, edgeX + 1.5f, box.bottom - 3, Paint().apply { color = mark.edge })
                draw(c, trl, M + 8, y + 5f); y += trl.height + 10f + 12f
            }
        }
        if (page == null) newPage()
        finish()
    }

    private fun isRtl(lang: String) = lang == "ar" || lang == "fa" || lang == "he" || lang == "ur"

    private fun layout(text: String, lang: String, width: Int, size: Float, face: Typeface?, color: Int, center: Boolean = false): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color
            typeface = face ?: (if (isRtl(lang)) EditFonts.resolve(TextFont.NASKH) else null) ?: Typeface.SERIF
        }
        val align = if (center) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(align)
            .setTextDirection(if (isRtl(lang)) TextDirectionHeuristics.RTL else TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setLineSpacing(2f, 1.12f)
            .build()
    }

    private fun draw(c: Canvas, l: StaticLayout, x: Float, y: Float) { c.save(); c.translate(x, y); l.draw(c); c.restore() }

    /** A small red-ink quill and the page number: the app's mark, quiet enough to print on every page. */
    private fun footer(c: Canvas, n: Int, from: String, to: String) {
        val y = H - M + 14
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x22000000; strokeWidth = 0.5f }
        c.drawLine(M, y - 12, W - M, y - 12, line)
        val quill = Path().apply {
            moveTo(M, y + 2); cubicTo(M + 3, y - 6, M + 9, y - 10, M + 14, y - 9)
            cubicTo(M + 11, y - 4, M + 6, y, M, y + 2); close()
        }
        c.drawPath(quill, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = RED_INK; alpha = 170 })
        c.drawLine(M, y + 2, M + 12, y - 8, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99FFFFFF.toInt(); strokeWidth = 0.5f })
        val t = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 7.5f; color = 0x99000000.toInt() }
        c.drawText("PrintRev · ${from.uppercase()} → ${to.uppercase()}", M + 18, y, t)
        val num = n.toString()
        c.drawText(num, W - M - t.measureText(num), y, t)
    }
}
