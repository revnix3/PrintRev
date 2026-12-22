package com.printrev.translate

/** One word as the PDF places it. */
data class PdfWord(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float, val mono: Boolean = false, val bold: Boolean = false)

/** Builds lines out of placed words, and puts the lines of a page in the order people read them. */
object Lines {
    private fun arabic(s: String) = s.count { it.code in 0x600..0x6FF || it.code in 0xFB50..0xFEFC }

    /** Words that share a baseline and stand close together make a line; a wide gap starts another (a table cell, a column). */
    fun build(words: List<PdfWord>, page: Int): List<TextLine> {
        val rows = ArrayList<MutableList<PdfWord>>()
        val gap = wordGutter(words)
        fun side(w: PdfWord) = if (gap == null) 0 else if (w.right <= gap) -1 else if (w.left >= gap) 1 else 0
        for (w in words) {
            if (w.text.isBlank()) continue
            val h = w.bottom - w.top
            val row = rows.asReversed().take(6).firstOrNull { r ->
                val a = r.last()
                side(a) * side(w) >= 0 && kotlin.math.abs(a.bottom - w.bottom) < maxOf(h, a.bottom - a.top) * 0.35f && w.top < a.bottom && w.bottom > a.top
            }
            if (row != null) row += w else rows += mutableListOf(w)
        }
        val out = ArrayList<TextLine>()
        for (row in rows) {
            val sorted = row.sortedBy { it.left }
            var part = ArrayList<PdfWord>()
            fun flush() { if (part.isNotEmpty()) out += line(part, page); part = ArrayList() }
            for (w in sorted) {
                val prev = part.lastOrNull()
                if (prev != null && w.left - part.maxOf { it.right } > (w.bottom - w.top) * 1.7f) flush()
                part += w
            }
            flush()
        }
        return readingOrder(out)
    }

    /** A strip down the middle of the page that almost no word crosses: the space between two columns. */
    private fun wordGutter(words: List<PdfWord>): Float? {
        val ws = words.filter { it.text.isNotBlank() }
        if (ws.size < 60) return null
        val a = ws.minOf { it.left }; val b = ws.maxOf { it.right }
        var best: Float? = null; var bestCross = ws.size
        for (i in 0..60) {
            val x = a + (b - a) * (0.35f + i * 0.005f)
            val cross = ws.count { it.left < x + 3f && it.right > x - 3f }
            if (cross < bestCross) { bestCross = cross; best = x }
        }
        val x = best ?: return null
        val left = ws.count { it.right <= x }; val right = ws.count { it.left >= x }
        return if (bestCross <= ws.size * 0.02f && left > ws.size / 5 && right > ws.size / 5) x else null
    }

    private fun line(ws: List<PdfWord>, page: Int): TextLine {
        val chars = ws.sumOf { it.text.count { c -> c.isLetter() } }
        val rtl = ws.sumOf { arabic(it.text) } * 2 > chars && chars > 0
        // Arabic lines read from the right; Latin words and numbers inside them keep their own order.
        val order = if (!rtl) ws else {
            val r = ArrayList<PdfWord>()
            val run = ArrayList<PdfWord>()
            for (w in ws.asReversed()) {
                if (arabic(w.text) == 0 && w.text.any { it.isLetterOrDigit() }) run.add(0, w)
                else { r += run; run.clear(); r += w }
            }
            r + run
        }
        val total = ws.sumOf { it.text.length }.coerceAtLeast(1)
        return TextLine(order.joinToString(" ") { it.text.trim() }, page, ws.minOf { it.left }, ws.minOf { it.top }, ws.maxOf { it.right }, ws.maxOf { it.bottom },
            mono = ws.filter { it.mono }.sumOf { it.text.length } * 2 > total, bold = ws.filter { it.bold }.sumOf { it.text.length } * 2 > total)
    }

    /**
     * Top to bottom; on a page set in two columns, one column is read to its end before the other
     * (the right one first when the text is Arabic). Full-width lines, such as a title, split the page into parts.
     */
    fun readingOrder(lines: List<TextLine>): List<TextLine> {
        val sorted = lines.sortedWith(compareBy({ it.top }, { it.left }))
        val gutter = gutter(sorted) ?: return sorted
        val rtl = sorted.count { arabic(it.text) > it.text.length / 2 } * 2 > sorted.size
        val out = ArrayList<TextLine>()
        val left = ArrayList<TextLine>(); val right = ArrayList<TextLine>()
        fun flush() { if (rtl) { out += right; out += left } else { out += left; out += right }; left.clear(); right.clear() }
        for (l in sorted) when {
            l.right <= gutter -> left += l
            l.left >= gutter -> right += l
            else -> { flush(); out += l }
        }
        flush()
        return out
    }

    /** The empty strip between two columns of running text, or null. Table cells are too short to count. */
    fun gutter(lines: List<TextLine>): Float? {
        if (lines.size < 10) return null
        val a = lines.minOf { it.left }; val b = lines.maxOf { it.right }
        val w = b - a
        var best: Float? = null; var bestCross = Int.MAX_VALUE
        for (i in 0..20) {
            val x = a + w * (0.4f + i * 0.01f)
            val l = lines.filter { it.right <= x }; val r = lines.filter { it.left >= x }
            val cross = lines.size - l.size - r.size
            fun full(side: List<TextLine>) = side.count { (it.right - it.left) > w * 0.32f && it.text.count { c -> c == ' ' } >= 3 }
            if (full(l) >= 5 && full(r) >= 5 && cross <= lines.size * 0.25f && cross < bestCross) { best = x; bestCross = cross }
        }
        return best
    }
}
