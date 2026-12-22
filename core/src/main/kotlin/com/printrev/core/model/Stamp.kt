package com.printrev.core.model

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Where a watermark sits: one of nine places on the page, or repeated over all of it. */
@Serializable
enum class StampSpot(val h: Int, val v: Int) {
    TOP_LEFT(-1, -1), TOP(0, -1), TOP_RIGHT(1, -1),
    LEFT(-1, 0), CENTER(0, 0), RIGHT(1, 0),
    BOTTOM_LEFT(-1, 1), BOTTOM(0, 1), BOTTOM_RIGHT(1, 1),
    TILED(0, 0),
}

/** A watermark: words or a picture, and how it lies on the page. Lengths are in millimetres. */
@Serializable
data class Stamp(
    val text: String = "",
    /** A file:// picture kept by the app; used instead of [text] when set. */
    val imageUri: String? = null,
    val spot: StampSpot = StampSpot.CENTER,
    /** Width of the watermark as a share of the page width, 0.05..1.2 (each copy, when tiled). */
    val size: Float = 0.6f,
    /** Degrees, counter-clockwise. */
    val angle: Float = 35f,
    val opacity: Float = 0.2f,
    val color: Int = 0xFF787878.toInt(),
    /** Name of one of the app's text fonts. */
    val font: String = "SANS",
    val bold: Boolean = true,
    /** Distance kept from the page edges by the eight outer places. */
    val marginMm: Float = 12f,
    /** Moves it from its place (right and down are positive). */
    val offsetXmm: Float = 0f,
    val offsetYmm: Float = 0f,
    /** Gap between copies when tiled, as a share of the watermark's width. */
    val gap: Float = 0.4f,
    /** Drawn under the page's own text instead of over it (PDF files only; a scan would hide it). */
    val behind: Boolean = false,
    /** Pages it goes on, such as "1, 3-5"; empty = all. Used for files, not for a print job. */
    val pages: String = "",
) {
    val isEmpty: Boolean get() = text.isBlank() && imageUri == null

    /**
     * Centres of every copy, in mm from the top left of a [pageW] x [pageH] page, for a watermark whose
     * height is [aspect] times its width.
     */
    fun places(pageW: Double, pageH: Double, aspect: Double): List<Pair<Double, Double>> {
        val w = pageW * size; val h = w * aspect
        val a = Math.toRadians(angle.toDouble())
        // The box the turned watermark fills, so an outer place keeps its margin at any angle.
        val boxW = abs(w * cos(a)) + abs(h * sin(a)); val boxH = abs(w * sin(a)) + abs(h * cos(a))
        if (spot != StampSpot.TILED) {
            val x = pageW / 2 + spot.h * ((pageW - boxW) / 2 - marginMm)
            val y = pageH / 2 + spot.v * ((pageH - boxH) / 2 - marginMm)
            return listOf(x + offsetXmm to y + offsetYmm)
        }
        val stepX = w * (1 + gap); val stepY = maxOf(h * 2.2, h + w * gap)
        val reach = hypot(pageW, pageH) / 2
        val out = ArrayList<Pair<Double, Double>>()
        val rows = (reach / stepY).toInt() + 1; val cols = (reach / stepX).toInt() + 2
        for (r in -rows..rows) for (c in -cols..cols) {
            // Every other row starts half a step in, like bricks.
            val gx = (c + if (r % 2 == 0) 0.0 else 0.5) * stepX; val gy = r * stepY
            val x = pageW / 2 + gx * cos(a) + gy * sin(a) + offsetXmm
            val y = pageH / 2 - gx * sin(a) + gy * cos(a) + offsetYmm
            if (x > -boxW / 2 && x < pageW + boxW / 2 && y > -boxH / 2 && y < pageH + boxH / 2) out += x to y
            if (out.size >= MAX_COPIES) return out
        }
        return out
    }

    companion object { const val MAX_COPIES = 600 }
}
