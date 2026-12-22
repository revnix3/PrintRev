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
import com.printrev.translate.Lines
import com.printrev.translate.TextKit
import com.printrev.translate.TextLine
import java.io.OutputStream

/**
 * Writes the translation onto the original pages, so the file keeps its own look: its fonts, pictures,
 * tables, margins and page count. One page in gives exactly one page out.
 *
 * Under: every line of the original gets its share of the translation right below it, as wide as the line
 * itself. The gap that is already there is used first; where it is too small the page is opened at an empty
 * row and that row is repeated, so coloured boxes and table borders run on without a break. Empty margins
 * take up the growth, and only what is still too tall makes the whole page a little smaller.
 * In place: each line is covered with the paper's own colour and its translation is written there, in the
 * colour and weight of the original.
 */
object OverlayPdf {
    private const val INK = 0xFF16171C.toInt()
    private const val PLAIN_INK = 0xFF1B4C96.toInt()
    private const val DPI = 200f
    /** Room above and below the baseline that Naskh and serif letters really need, as parts of the letter size. */
    private const val UP = 0.88f
    private const val DOWN = 0.36f

    /** Units of the blocks' lines and of [pageSizes]: PDF points for a PDF, pixels for a picture. */
    fun write(
        ctx: Context, source: Uri, isPdf: Boolean, pageSizes: List<Pair<Float, Float>>,
        blocks: List<Block>, translations: List<String?>, mode: TrMode, mark: TrMark, to: String, out: OutputStream,
        progress: (Int, Int) -> Unit = { _, _ -> },
    ) {
        val byPage = blocks.mapIndexedNotNull { i, b ->
            translations.getOrNull(i)?.takeIf { !b.keep && it.isNotBlank() && b.lines.isNotEmpty() }?.let { Para(b.lines, it.trim()) }
        }.groupBy { it.lines.first().page }
        val doc = PdfDocument()
        var outPage = 0
        fun page(w: Int, h: Int, draw: (Canvas) -> Unit) {
            val p = doc.startPage(PdfDocument.PageInfo.Builder(w, h, ++outPage).create())
            draw(p.canvas); doc.finishPage(p)
        }
        try {
            if (isPdf) {
                ctx.contentResolver.openFileDescriptor(source, "r")!!.use { pfd ->
                    PdfRenderer(pfd).use { r ->
                        for (i in 0 until r.pageCount) {
                            progress(i, r.pageCount)
                            val pg = r.openPage(i)
                            val w = pg.width; val h = pg.height
                            // Large sheets (A3, posters) are drawn at a lower resolution to stay within memory.
                            val k = minOf(DPI / 72f, 3400f / maxOf(w, h))
                            val bmp = Bitmap.createBitmap((w * k).toInt().coerceAtLeast(1), (h * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            pg.use { it.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT) }
                            drawPage(bmp, k, w.toFloat(), h.toFloat(), byPage[i].orEmpty(), mode, mark, to, 1f, ::page)
                            bmp.recycle()
                        }
                    }
                }
            } else {
                val bmp = DocText.loadUpright(ctx, source, DocText.MAX_PICTURE) ?: error("cannot open")
                val (pw, ph) = pageSizes.firstOrNull() ?: (bmp.width.toFloat() to bmp.height.toFloat())
                // A picture becomes an A4-wide page; its lines were found in its own pixels.
                drawPage(bmp, bmp.width / pw, pw, ph, byPage[0].orEmpty(), mode, mark, to, 595f / pw, ::page)
                bmp.recycle()
            }
            doc.writeTo(out)
        } finally { doc.close() }
    }

    /** A paragraph of the original and its translation. */
    internal class Para(val lines: List<TextLine>, val text: String)

    /** One row of translated text: where it starts, how wide its box is, and its words. */
    private class Row(val text: String, val size: Float, val left: Float, val right: Float, val last: Boolean, val center: Boolean) {
        val height get() = size * (UP + DOWN)
    }

    private fun isRtl(lang: String) = lang == "ar" || lang == "fa" || lang == "he" || lang == "ur"

    private fun paint(size: Float, to: String, color: Int, bold: Boolean) = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textSize = size; this.color = color
        typeface = (if (isRtl(to)) EditFonts.resolve(TextFont.NASKH) else null) ?: Typeface.SERIF
        isFakeBoldText = bold
    }

    /** One original page. Units: page units (u); [k] picture pixels per u; [toPt] points per u. */
    internal fun drawPage(
        bmp: Bitmap, k: Float, pw: Float, ph: Float, paras: List<Para>, mode: TrMode, mark: TrMark, to: String, toPt: Float,
        emit: (Int, Int, (Canvas) -> Unit) -> Unit,
    ) {
        val wPt = (pw * toPt).toInt().coerceAtLeast(1); val hPt = (ph * toPt).toInt().coerceAtLeast(1)
        val smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val all = paras.flatMap { it.lines }
        if (all.isEmpty() || mode == TrMode.REPLACE) {
            emit(wPt, hPt) { c ->
                c.scale(toPt, toPt)
                c.drawBitmap(bmp, null, RectF(0f, 0f, pw, ph), smooth)
                // All the old text is covered first, so no cover falls on a translation already written.
                val looks = HashMap<TextLine, Int>()
                for (l in all) {
                    val (paper, ink) = look(bmp, k, l); looks[l] = ink
                    c.drawRect(RectF(l.left - 1f, l.top, l.right + 1f, l.bottom), Paint().apply { color = paper })
                }
                paras.forEach { replace(c, bmp, k, pw, it, all, to, looks) }
            }
            return
        }
        // Big letters first; a crowded page gets smaller ones before the page itself has to shrink.
        var plan = UnderPage(bmp, k, pw, ph, paras, all, to, 0.76f, toPt)
        var f = 0.76f
        while (plan.scale < 0.84f && f > 0.56f) { f -= 0.05f; plan = UnderPage(bmp, k, pw, ph, paras, all, to, f, toPt) }
        val tall = plan.compose()
        val s = plan.scale
        emit(wPt, hPt) { c ->
            c.scale(toPt, toPt)
            if (s < 1f) c.drawColor(bmp.getPixel(1.coerceAtMost(bmp.width - 1), bmp.height - 1))
            c.translate((pw - pw * s) / 2f, 0f); c.scale(s, s)
            c.drawBitmap(tall, null, RectF(0f, 0f, pw, tall.height / k), smooth)
            plan.rows.forEach { (y, row) -> drawRow(c, row, y, to, mark, toPt) }
        }
        tall.recycle()
    }

    // ---------------- words into lines ----------------

    /** Words, with a formula or an address (kept in one direction) counted as one word. */
    private fun words(t: String) = Regex("\\S*\u2066[^\u2069]*\u2069\\S*|\\S+").findAll(t).map { it.value }.toList()

    /** How far a line's box may grow to each side before it meets another text or the page's edge. */
    private fun reach(l: TextLine, all: List<TextLine>, pw: Float, bmp: Bitmap, k: Float): Pair<Float, Float> {
        val margin = minOf(all.minOf { it.left }, pw * 0.08f).coerceAtLeast(pw * 0.02f)
        var a = margin; var b = pw - margin
        for (o in all) {
            if (o.top >= l.bottom - 0.3f * l.height || o.bottom <= l.top + 0.3f * l.height) continue
            if (o.right <= l.left) a = maxOf(a, (o.right + l.left) / 2)
            if (o.left >= l.right) b = minOf(b, (o.left + l.right) / 2)
        }
        // A ruled line (the border of a table cell or a box) stops it too.
        val y0 = (l.top * k).toInt().coerceIn(0, bmp.height - 1); val y1 = (l.bottom * k).toInt().coerceIn(y0 + 1, bmp.height)
        val col = IntArray(y1 - y0)
        fun ruled(x: Int): Boolean {
            bmp.getPixels(col, 0, 1, x, y0, 1, col.size)
            return col.all { (it shr 8 and 0xFF) < 200 } && col.maxOf { it shr 8 and 0xFF } - col.minOf { it shr 8 and 0xFF } < 60
        }
        fun paper(x: Int): Int { bmp.getPixels(col, 0, 1, x, y0, 1, col.size); return col[0] shr 8 and 0xFF }
        val from = ((l.right + 1f) * k).toInt().coerceIn(0, bmp.width - 1); val back = ((l.left - 1f) * k).toInt().coerceIn(0, bmp.width - 1)
        if (paper(from) >= 200) (from until (b * k).toInt().coerceAtMost(bmp.width)).firstOrNull(::ruled)?.let { b = it / k - 1.5f }
        if (paper(back) >= 200) (back downTo (a * k).toInt().coerceAtLeast(0)).firstOrNull(::ruled)?.let { a = it / k + 1.5f }
        return minOf(a, l.left) to maxOf(b, l.right)
    }

    /**
     * The rows that carry a paragraph's translation, one list per original line. The letters are as large as
     * the lines allow; a short original with a long translation grows sideways, and only then takes two rows.
     */
    private fun rows(p: Para, all: List<TextLine>, pw: Float, to: String, factor: Float, wholeSpan: Boolean, bmp: Bitmap, k: Float): List<List<Row>> {
        val ws = words(p.text)
        val unit = paint(100f, to, INK, false)
        val wide = FloatArray(ws.size) { unit.measureText(ws[it]) / 100f }
        val space = unit.measureText(" ") / 100f
        val h = p.lines.map { it.height }.sorted()[p.lines.size / 2]
        val max = h * factor; val low = h * minOf(factor, 0.5f)
        val a = p.lines.minOf { it.left }; val b = p.lines.maxOf { it.right }
        val center = p.lines.size == 1 && kotlin.math.abs((a + b) / 2 - pw / 2) < pw * 0.03f && a > pw * 0.15f
        val own = p.lines.map { if (wholeSpan) a to b else it.left to it.right }
        val grown = p.lines.map { l -> val (x, y) = reach(l, all, pw, bmp, k); if (isRtl(to) || center) x to y else l.left to y }
        fun room(boxes: List<Pair<Float, Float>>) = FloatArray(boxes.size) { boxes[it].second - boxes[it].first }

        var boxes = own; var perLine = 1
        var fit = TextKit.fit(wide, space, room(own), max, max * 0.8f)
        // Only a lone line may run past its own end; inside a paragraph all lines keep their edges.
        if (fit == null && p.lines.size == 1) { fit = TextKit.fit(wide, space, room(grown), max, max * 0.8f); if (fit != null) boxes = grown }
        if (fit == null) { boxes = own; fit = TextKit.fit(wide, space, room(own), max, low) }
        if (fit == null) { boxes = grown; fit = TextKit.fit(wide, space, room(grown), max, low) }
        while (fit == null && perLine < 6) {
            perLine++
            boxes = grown.flatMap { g -> List(perLine) { g } }
            fit = TextKit.fit(wide, space, room(boxes), max * 0.9f, low)
        }
        val counts = fit?.counts ?: IntArray(boxes.size).also { it[it.size - 1] = ws.size }
        val size = fit?.size ?: low
        val lastUsed = counts.indexOfLast { it > 0 }
        var at = 0
        val rows = boxes.mapIndexed { i, box ->
            val text = ws.subList(at, at + counts[i]).joinToString(" "); at += counts[i]
            // A lone line that had to grow is only as wide as its words, and stays next to its original.
            var (x0, x1) = box
            if (boxes !== own && p.lines.size == 1 && text.isNotEmpty()) {
                val l = p.lines[0]
                val need = maxOf(unit.measureText(text) / 100f * size, l.right - l.left).coerceAtMost(x1 - x0)
                if (center) { x0 = (l.left + l.right - need) / 2; x1 = x0 + need }
                else if (isRtl(to)) { x1 = maxOf(l.right, x0 + need); x0 = x1 - need }
                else { x0 = minOf(l.left, x1 - need); x1 = x0 + need }
            }
            Row(text, size, x0, x1, last = i == lastUsed, center = center)
        }
        return rows.chunked(perLine).map { r -> r.filter { it.text.isNotEmpty() } }
    }

    /** Writes one row with its top at [y]; the words spread until the row is as wide as its line. */
    private fun drawRow(c: Canvas, r: Row, y: Float, to: String, mark: TrMark?, toPt: Float, color: Int = INK, bold: Boolean = false) {
        val rtl = isRtl(to)
        // Text is laid out at a large size and drawn small: at the size of a caption, widths would be rounded too much.
        val z = 40f / r.size
        val p = paint(40f, to, if (mark == TrMark.NONE) PLAIN_INK else color, bold)
        val room = (r.right - r.left) * z
        if (mark != null && mark != TrMark.NONE) {
            val round = 1.5f / toPt
            val box = RectF(r.left - 1f / toPt, y, r.right + 1f / toPt, y + r.height)
            c.drawRoundRect(box, round, round, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = mark.fill; alpha = 215 })
        }
        val text = android.text.SpannableString(r.text)
        val natural = p.measureText(r.text)
        val gaps = r.text.indices.filter { i -> r.text[i] == ' ' && r.text.lastIndexOf('\u2066', i) <= r.text.lastIndexOf('\u2069', i) }
        val space = p.measureText(" ")
        // The last line of a paragraph stays loose, unless it almost reaches the edge anyway.
        val limit = if (!r.last) 0.6f else if (mark == null) 0.93f else 0.72f
        // Far wider than the row, so the text can never break into a second line.
        val w = (room * 2 + 160f).toInt()
        fun layout() = StaticLayout.Builder.obtain(text, 0, text.length, p, w)
            .setAlignment(if (r.center) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(if (rtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR)
            .setIncludePad(false).setMaxLines(1).build()
        var lay = layout()
        val plain = lay.getLineWidth(0)
        if (plain > room) {
            p.textScaleX = (room / plain).coerceAtLeast(0.6f); lay = layout()
        } else if (!r.center && gaps.isNotEmpty() && natural > room * limit && (room - natural) / gaps.size < 48f) {
            // Two rounds: widened spaces do not come out exactly as asked, and the second corrects the first.
            var stretch = 1f
            repeat(2) {
                stretch += (room - lay.getLineWidth(0)) / (gaps.size * space)
                text.getSpans(0, text.length, android.text.style.ScaleXSpan::class.java).forEach { text.removeSpan(it) }
                for (i in gaps) text.setSpan(android.text.style.ScaleXSpan(stretch), i, i + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                lay = layout()
            }
        }
        c.save()
        c.translate(if (r.center) (r.left + r.right) / 2f else if (rtl) r.right else r.left, y + r.size * UP)
        c.scale(1f / z, 1f / z)
        c.translate(if (r.center) -w / 2f else if (rtl) -w.toFloat() else 0f, -lay.getLineBaseline(0).toFloat()); lay.draw(c); c.restore()
    }

    // ---------------- under each line ----------------

    /** A page being opened up: which rows of the picture go where, and the translations between them. */
    private class UnderPage(val bmp: Bitmap, val k: Float, val pw: Float, ph: Float, paras: List<Para>, val all: List<TextLine>, val to: String, factor: Float, val toPt: Float) {
        /** Copies picture rows [from, till) to [at]; when [height] is larger, the one row is repeated. */
        private class Piece(val x0: Int, val x1: Int, val from: Int, val till: Int, val at: Int, val height: Int)
        private val pieces = ArrayList<Piece>()
        val rows = ArrayList<Pair<Float, Row>>()
        private val under = HashMap<TextLine, List<Row>>()
        private var y = 0
        private var cache = IntArray(0); private var cacheAt = -1; private var below = IntArray(0)
        private val top: Int
        private val bottom: Int
        val scale: Float

        init {
            for (p in paras) rows(p, all, pw, to, factor, false, bmp, k).forEachIndexed { i, r -> under[p.lines[i]] = r }
            val lines = all.sortedBy { it.top }
            val gutter = Lines.gutter(lines)
            var done = 0
            if (gutter == null) done = flow(0, bmp.width, 0, bmp.height, lines)
            else {
                var i = 0
                while (i < lines.size) {
                    val inColumn = { l: TextLine -> l.right <= gutter || l.left >= gutter }
                    var j = i
                    if (inColumn(lines[i])) {
                        while (j < lines.size && inColumn(lines[j])) j++
                        val part = lines.subList(i, j)
                        val from = minOf((part.minOf { it.top } * k).toInt(), bmp.height).coerceAtLeast(done)
                        copy(0, bmp.width, done, from)
                        val next = lines.getOrNull(j)?.let { (it.top * k).toInt() } ?: bmp.height
                        val till = clearRow(0, bmp.width, (part.maxOf { it.bottom } * k).toInt(), next).coerceIn(from, bmp.height)
                        val start = y; val g = (gutter * k).toInt()
                        val ends = listOf(Triple(0, g, part.filter { it.right <= gutter }), Triple(g, bmp.width, part.filter { it.left >= gutter })).map { (a, b, ls) ->
                            y = start; flow(a, b, from, till, ls); Triple(a, b, y)
                        }
                        y = ends.maxOf { it.third }
                        for ((a, b, e) in ends) if (e < y) pieces += Piece(a, b, till - 1, till, e, y - e)
                        done = till
                    } else {
                        while (j < lines.size && !inColumn(lines[j])) j++
                        val next = lines.getOrNull(j)?.let { (it.top * k).toInt() } ?: bmp.height
                        val till = clearRow(0, bmp.width, (lines[j - 1].bottom * k).toInt(), next).coerceIn(done, bmp.height)
                        flow(0, bmp.width, done, till, lines.subList(i, j)); done = till
                    }
                    i = j
                }
                copy(0, bmp.width, done, bmp.height)
            }
            // Empty paper at the top and the bottom is given up before anything shrinks.
            val spare = (16f / toPt * k).toInt()
            val grow = y - bmp.height
            var blankTop = 0; while (blankTop < bmp.height / 3 && flat(blankTop, 0, bmp.width) == 0) blankTop++
            var blankEnd = 0; while (blankEnd < bmp.height - blankTop - 2 && flat(bmp.height - 2 - blankEnd, 0, bmp.width) == 0) blankEnd++
            // The last translation may already stand in the bottom margin.
            val used = rows.maxOfOrNull { ((it.first + it.second.height) * k).toInt() } ?: 0
            val end = minOf(blankEnd, y - used).coerceAtLeast(0)
            bottom = minOf(grow, (end - spare).coerceAtLeast(0)).coerceAtLeast(0)
            top = minOf(grow - bottom, (blankTop - spare).coerceAtLeast(0)).coerceAtLeast(0)
            val height = y - top - bottom
            scale = minOf(1f, bmp.height.toFloat() / height)
            if (top > 0) { val moved = rows.map { (at, r) -> at - top / k to r }; rows.clear(); rows += moved }
        }

        /** How many places differ between a row and the one below it: 0 means nothing starts or ends there. */
        private fun flat(row: Int, x0: Int, x1: Int): Int {
            if (row < 0 || row >= bmp.height - 1) return 0
            if (cache.size != bmp.width) { cache = IntArray(bmp.width); below = IntArray(bmp.width) }
            if (cacheAt == row - 1) { val t = cache; cache = below; below = t; bmp.getPixels(below, 0, bmp.width, 0, row + 1, bmp.width, 1) }
            else if (cacheAt != row) { bmp.getPixels(cache, 0, bmp.width, 0, row, bmp.width, 1); bmp.getPixels(below, 0, bmp.width, 0, row + 1, bmp.width, 1) }
            cacheAt = row
            var n = 0
            var x = x0
            while (x < x1) {
                val a = cache[x]; val b = below[x]
                if (a != b && kotlin.math.abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) + kotlin.math.abs((a and 0xFF) - (b and 0xFF)) > 28) n++
                x += 2
            }
            return n
        }

        /** The calmest row at or just after [from], to open the page there without cutting a letter. */
        private fun clearRow(x0: Int, x1: Int, from: Int, till: Int): Int {
            val a = from.coerceIn(1, bmp.height - 1)
            val b = maxOf(till, a + 3).coerceAtMost(bmp.height - 1)
            var best = a; var bestN = Int.MAX_VALUE
            // Rows just above count too: the box of a line is a little taller than its letters.
            for (r in listOf(a..b, (a - 4).coerceAtLeast(1) until a).flatten()) {
                val n = flat(r, x0, x1) + flat(r - 1, x0, x1)
                if (n < bestN) { bestN = n; best = r }
                if (n == 0) break
            }
            return best
        }

        private fun copy(x0: Int, x1: Int, from: Int, till: Int) {
            if (till > from) { pieces += Piece(x0, x1, from, till, y, till - from); y += till - from }
        }

        /** Sends the part of the page between [from] and [till] down, opening it under each line that needs room. */
        private fun flow(x0: Int, x1: Int, from: Int, till: Int, lines: List<TextLine>): Int {
            // Lines at the same height (the cells of a table row) are opened together.
            val bands = ArrayList<MutableList<TextLine>>()
            for (l in lines) {
                val b = bands.lastOrNull()
                if (b != null && l.top < b.minOf { it.bottom } - 0.4f * l.height) b += l else bands += mutableListOf(l)
            }
            var at = from
            bands.forEachIndexed { i, band ->
                val need = band.maxOf { l -> under[l].orEmpty().sumOf { it.height.toDouble() } }.toFloat()
                if (need <= 0f) return@forEachIndexed
                val low = (band.maxOf { it.bottom } * k).toInt()
                val next = bands.getOrNull(i + 1)?.let { b -> (b.minOf { it.top } * k).toInt() } ?: till
                val cut = clearRow(x0, x1, low, minOf(next, low + (band[0].height * 0.7f * k).toInt())).coerceIn(at, till)
                copy(x0, x1, at, cut)
                at = cut
                // How much of the empty space that follows can be used as it is.
                val pad = (0.8f / toPt * k).toInt().coerceAtLeast(1)
                val want = (need * k).toInt() + 2 * pad
                var free = 0
                while (free < want && cut + free < till && flat(cut + free, x0, x1) == 0) free++
                val here = y
                if (free < want) { pieces += Piece(x0, x1, cut.coerceAtMost(bmp.height - 1), cut + 1, y, want - free); y += want - free }
                for (l in band) {
                    var ry = (here + pad) / k
                    for (r in under[l].orEmpty()) { rows += ry to r; ry += r.height }
                }
            }
            copy(x0, x1, at, till)
            return till
        }

        /** The opened page as one picture. */
        fun compose(): Bitmap {
            val out = Bitmap.createBitmap(bmp.width, (y - top - bottom).coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            c.drawColor(bmp.getPixel(0, bmp.height - 1))
            for (p in pieces) c.drawBitmap(bmp, Rect(p.x0, p.from, p.x1, p.till), Rect(p.x0, p.at - top, p.x1, p.at - top + p.height), null)
            return out
        }
    }

    // ---------------- in place of the original ----------------

    private fun replace(c: Canvas, bmp: Bitmap, k: Float, pw: Float, p: Para, all: List<TextLine>, to: String, ink: Map<TextLine, Int>) {
        // Text that now reads the other way moves to the other edge, unless it is a table cell, a column or a code comment.
        val a = all.minOf { it.left }; val b = all.maxOf { it.right }
        val alone = p.lines.none { l -> l.mono || all.any { it !== l && it !in p.lines && it.top < l.bottom - 0.4f * l.height && it.bottom > l.top + 0.4f * l.height } }
        val (ra, rb) = if (alone) reach(p.lines[0], all, pw, bmp, k) else 0f to 0f
        val turn = alone && isRtl(to) && ra <= a + 2f && rb >= b - 2f && Lines.gutter(all) == null
        val place = if (turn) Para(p.lines.map { it.copy(left = a + b - it.right, right = a + b - it.left) }, p.text) else p
        val bold = p.lines.count { it.bold } * 2 > p.lines.size
        rows(place, all, pw, to, 0.92f, true, bmp, k).forEachIndexed { i, list ->
            val l = p.lines[i]
            val total = list.sumOf { it.height.toDouble() }.toFloat()
            // Two rows in the place of one are squeezed into it rather than written over the next line.
            val squeeze = if (total > l.height * 1.25f) l.height * 1.25f / total else 1f
            var y = l.top + (l.height - total * squeeze) / 2f
            for (r in list) {
                val row = if (squeeze < 1f) Row(r.text, r.size * squeeze, r.left, r.right, r.last, r.center) else r
                drawRow(c, row, y, to, null, 1f, ink[l] ?: INK, bold)
                y += row.height
            }
        }
    }

    /** The paper's colour behind a line and the colour of its letters. */
    private fun look(bmp: Bitmap, k: Float, l: TextLine): Pair<Int, Int> {
        val x0 = (l.left * k).toInt().coerceIn(0, bmp.width - 1); val x1 = (l.right * k).toInt().coerceIn(x0 + 1, bmp.width)
        val y0 = (l.top * k).toInt().coerceIn(0, bmp.height - 1); val y1 = (l.bottom * k).toInt().coerceIn(y0 + 1, bmp.height)
        val row = IntArray(x1 - x0)
        val seen = HashMap<Int, Int>()
        val stepY = ((y1 - y0) / 24).coerceAtLeast(1); val stepX = (row.size / 400).coerceAtLeast(1)
        val kept = ArrayList<Int>()
        for (y in y0 until y1 step stepY) {
            bmp.getPixels(row, 0, row.size, x0, y, row.size, 1)
            for (x in row.indices step stepX) { val v = row[x]; kept += v; seen.merge(v and 0xF8F8F8, 1, Int::plus) }
        }
        val common = seen.maxByOrNull { it.value }!!.key
        val paper = kept.first { it and 0xF8F8F8 == common }
        fun far(a: Int) = kotlin.math.abs(Color.red(a) - Color.red(paper)) + kotlin.math.abs(Color.green(a) - Color.green(paper)) + kotlin.math.abs(Color.blue(a) - Color.blue(paper))
        // The strongest marks are the middle of the letters; the rest is their soft edge.
        val ink = kept.filter { far(it) > 90 }.sortedByDescending { far(it) }.let { it.take((it.size / 5).coerceAtLeast(1)) }
        if (ink.isEmpty()) return paper to INK
        return paper to Color.rgb(ink.sumOf { Color.red(it) } / ink.size, ink.sumOf { Color.green(it) } / ink.size, ink.sumOf { Color.blue(it) } / ink.size)
    }
}
