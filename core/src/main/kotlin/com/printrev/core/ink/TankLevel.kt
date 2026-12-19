package com.printrev.core.ink

import kotlin.math.max
import kotlin.math.min

/**
 * Finds the ink surface in a photo of a tank window. The caller crops a strip from the tank's upper
 * limit line (top) to its lower limit line (bottom) and averages each row to one RGB colour.
 * Ink is darker and more saturated than the empty, lit part of the tank above it, so the surface is
 * the row that best splits the strip into a pale top and an inky bottom.
 */
object TankLevel {
    /** [rows] top to bottom, each [r, g, b] in 0..1. Returns the fill level, 1 = at the upper line. */
    fun detect(rows: List<FloatArray>): Float {
        val n = rows.size
        if (n < 4) return 0.5f
        val score = FloatArray(n) { i ->
            val (r, g, b) = Triple(rows[i][0], rows[i][1], rows[i][2])
            val hi = max(r, max(g, b)); val lo = min(r, min(g, b))
            val sat = if (hi > 0f) (hi - lo) / hi else 0f
            (1f - (0.299f * r + 0.587f * g + 0.114f * b)) * 0.6f + sat * 0.4f
        }
        val prefix = FloatArray(n + 1).also { for (i in 0 until n) it[i + 1] = it[i] + score[i] }
        var best = 0; var bestGap = Float.NEGATIVE_INFINITY
        // A surface at row i: rows above are empty, rows from i down are ink. i = n means empty, 0 means full.
        for (i in 0..n) {
            val above = if (i > 0) prefix[i] / i else 0f
            val below = if (i < n) (prefix[n] - prefix[i]) / (n - i) else 0f
            val gap = when (i) {
                0 -> below - 0.35f            // completely full: ink must be clearly present
                n -> 0.35f - above            // completely empty: no ink anywhere
                else -> below - above
            }
            if (gap > bestGap) { bestGap = gap; best = i }
        }
        return 1f - best.toFloat() / n
    }
}
