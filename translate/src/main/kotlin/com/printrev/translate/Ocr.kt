package com.printrev.translate

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.FloatBuffer

/** A grey picture: one byte per pixel, 0 = black, 255 = white. */
class Gray(val w: Int, val h: Int, val px: ByteArray) {
    operator fun get(x: Int, y: Int) = px[y * w + x].toInt() and 0xFF
}

data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val w get() = right - left
    val h get() = bottom - top
}

/**
 * Finds text lines on a page photo or scan without a detection network: ink is separated from paper
 * (Otsu threshold), columns are found from wide white gaps, and lines from the rows that carry ink.
 * This suits printed pages, which is what a printer app sees, and costs almost nothing.
 */
object LineFinder {
    fun otsu(g: Gray): Int {
        val hist = IntArray(256)
        for (b in g.px) hist[b.toInt() and 0xFF]++
        val total = g.px.size
        var sum = 0.0
        for (i in 0..255) sum += i * hist[i].toDouble()
        var sumB = 0.0; var wB = 0; var best = 0.0; var t = 128
        for (i in 0..255) {
            wB += hist[i]; if (wB == 0) continue
            val wF = total - wB; if (wF == 0) break
            sumB += i * hist[i].toDouble()
            val mB = sumB / wB; val mF = (sum - sumB) / wF
            val between = wB.toDouble() * wF * (mB - mF) * (mB - mF)
            if (between > best) { best = between; t = i }
        }
        return t
    }

    fun lines(g: Gray): List<Box> {
        val t = otsu(g)
        val ink = BooleanArray(g.w * g.h) { (g.px[it].toInt() and 0xFF) <= t }
        val out = ArrayList<Box>()
        for (col in columns(g, ink)) out += linesIn(g, ink, col)
        return out
    }

    /** Page columns: vertical strips split by white gaps wider than about 4% of the page. */
    private fun columns(g: Gray, ink: BooleanArray): List<Box> {
        val colInk = IntArray(g.w)
        for (y in 0 until g.h) for (x in 0 until g.w) if (ink[y * g.w + x]) colInk[x]++
        val minGap = maxOf(8, g.w / 25)
        val noise = maxOf(1, g.h / 400)
        val out = ArrayList<Box>()
        var start = -1; var white = 0
        for (x in 0..g.w) {
            val has = x < g.w && colInk[x] > noise
            if (has) { if (start < 0) start = x; white = 0 }
            else if (start >= 0) {
                white++
                if (white >= minGap || x == g.w) { out.add(Box(start, 0, x - white + 1, g.h)); start = -1; white = 0 }
            }
        }
        return out.filter { it.w > g.w / 20 }.ifEmpty { listOf(Box(0, 0, g.w, g.h)) }
    }

    private fun linesIn(g: Gray, ink: BooleanArray, col: Box): List<Box> {
        val rowInk = IntArray(g.h)
        for (y in 0 until g.h) { var n = 0; for (x in col.left until col.right) if (ink[y * g.w + x]) n++; rowInk[y] = n }
        val noise = maxOf(1, col.w / 300)
        val raw = ArrayList<IntArray>()
        var start = -1
        for (y in 0..g.h) {
            val has = y < g.h && rowInk[y] > noise
            if (has && start < 0) start = y
            if (!has && start >= 0) { raw.add(intArrayOf(start, y)); start = -1 }
        }
        if (raw.isEmpty()) return emptyList()
        val heights = raw.map { it[1] - it[0] }.sorted()
        val median = heights[heights.size / 2].coerceAtLeast(4)
        // Dots and marks above or below a line (Arabic dots, accents) join the nearest line.
        val merged = ArrayList<IntArray>()
        for (r in raw) {
            val last = merged.lastOrNull()
            if (last != null && (r[1] - r[0] < median / 3 || last[1] - last[0] < median / 3) && r[0] - last[1] < median / 3) {
                last[1] = r[1]
            } else merged.add(r)
        }
        val out = ArrayList<Box>()
        for (r in merged) {
            if (r[1] - r[0] < 5) continue
            var l = col.right; var rgt = col.left
            for (y in r[0] until r[1]) for (x in col.left until col.right) if (ink[y * g.w + x]) { if (x < l) l = x; if (x > rgt) rgt = x }
            if (rgt <= l) continue
            val pad = (r[1] - r[0]) / 6 + 1
            out.add(Box(maxOf(0, l - pad), maxOf(0, r[0] - pad), minOf(g.w, rgt + pad + 1), minOf(g.h, r[1] + pad)))
        }
        // Wide lines with large inner gaps (tables, two items on one line) are split into pieces.
        return out.flatMap { splitWide(g, ink, it) }
    }

    /** Words in a line: pieces split by gaps wider than about a fifth of the line height. */
    fun words(g: Gray, b: Box): List<Box> {
        val t = otsu(g)
        val need = maxOf(3, b.h / 5)
        val out = ArrayList<Box>()
        var start = -1; var white = 0
        for (x in b.left..b.right) {
            var has = false
            if (x < b.right) for (y in b.top until b.bottom) if ((g[x, y]) <= t) { has = true; break }
            if (has) { if (start < 0) start = x; white = 0 }
            else if (start >= 0) {
                white++
                if (white >= need || x == b.right) { out.add(Box(maxOf(b.left, start - 2), b.top, minOf(b.right, x - white + 3), b.bottom)); start = -1; white = 0 }
            }
        }
        return out
    }

    private fun splitWide(g: Gray, ink: BooleanArray, b: Box): List<Box> {
        val gapNeed = b.h * 3
        val out = ArrayList<Box>()
        var segStart = -1; var white = 0
        for (x in b.left..b.right) {
            var has = false
            if (x < b.right) for (y in b.top until b.bottom) if (ink[y * g.w + x]) { has = true; break }
            if (has) { if (segStart < 0) segStart = x; white = 0 }
            else if (segStart >= 0) {
                white++
                if (white >= gapNeed || x == b.right) { out.add(Box(segStart, b.top, x - white + 1, b.bottom)); segStart = -1; white = 0 }
            }
        }
        return out.filter { it.w > 4 }.ifEmpty { listOf(b) }
    }
}

/** Greedy CTC reading of a recogniser's output, and the right-to-left fix for Arabic. */
object Ctc {
    fun decode(probs: FloatArray, steps: Int, classes: Int, dict: List<String>): String {
        val sb = StringBuilder()
        var prev = -1
        for (t in 0 until steps) {
            var best = 0; var bv = Float.NEGATIVE_INFINITY
            val base = t * classes
            for (c in 0 until classes) { val v = probs[base + c]; if (v > bv) { bv = v; best = c } }
            if (best != prev && best != 0) dict.getOrNull(best - 1)?.let { sb.append(it) }
            prev = best
        }
        return sb.toString()
    }

    /**
     * Arabic recognisers read the line left to right, so the letters come out reversed. Reverse the whole
     * line, then turn runs of digits and Latin letters back, since those are written left to right.
     */
    fun fixRtl(s: String): String {
        val r = s.reversed()
        val out = StringBuilder()
        var i = 0
        while (i < r.length) {
            val c = r[i]
            if (c.isLtr()) {
                var j = i
                while (j < r.length && (r[j].isLtr() || (r[j] in ".,:/-%" && j + 1 < r.length && r[j + 1].isLtr()))) j++
                out.append(r.substring(i, j).reversed()); i = j
            } else { out.append(mirror(c)); i++ }
        }
        return out.toString()
    }

    private fun Char.isLtr() = isDigit() || (this in 'a'..'z') || (this in 'A'..'Z')
    private fun mirror(c: Char) = when (c) { '(' -> ')'; ')' -> '('; '[' -> ']'; ']' -> '['; '<' -> '>'; '>' -> '<'; else -> c }
}

/** A PaddleOCR text-line recogniser (PP-OCR "rec" model exported to ONNX) and its character list. */
class LineReader(dir: File, threads: Int = 2, val rtl: Boolean) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session = env.createSession(File(dir, "rec.onnx").path, OrtSession.SessionOptions().apply { setIntraOpNumThreads(threads) })
    private val dict: List<String> = File(dir, "dict.txt").readLines(Charsets.UTF_8).map { it.trimEnd('\r') } + " "
    private val inputName = session.inputNames.first()
    private val height = 48

    /**
     * The Arabic reader skips Western digits, so a line where the Latin reader sees digits is read again
     * word by word, and the words the Arabic reader leaves empty take the Latin reading.
     */
    fun readMixed(g: Gray, b: Box, latin: LineReader?): String {
        val line = read(g, b)
        if (!rtl || latin == null) return line
        val lat = latin.read(g, b)
        if (lat.count { it.isDigit() } <= line.count { it.isDigit() }) return line
        val words = LineFinder.words(g, b).sortedByDescending { it.left }   // right to left = reading order
        if (words.size < 2) return line
        val numbers = words.map { w ->
            val la = latin.read(g, w)
            val digits = la.count { it.isDigit() }
            if (digits > 0 && digits >= la.length / 2) la else null
        }
        // Read each run of words between numbers as its own short line: whole runs read better than single words.
        val joined = ArrayList<String>()
        var i = 0
        while (i < words.size) {
            val n = numbers[i]
            if (n != null) {
                joined += Regex("^([.,:;،]+)(\\d.*)$").find(n)?.let { it.groupValues[2] + it.groupValues[1] } ?: n
                i++; continue
            }
            var j = i
            while (j < words.size && numbers[j] == null) j++
            val run = words.subList(i, j)
            joined += read(g, Box(run.minOf { it.left }, b.top, run.maxOf { it.right }, b.bottom))
            i = j
        }
        return joined.joinToString(" ").replace(Regex(" +"), " ").trim()
    }

    fun read(g: Gray, b: Box): String {
        if (b.w < 2 || b.h < 2) return ""
        val scale = height.toFloat() / b.h
        val w = ((b.w * scale).toInt()).coerceIn(16, 2400)
        val data = FloatArray(3 * height * w)
        for (y in 0 until height) {
            val sy = (b.top + (y + 0.5f) / scale).toInt().coerceIn(0, g.h - 1)
            for (x in 0 until w) {
                val sx = (b.left + (x + 0.5f) / scale).toInt().coerceIn(0, g.w - 1)
                val v = (g[sx, sy] / 255f - 0.5f) / 0.5f
                val i = y * w + x
                data[i] = v; data[height * w + i] = v; data[2 * height * w + i] = v
            }
        }
        OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, 3, height.toLong(), w.toLong())).use { t ->
            session.run(mapOf(inputName to t)).use { res ->
                val out = res.get(0) as OnnxTensor
                val shape = out.info.shape
                val fb = out.floatBuffer
                val arr = FloatArray(fb.remaining()); fb.get(arr)
                val text = Ctc.decode(arr, shape[1].toInt(), shape[2].toInt(), dict).trim()
                return if (rtl) Ctc.fixRtl(text) else text
            }
        }
    }

    override fun close() = session.close()
}
