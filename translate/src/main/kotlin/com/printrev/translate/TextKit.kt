package com.printrev.translate

/** A line of text found on a page, with where it sits (in page units, top-down). */
data class TextLine(val text: String, val page: Int, val left: Float, val top: Float, val right: Float, val bottom: Float,
                    val mono: Boolean = false, val bold: Boolean = false) {
    val height get() = bottom - top
}

/** A paragraph to translate: its lines joined, or one equation/number line kept as it is. */
data class Block(val page: Int, val text: String, val keep: Boolean, val lines: List<TextLine> = emptyList())

/** Language guess from the script first, then from common short words for languages that share Latin letters. */
object LangDetect {
    private val stop = mapOf(
        "en" to setOf("the", "and", "of", "to", "is", "in", "that", "for", "with", "this", "are", "on", "you", "it", "be", "as", "was", "have", "not", "by"),
        "fr" to setOf("le", "la", "les", "et", "des", "est", "une", "dans", "pour", "que", "qui", "pas", "sur", "du", "au", "avec", "vous", "nous", "ce", "il"),
        "de" to setOf("der", "die", "und", "das", "ist", "nicht", "ein", "eine", "zu", "mit", "den", "von", "sie", "es", "auf", "für", "ich", "auch", "dem", "sich"),
        "es" to setOf("el", "la", "los", "las", "y", "de", "que", "en", "es", "un", "una", "por", "con", "para", "del", "se", "no", "su", "como", "más"),
        "it" to setOf("il", "di", "che", "e", "la", "per", "un", "una", "non", "con", "sono", "del", "della", "gli", "le", "si", "è", "da", "nel", "come"),
        "tr" to setOf("ve", "bir", "bu", "için", "ile", "da", "de", "çok", "ne", "olarak", "daha", "gibi", "değil", "var", "ben", "sen", "mı", "mi", "ama", "olan"),
    )

    fun detect(text: String): String {
        var arabic = 0; var latin = 0; var cyr = 0; var cjk = 0
        for (c in text) {
            when (Character.UnicodeBlock.of(c)) {
                Character.UnicodeBlock.ARABIC, Character.UnicodeBlock.ARABIC_SUPPLEMENT,
                Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_A, Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_B -> arabic++
                Character.UnicodeBlock.CYRILLIC -> cyr++
                Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS, Character.UnicodeBlock.HIRAGANA, Character.UnicodeBlock.KATAKANA -> cjk++
                else -> if (c.isLetter()) latin++
            }
        }
        val top = maxOf(arabic, latin, cyr, cjk)
        if (top == 0) return "und"
        if (top == arabic) return "ar"
        if (top == cyr) return "ru"
        if (top == cjk) return "zh"
        val words = text.lowercase().split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
        var best = "en"; var bestScore = 0
        for ((lang, set) in stop) {
            val s = words.count { it in set }
            if (s > bestScore) { best = lang; bestScore = s }
        }
        return best
    }
}

object TextKit {
    private val mathChars = "=+±×÷∑∏∫√∞≈≠≤≥<>^∂∆∇πθλμσαβγδΩ→⇒∈∉⊂∪∩∀∃′″".toSet()

    /** True for an equation, a formula, or a line of numbers: these are printed as they are, never translated. */
    fun isMath(line: String): Boolean {
        val t = line.trim()
        if (t.isEmpty()) return true
        val letters = t.count { it.isLetter() }
        if (letters == 0) return true
        val words = Regex("\\p{L}{3,}").findAll(t).count()
        val maths = t.count { it in mathChars }
        if (maths == 0) return false
        // "E = mc²" or "f(x) = 2x + 1": symbols and short names, almost no words.
        return words <= 1 || (maths >= 2 && words <= 3 && maths * 2 >= words)
    }

    /** What of a line may be translated: all of it, only its comment when it is code, or nothing (null). */
    private fun translatable(l: TextLine, mono: Boolean): TextLine? {
        val at = Code.commentAt(l.text)
        val lead = l.text.length - l.text.trimStart().length
        if (at > 0 && (at > lead + 3 || Code.isCode(l.text.substring(0, at), true) || l.text.trimStart().first() in "%/#")) {
            // The comment starts part of the way along the line; code fonts have equal letters, so its place is simple.
            val from = l.left + (l.right - l.left) * at / l.text.length
            return l.copy(text = l.text.substring(at), left = from)
        }
        return if (Code.isCode(l.text, mono && l.mono) || isMath(l.text)) null else l
    }

    /** Splits a paragraph into sentences, keeping each sentence's own end mark. */
    fun sentences(text: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            sb.append(c)
            val end = c == '.' || c == '!' || c == '?' || c == '؟' || c == '۔' || c == '。'
            if (end) {
                // "Dr." or "3.5" are not ends; a space and a new word after the mark are.
                val next = text.getOrNull(i + 1)
                val prevWord = sb.toString().trimEnd('.').takeLastWhile { it.isLetter() }
                val abbrev = c == '.' && (prevWord.length in 1..2 && prevWord.first().isUpperCase() || text.getOrNull(i + 1)?.isDigit() == true)
                if ((next == null || next.isWhitespace()) && !abbrev) {
                    out.add(sb.toString().trim()); sb.setLength(0)
                }
            }
            i++
        }
        if (sb.isNotBlank()) out.add(sb.toString().trim())
        // Very long "sentences" (lists without full stops) are cut at semicolons or commas near 300 characters.
        return out.flatMap { s -> if (s.length <= 400) listOf(s) else s.chunkedAt(300) }
    }

    private fun String.chunkedAt(size: Int): List<String> {
        val parts = ArrayList<String>()
        var rest = this
        while (rest.length > size + 100) {
            val cut = listOf(rest.lastIndexOf(';', size), rest.lastIndexOf('؛', size), rest.lastIndexOf(',', size), rest.lastIndexOf('،', size), rest.lastIndexOf(' ', size))
                .firstOrNull { it > size / 3 } ?: size
            parts.add(rest.substring(0, cut + 1).trim()); rest = rest.substring(cut + 1)
        }
        if (rest.isNotBlank()) parts.add(rest.trim())
        return parts
    }

    /**
     * Pours words into lines of the given [room], in order. [wide] are the words' widths and [space] the gap
     * between two words, all in one unit. Returns how many words each line takes, or null when they do not fit.
     */
    fun pour(wide: FloatArray, space: Float, room: FloatArray): IntArray? {
        val out = IntArray(room.size)
        var w = 0
        for (l in room.indices) {
            var used = 0f
            while (w < wide.size) {
                val next = if (out[l] == 0) wide[w] else used + space + wide[w]
                if (next > room[l] * 1.0001f) break
                used = next; out[l]++; w++
            }
        }
        return if (w == wide.size) out else null
    }

    /** How a paragraph's translation sits on its lines: letter size and words per line. */
    class Fit(val size: Float, val counts: IntArray)

    /**
     * The biggest letters, from [max] down to [min], with which the words fill the original's lines, each line
     * getting its share so that every line of the original has its translation. Word widths are for size 1.
     */
    fun fit(wide: FloatArray, space: Float, room: FloatArray, max: Float, min: Float): Fit? {
        var size = max
        while (size >= min) {
            if (pour(wide, space, FloatArray(room.size) { room[it] / size }) != null) {
                // Short text would crowd the first lines and leave the rest bare: narrow all lines alike until it just fits.
                var lo = 0.2f; var hi = 1f
                repeat(12) {
                    val mid = (lo + hi) / 2
                    if (pour(wide, space, FloatArray(room.size) { room[it] / size * mid }) != null) hi = mid else lo = mid
                }
                return Fit(size, pour(wide, space, FloatArray(room.size) { room[it] / size * hi })!!)
            }
            size *= 0.97f
        }
        return null
    }

    /**
     * Groups lines into paragraphs: a paragraph breaks at a bigger gap, a short last line, an indent,
     * or a line that is an equation. Hyphenated line ends are joined back ("prin-" + "ter" = "printer").
     */
    fun paragraphs(lines: List<TextLine>): List<Block> {
        val out = ArrayList<Block>()
        var cur = ArrayList<TextLine>()
        fun flush() {
            if (cur.isEmpty()) return
            val sb = StringBuilder()
            for (l in cur) {
                val t = l.text.trim()
                if (sb.endsWith("-") && t.firstOrNull()?.isLowerCase() == true) sb.setLength(sb.length - 1)
                else if (sb.isNotEmpty()) sb.append(' ')
                sb.append(t)
            }
            out.add(Block(cur.first().page, sb.toString(), false, cur.toList()))
            cur = ArrayList()
        }
        val heights = lines.map { it.height }.filter { it > 0 }.sorted()
        val lineH = heights.getOrNull(heights.size / 2) ?: 10f
        val width = (lines.maxOfOrNull { it.right } ?: 0f) - (lines.minOfOrNull { it.left } ?: 0f)
        // The usual space between two lines of one paragraph, from the page itself.
        val gaps = lines.zipWithNext().filter { (a, b) -> a.page == b.page && b.top > a.top }.map { (a, b) -> b.top - a.bottom }.sorted()
        val usualGap = gaps.getOrNull(gaps.size / 3)?.coerceAtLeast(0f) ?: (lineH * 0.2f)
        val item = Regex("^\\s*(\\d{1,3}[.)\\-]|[•▪●◦\\-–*]|[a-zA-Z][.)]|[٠-٩]{1,3}[.)\\-])\\s")
        // A file typed all in one typewriter font says nothing about code.
        val monoMeans = lines.count { it.mono } < lines.size * 0.85f
        for ((i, l) in lines.withIndex()) {
            if (l.text.isBlank()) { flush(); continue }
            val part = translatable(l, monoMeans)
            if (part == null) { flush(); out.add(Block(l.page, l.text.trim(), true, listOf(l))); continue }
            if (part !== l) { flush(); out.add(Block(l.page, part.text.trim(), false, listOf(part))); continue }
            val prev = cur.lastOrNull()
            if (prev != null) {
                val gap = l.top - prev.bottom
                val newPage = l.page != prev.page
                val bigGap = gap > maxOf(usualGap * 2.2f + 1f, lineH * 0.45f)
                val widest = maxOf(l.right - l.left, cur.maxOf { it.right - it.left })
                val prevShort = (prev.right - prev.left) < widest * 0.8f && prev.text.trimEnd().lastOrNull()?.let { it in ".:!?؟" } == true
                val heading = kotlin.math.abs(l.height - prev.height) > lineH * 0.25f || (l.bold != prev.bold && (l.right - l.left < width * 0.7f || prev.right - prev.left < width * 0.7f))
                // Cells of a table or columns side by side share a height: they are separate texts.
                val beside = l.top < prev.bottom - 0.5f * lineH
                val listItem = item.containsMatchIn(l.text)
                val indent = kotlin.math.abs(l.left - prev.left) > lineH * 1.5f && kotlin.math.abs(l.right - prev.right) > lineH * 1.5f
                if (newPage || bigGap || prevShort || heading || listItem || indent || beside) flush()
            }
            cur.add(l)
            if (i == lines.lastIndex) flush()
        }
        flush()
        return out
    }
}
