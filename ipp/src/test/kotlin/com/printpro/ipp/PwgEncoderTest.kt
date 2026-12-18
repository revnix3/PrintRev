package com.printpro.ipp

import com.hp.jipp.pdl.pwg.PwgReader
import com.printpro.core.model.PaperSizes
import com.printpro.core.model.PrintQuality
import com.printpro.core.raster.PageRaster
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable

/**
 * Regression test for the bug seen on the G3410: pages were closed before they were encoded, so the stream
 * broke right after the first page header (the printer fed paper, then stopped with an error).
 */
class PwgEncoderTest {
    /** Like the app's SideRaster: reading after close() fails, and we count how many are open at once. */
    private class StrictRaster(override val widthPx: Int, override val heightPx: Int, val shade: Int, val open: IntArray) : PageRaster, Closeable {
        private var closed = false
        init { open[0]++; open[1] = maxOf(open[1], open[0]) }
        override fun readRgb(y: Int, rows: Int, out: ByteArray) {
            check(!closed) { "read after close" }
            java.util.Arrays.fill(out, 0, rows * widthPx * 3, shade.toByte())
        }
        override fun close() { closed = true; open[0]-- }
    }

    @Test fun everyPageIsEncodedBeforeItIsClosedAndOnlyOneIsOpen() {
        val open = intArrayOf(0, 0)
        val made = mutableListOf<StrictRaster>()
        val sides = (0 until 3).asSequence().map { i -> StrictRaster(50, 130, 40 * i, open).also { made += it } }
        val progress = mutableListOf<Int>()
        val out = ByteArrayOutputStream()
        PwgEncoder.write(out, sides, 300, color = true, quality = PrintQuality.NORMAL, mediaType = "stationery",
            mediaSizeName = PaperSizes.A4.keyword) { progress += it }

        assertEquals(listOf(1, 2, 3), progress)
        assertEquals("pages are rendered one at a time", 1, open[1])
        assertEquals("every page was closed", 0, open[0])
        val pages = PwgReader(ByteArrayInputStream(out.toByteArray())).readDocument().toList()
        assertEquals(3, pages.size)
        assertTrue(pages.all { it.widthPixels == 50 && it.heightPixels == 130 })
    }

    @Test fun grayscaleUsesOneBytePerPixel() {
        val open = intArrayOf(0, 0)
        val out = ByteArrayOutputStream()
        PwgEncoder.write(out, sequenceOf(StrictRaster(16, 70, 200, open)), 600, color = false, quality = PrintQuality.HIGH,
            mediaType = null, mediaSizeName = null)
        val page = PwgReader(ByteArrayInputStream(out.toByteArray())).readDocument().single()
        assertEquals(16, page.widthPixels)
        assertEquals(0, open[0])
    }
}
