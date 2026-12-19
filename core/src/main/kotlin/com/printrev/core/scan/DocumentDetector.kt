package com.printrev.core.scan

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** A point in image coordinates. The detector works in pixels; [Quad] is usually kept normalised (0..1). */
@Serializable
data class Pt(val x: Double, val y: Double) {
    operator fun minus(o: Pt) = Pt(x - o.x, y - o.y)
    fun dist(o: Pt) = hypot(x - o.x, y - o.y)
}

/** Four corners of a page: top-left, top-right, bottom-right, bottom-left. */
@Serializable
data class Quad(val tl: Pt, val tr: Pt, val br: Pt, val bl: Pt) {
    val points: List<Pt> get() = listOf(tl, tr, br, bl)

    /** Shoelace area (positive whatever the winding). */
    val area: Double get() {
        val p = points
        var s = 0.0
        for (i in 0 until 4) { val a = p[i]; val b = p[(i + 1) % 4]; s += a.x * b.y - b.x * a.y }
        return abs(s) / 2
    }

    /** True when the four corners make a convex shape (no crossed or folded sides). */
    val isConvex: Boolean get() {
        val p = points
        var sign = 0
        for (i in 0 until 4) {
            val a = p[i]; val b = p[(i + 1) % 4]; val c = p[(i + 2) % 4]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            val s = if (cross > 1e-12) 1 else if (cross < -1e-12) -1 else 0
            if (s == 0) return false
            if (sign == 0) sign = s else if (s != sign) return false
        }
        return true
    }

    fun scaled(sx: Double, sy: Double) = Quad(Pt(tl.x * sx, tl.y * sy), Pt(tr.x * sx, tr.y * sy), Pt(br.x * sx, br.y * sy), Pt(bl.x * sx, bl.y * sy))

    /** The same corners put back in tl, tr, br, bl order (after the user drags one past another). */
    fun ordered(): Quad = orderCorners(points)

    /**
     * Pixel size of the straightened page: the longer of each pair of opposite sides, so nothing is
     * squeezed. [w] and [h] are the photo's size when the quad is normalised.
     */
    fun outputSize(w: Int, h: Int): Pair<Int, Int> {
        val q = scaled(w.toDouble(), h.toDouble())
        val ow = max(q.tl.dist(q.tr), q.bl.dist(q.br))
        val oh = max(q.tl.dist(q.bl), q.tr.dist(q.br))
        return ow.toInt().coerceAtLeast(1) to oh.toInt().coerceAtLeast(1)
    }

    companion object {
        /** The whole picture, pulled in by [inset] (fraction of each side). */
        fun full(inset: Double = 0.0) = Quad(Pt(inset, inset), Pt(1 - inset, inset), Pt(1 - inset, 1 - inset), Pt(inset, 1 - inset))

        fun orderCorners(pts: List<Pt>): Quad {
            require(pts.size == 4)
            val tl = pts.minBy { it.x + it.y }
            val br = pts.maxBy { it.x + it.y }
            val rest = pts.filter { it !== tl && it !== br }.let { if (it.size == 2) it else pts - tl - br }
            val tr = rest.maxByOrNull { it.x - it.y } ?: pts.maxBy { it.x - it.y }
            val bl = rest.minByOrNull { it.x - it.y } ?: pts.minBy { it.x - it.y }
            return Quad(tl, tr, br, bl)
        }
    }
}

/**
 * Finds a sheet of paper in a photo, in pure Kotlin so it runs on the JVM tests and keeps the app free
 * of closed libraries (F-Droid). Works on a small grey copy of the photo (long side about 400 px):
 *
 * 1. blur, then split light from dark with Otsu's threshold (paper is lighter than the table);
 * 2. keep the largest light region (the page; text holes inside it don't matter);
 * 3. take the convex hull of its outline and the four hull points that enclose the largest area.
 *
 * Returns null when no confident page is found (too small, the whole frame, or not four-sided); the
 * caller then offers the whole photo with the corners ready to drag.
 */
object DocumentDetector {
    /** [lum] holds one grey value 0..255 per pixel, row by row. The quad comes back normalised (0..1). */
    fun detect(lum: IntArray, w: Int, h: Int): Quad? {
        require(lum.size >= w * h && w > 8 && h > 8)
        val blurred = boxBlur(lum, w, h, max(1, min(w, h) / 160 + 1))
        val (t, separation) = otsu(blurred)
        if (separation < 120.0) return null // flat picture: nothing stands out
        val label = largestRegion(blurred, w, h, t) ?: return null
        val (mask, count) = label
        val total = w * h
        if (count < total * 0.12 || count > total * 0.985) return null
        val outline = outline(mask, w, h)
        val hull = convexHull(outline)
        if (hull.size < 4) return null
        val quad = largestQuad(simplify(hull, 64)) ?: return null
        val hullArea = polygonArea(hull)
        if (hullArea <= 0 || quad.area < hullArea * 0.82) return null // a blob, not a sheet
        if (!quad.isConvex) return null
        return quad.scaled(1.0 / (w - 1), 1.0 / (h - 1)).ordered()
    }

    /** Converts ARGB pixels to grey (BT.601 weights). */
    fun luminance(argb: IntArray): IntArray = IntArray(argb.size) { i ->
        val p = argb[i]
        (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
    }

    // ------------------------------------------------------------ steps

    internal fun boxBlur(src: IntArray, w: Int, h: Int, r: Int): IntArray {
        val tmp = IntArray(w * h)
        val out = IntArray(w * h)
        for (y in 0 until h) {
            var sum = 0
            val row = y * w
            for (x in -r..r) sum += src[row + x.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                tmp[row + x] = sum / (2 * r + 1)
                sum += src[row + (x + r + 1).coerceAtMost(w - 1)] - src[row + (x - r).coerceAtLeast(0)]
            }
        }
        for (x in 0 until w) {
            var sum = 0
            for (y in -r..r) sum += tmp[y.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                out[y * w + x] = sum / (2 * r + 1)
                sum += tmp[(y + r + 1).coerceAtMost(h - 1) * w + x] - tmp[(y - r).coerceAtLeast(0) * w + x]
            }
        }
        return out
    }

    /** Otsu threshold and the between-class variance it reaches (small = little contrast). */
    internal fun otsu(lum: IntArray): Pair<Int, Double> {
        val hist = IntArray(256)
        for (v in lum) hist[v.coerceIn(0, 255)]++
        val total = lum.size.toDouble()
        var sumAll = 0.0
        for (i in 0..255) sumAll += i * hist[i].toDouble()
        var sumB = 0.0; var wB = 0.0
        var best = 0.0; var bestT = 127
        for (t in 0..255) {
            wB += hist[t]
            if (wB == 0.0) continue
            val wF = total - wB
            if (wF == 0.0) break
            sumB += t * hist[t].toDouble()
            val mB = sumB / wB
            val mF = (sumAll - sumB) / wF
            val between = wB * wF * (mB - mF) * (mB - mF) / (total * total)
            if (between > best) { best = between; bestT = t }
        }
        return bestT to best
    }

    /** Largest 4-connected region brighter than [t]: a mask and its pixel count. */
    internal fun largestRegion(lum: IntArray, w: Int, h: Int, t: Int): Pair<BooleanArray, Int>? {
        val labels = IntArray(w * h)
        val queue = IntArray(w * h)
        var next = 0
        var bestLabel = 0; var bestCount = 0
        for (start in 0 until w * h) {
            if (labels[start] != 0 || lum[start] <= t) continue
            next++
            var head = 0; var tail = 0
            queue[tail++] = start; labels[start] = next
            while (head < tail) {
                val p = queue[head++]
                val x = p % w; val y = p / w
                if (x > 0) { val q = p - 1; if (labels[q] == 0 && lum[q] > t) { labels[q] = next; queue[tail++] = q } }
                if (x < w - 1) { val q = p + 1; if (labels[q] == 0 && lum[q] > t) { labels[q] = next; queue[tail++] = q } }
                if (y > 0) { val q = p - w; if (labels[q] == 0 && lum[q] > t) { labels[q] = next; queue[tail++] = q } }
                if (y < h - 1) { val q = p + w; if (labels[q] == 0 && lum[q] > t) { labels[q] = next; queue[tail++] = q } }
            }
            if (tail > bestCount) { bestCount = tail; bestLabel = next }
        }
        if (bestLabel == 0) return null
        return BooleanArray(w * h) { labels[it] == bestLabel } to bestCount
    }

    /** First and last mask pixel of every row and column: enough for the convex hull. */
    internal fun outline(mask: BooleanArray, w: Int, h: Int): List<Pt> {
        val pts = ArrayList<Pt>()
        for (y in 0 until h) {
            var a = -1; var b = -1
            for (x in 0 until w) if (mask[y * w + x]) { if (a < 0) a = x; b = x }
            if (a >= 0) { pts += Pt(a.toDouble(), y.toDouble()); if (b != a) pts += Pt(b.toDouble(), y.toDouble()) }
        }
        for (x in 0 until w) {
            var a = -1; var b = -1
            for (y in 0 until h) if (mask[y * w + x]) { if (a < 0) a = y; b = y }
            if (a >= 0) { pts += Pt(x.toDouble(), a.toDouble()); if (b != a) pts += Pt(x.toDouble(), b.toDouble()) }
        }
        return pts
    }

    /** Andrew's monotone chain; counter-clockwise in screen terms is irrelevant here, only the order. */
    internal fun convexHull(points: List<Pt>): List<Pt> {
        val p = points.distinct().sortedWith(compareBy({ it.x }, { it.y }))
        if (p.size < 3) return p
        fun cross(o: Pt, a: Pt, b: Pt) = (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
        val lower = ArrayList<Pt>()
        for (pt in p) { while (lower.size >= 2 && cross(lower[lower.size - 2], lower.last(), pt) <= 0) lower.removeAt(lower.size - 1); lower += pt }
        val upper = ArrayList<Pt>()
        for (pt in p.asReversed()) { while (upper.size >= 2 && cross(upper[upper.size - 2], upper.last(), pt) <= 0) upper.removeAt(upper.size - 1); upper += pt }
        lower.removeAt(lower.size - 1); upper.removeAt(upper.size - 1)
        return lower + upper
    }

    /** Keeps at most [max] hull points, evenly spread, so the quad search stays quick. */
    internal fun simplify(hull: List<Pt>, max: Int): List<Pt> =
        if (hull.size <= max) hull else List(max) { hull[it * hull.size / max] }

    private fun tri(a: Pt, b: Pt, c: Pt) = abs((b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)) / 2

    /** The four hull points (in hull order) that enclose the largest area. */
    internal fun largestQuad(hull: List<Pt>): Quad? {
        val n = hull.size
        if (n < 4) return null
        var best = -1.0
        var pick: List<Pt>? = null
        for (i in 0 until n) for (j in i + 2 until n) {
            // Best point on each side of the diagonal i-j.
            var bestK = -1.0; var k = -1
            for (m in i + 1 until j) { val a = tri(hull[i], hull[m], hull[j]); if (a > bestK) { bestK = a; k = m } }
            var bestL = -1.0; var l = -1
            for (m in j + 1 until n + i) { val mm = m % n; val a = tri(hull[i], hull[j], hull[mm]); if (a > bestL) { bestL = a; l = mm } }
            if (k < 0 || l < 0) continue
            if (bestK + bestL > best) { best = bestK + bestL; pick = listOf(hull[i], hull[k], hull[j], hull[l]) }
        }
        return pick?.let { Quad.orderCorners(it) }
    }

    internal fun polygonArea(p: List<Pt>): Double {
        var s = 0.0
        for (i in p.indices) { val a = p[i]; val b = p[(i + 1) % p.size]; s += a.x * b.y - b.x * a.y }
        return abs(s) / 2
    }
}
