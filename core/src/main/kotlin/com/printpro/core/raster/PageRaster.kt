package com.printpro.core.raster

/**
 * A rendered sheet side that can be read in horizontal bands, so a whole A4 page at 600 dpi never has
 * to sit in memory twice. Implementations on Android wrap a Bitmap.
 */
interface PageRaster {
    val widthPx: Int
    val heightPx: Int

    /** Writes [rows] rows starting at [y] as packed 8-bit RGB into [out] (size >= rows * width * 3). */
    fun readRgb(y: Int, rows: Int, out: ByteArray)
}

/** A blank (white) side, sent to keep the sheet order in manual duplex. */
class BlankRaster(override val widthPx: Int, override val heightPx: Int) : PageRaster {
    override fun readRgb(y: Int, rows: Int, out: ByteArray) { java.util.Arrays.fill(out, 0, rows * widthPx * 3, 0xFF.toByte()) }
}

/** Simple in-memory raster (tests, small test pages). */
class ArrayRaster(override val widthPx: Int, override val heightPx: Int, val rgb: ByteArray = ByteArray(widthPx * heightPx * 3) { 0xFF.toByte() }) : PageRaster {
    override fun readRgb(y: Int, rows: Int, out: ByteArray) { System.arraycopy(rgb, y * widthPx * 3, out, 0, rows * widthPx * 3) }
    fun set(x: Int, y: Int, r: Int, g: Int, b: Int) { val i = (y * widthPx + x) * 3; rgb[i] = r.toByte(); rgb[i + 1] = g.toByte(); rgb[i + 2] = b.toByte() }
}

/** Rotates a raster by 180° (used for the backs of manual duplex sheets). Reads band by band. */
class Rotated180Raster(private val src: PageRaster) : PageRaster {
    override val widthPx get() = src.widthPx
    override val heightPx get() = src.heightPx
    override fun readRgb(y: Int, rows: Int, out: ByteArray) {
        val w = widthPx
        val row = ByteArray(w * 3)
        for (i in 0 until rows) {
            val srcY = heightPx - 1 - (y + i)
            src.readRgb(srcY, 1, row)
            val base = i * w * 3
            for (x in 0 until w) {
                val s = (w - 1 - x) * 3; val d = base + x * 3
                out[d] = row[s]; out[d + 1] = row[s + 1]; out[d + 2] = row[s + 2]
            }
        }
    }
}
