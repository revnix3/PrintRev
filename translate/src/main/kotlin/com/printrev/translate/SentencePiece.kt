package com.printrev.translate

import java.text.Normalizer

/**
 * A small SentencePiece reader and unigram tokenizer, enough for the Marian (OPUS-MT) models.
 *
 * It reads the `.spm` protobuf file directly (no protobuf library), keeps the pieces with their scores,
 * and splits text with the Viterbi best path, which is what the C++ library does for unigram models.
 */
class SentencePiece private constructor(
    private val pieces: List<String>,
    private val scores: FloatArray,
    private val types: IntArray,
    private val addDummyPrefix: Boolean,
) {
    private val index = HashMap<String, Int>(pieces.size * 2)
    private val maxLen: Int
    private val unkScore: Float

    init {
        var longest = 1
        var lowest = 0f
        for (i in pieces.indices) {
            val t = types[i]
            if (t == TYPE_NORMAL || t == TYPE_USER) {
                index.putIfAbsent(pieces[i], i)
                if (pieces[i].length > longest) longest = pieces[i].length
                if (scores[i] < lowest) lowest = scores[i]
            }
        }
        maxLen = longest
        unkScore = lowest - 10f
    }

    val size: Int get() = pieces.size

    /** Text to pieces, such as "▁Hello", "▁world", ".". */
    fun encode(text: String): List<String> {
        val norm = normalize(text)
        if (norm.isEmpty()) return emptyList()
        val n = norm.length
        val best = FloatArray(n + 1) { Float.NEGATIVE_INFINITY }
        val from = IntArray(n + 1) { -1 }
        best[0] = 0f
        for (end in 1..n) {
            val startMin = maxOf(0, end - maxLen)
            for (start in end - 1 downTo startMin) {
                if (best[start] == Float.NEGATIVE_INFINITY) continue
                val id = index[norm.substring(start, end)] ?: continue
                val s = best[start] + scores[id]
                if (s > best[end]) { best[end] = s; from[end] = start }
            }
            // One unknown character is always possible, so the lattice never breaks.
            if (best[end - 1] != Float.NEGATIVE_INFINITY) {
                val s = best[end - 1] + unkScore
                if (s > best[end]) { best[end] = s; from[end] = end - 1 }
            }
        }
        val out = ArrayList<String>()
        var end = n
        while (end > 0) {
            val start = from[end]
            out.add(norm.substring(start, end))
            end = start
        }
        out.reverse()
        // Join neighbouring unknown characters into one piece, as SentencePiece does.
        val merged = ArrayList<String>(out.size)
        for (p in out) {
            if (merged.isNotEmpty() && !index.containsKey(p) && !index.containsKey(merged.last())) {
                merged[merged.size - 1] = merged.last() + p
            } else merged.add(p)
        }
        return merged
    }

    private fun normalize(text: String): String {
        // nmt_nfkc in short: NFKC, control characters out, runs of spaces become one.
        val nf = Normalizer.normalize(text, Normalizer.Form.NFKC)
        val sb = StringBuilder(nf.length + 1)
        var space = true
        for (c in nf) {
            val ws = c.isWhitespace() || c == '\u00A0'
            if (ws) {
                if (!space) { sb.append(SPACE); space = true }
            } else if (!Character.isISOControl(c) && c != '\u200B') {
                if (sb.isEmpty() && addDummyPrefix) sb.append(SPACE)
                sb.append(c); space = false
            }
        }
        while (sb.isNotEmpty() && sb.last() == SPACE) sb.setLength(sb.length - 1)
        return sb.toString()
    }

    companion object {
        const val SPACE = '\u2581'
        private const val TYPE_NORMAL = 1
        private const val TYPE_USER = 4

        fun load(bytes: ByteArray): SentencePiece {
            val pieces = ArrayList<String>()
            val scores = ArrayList<Float>()
            val types = ArrayList<Int>()
            var dummyPrefix = true
            val r = ProtoReader(bytes, 0, bytes.size)
            while (r.hasMore()) {
                val (field, wire) = r.tag()
                when {
                    field == 1 && wire == 2 -> {
                        val sub = r.sub()
                        var piece = ""; var score = 0f; var type = TYPE_NORMAL
                        while (sub.hasMore()) {
                            val (f, w) = sub.tag()
                            when {
                                f == 1 && w == 2 -> piece = sub.string()
                                f == 2 && w == 5 -> score = sub.float()
                                f == 3 && w == 0 -> type = sub.varint().toInt()
                                else -> sub.skip(w)
                            }
                        }
                        pieces.add(piece); scores.add(score); types.add(type)
                    }
                    field == 3 && wire == 2 -> {
                        val sub = r.sub()
                        while (sub.hasMore()) {
                            val (f, w) = sub.tag()
                            if (f == 3 && w == 0) dummyPrefix = sub.varint() != 0L else sub.skip(w)
                        }
                    }
                    else -> r.skip(wire)
                }
            }
            require(pieces.isNotEmpty()) { "not a SentencePiece model" }
            return SentencePiece(pieces, scores.toFloatArray(), types.toIntArray(), dummyPrefix)
        }
    }
}

/** Just enough protobuf wire-format reading for the files above. */
internal class ProtoReader(private val b: ByteArray, private var pos: Int, private val end: Int) {
    fun hasMore() = pos < end
    fun tag(): Pair<Int, Int> { val t = varint().toInt(); return (t ushr 3) to (t and 7) }
    fun varint(): Long {
        var shift = 0; var result = 0L
        while (true) {
            val x = b[pos++].toInt() and 0xFF
            result = result or ((x and 0x7F).toLong() shl shift)
            if (x < 0x80) return result
            shift += 7
        }
    }
    fun float(): Float {
        val v = (b[pos].toInt() and 0xFF) or ((b[pos + 1].toInt() and 0xFF) shl 8) or
            ((b[pos + 2].toInt() and 0xFF) shl 16) or ((b[pos + 3].toInt() and 0xFF) shl 24)
        pos += 4
        return Float.fromBits(v)
    }
    fun bytesLen(): Int = varint().toInt()
    fun string(): String { val n = bytesLen(); val s = String(b, pos, n, Charsets.UTF_8); pos += n; return s }
    fun sub(): ProtoReader { val n = bytesLen(); val r = ProtoReader(b, pos, pos + n); pos += n; return r }
    fun skip(wire: Int) {
        when (wire) {
            0 -> varint()
            1 -> pos += 8
            2 -> { val n = bytesLen(); pos += n }
            5 -> pos += 4
            else -> error("bad wire type $wire")
        }
    }
}
