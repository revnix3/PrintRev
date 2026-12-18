package com.printrev.core

import com.printrev.core.pdf.Jpeg
import com.printrev.core.pdf.JpegPdfWriter
import com.printrev.core.pdf.PdfImagePage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class JpegPdfTest {
    private fun jpeg(w: Int, h: Int, gray: Boolean = false): ByteArray {
        val img = BufferedImage(w, h, if (gray) BufferedImage.TYPE_BYTE_GRAY else BufferedImage.TYPE_INT_RGB)
        return ByteArrayOutputStream().also { ImageIO.write(img, "jpg", it) }.toByteArray()
    }

    @Test fun readsJpegSizeAndComponents() {
        assertEquals(Jpeg.info(jpeg(2480, 35)), com.printrev.core.pdf.JpegInfo(2480, 35, 3))
        assertEquals(1, Jpeg.info(jpeg(10, 10, gray = true))!!.components)
        assertNull(Jpeg.info("not a jpeg".toByteArray()))
    }

    @Test fun a4At300DpiBecomesAnA4Page() {
        val p = PdfImagePage.atDpi(jpeg(2480, 3508), 300)
        assertEquals(595.2, p.widthPt, 0.5)
        assertEquals(841.9, p.heightPt, 0.5)
    }

    @Test fun xrefOffsetsPointAtTheirObjects() {
        val pdf = JpegPdfWriter.toBytes(listOf(PdfImagePage.atDpi(jpeg(300, 400), 150), PdfImagePage.atDpi(jpeg(200, 100, gray = true), 100)), "Test")
        val text = String(pdf, Charsets.ISO_8859_1)
        assertTrue(text.startsWith("%PDF-1.4"))
        assertTrue(text.trimEnd().endsWith("%%EOF"))
        assertTrue(text.contains("/Count 2"))
        assertTrue(text.contains("/ColorSpace /DeviceGray"))
        val startxref = text.substringAfterLast("startxref\n").substringBefore("\n").trim().toInt()
        assertTrue(text.startsWith("xref", startxref))
        val entries = text.substring(startxref).lines().drop(3).takeWhile { it.endsWith(" n ") }
        assertEquals(9, entries.size)
        entries.forEachIndexed { i, e ->
            val off = e.substring(0, 10).toInt()
            assertTrue("object ${i + 1} at $off", text.startsWith("${i + 1} 0 obj", off))
        }
    }
}
