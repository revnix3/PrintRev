package com.printrev.core.pdf

import java.io.ByteArrayOutputStream
import java.io.OutputStream

/** Pixel size and colour components of a JPEG, read from its SOF header. */
data class JpegInfo(val width: Int, val height: Int, val components: Int)

object Jpeg {
    /** Reads the frame header of a baseline or progressive JPEG; null if [b] is not a JPEG. */
    fun info(b: ByteArray): JpegInfo? {
        if (b.size < 4 || (b[0].toInt() and 0xFF) != 0xFF || (b[1].toInt() and 0xFF) != 0xD8) return null
        var i = 2
        while (i + 3 < b.size) {
            if ((b[i].toInt() and 0xFF) != 0xFF) { i++; continue }
            val marker = b[i + 1].toInt() and 0xFF
            if (marker == 0xFF) { i++; continue }
            if (marker == 0xD8 || marker == 0x01 || marker in 0xD0..0xD7) { i += 2; continue }
            if (marker == 0xD9 || marker == 0xDA) return null
            val len = ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)
            val isSof = marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC
            if (isSof && i + 9 < b.size) {
                val h = ((b[i + 5].toInt() and 0xFF) shl 8) or (b[i + 6].toInt() and 0xFF)
                val w = ((b[i + 7].toInt() and 0xFF) shl 8) or (b[i + 8].toInt() and 0xFF)
                val c = b[i + 9].toInt() and 0xFF
                return JpegInfo(w, h, c)
            }
            i += 2 + len
        }
        return null
    }
}

/** One PDF page that shows a JPEG filling the page. Sizes are in PDF points (1/72 inch). */
class PdfImagePage(val jpeg: ByteArray, val widthPt: Double, val heightPt: Double) {
    companion object {
        /** A page with the image's real size, from its pixel size and resolution. */
        fun atDpi(jpeg: ByteArray, dpi: Int): PdfImagePage {
            val info = Jpeg.info(jpeg) ?: throw IllegalArgumentException("not a JPEG")
            val d = dpi.coerceAtLeast(1).toDouble()
            return PdfImagePage(jpeg, info.width * 72.0 / d, info.height * 72.0 / d)
        }
    }
}

/**
 * Writes a minimal, valid PDF 1.4 whose pages are JPEG images (DCTDecode), so scans are stored without
 * recompression: small files and the scanner's own quality. Readable by every PDF viewer and by Android's
 * PdfRenderer.
 */
object JpegPdfWriter {
    fun write(pages: List<PdfImagePage>, out: OutputStream, title: String = "Scan") {
        require(pages.isNotEmpty()) { "no pages" }
        val w = CountingOutput(out)
        val offsets = mutableListOf<Long>()
        fun obj(n: Int, body: () -> Unit) {
            while (offsets.size < n) offsets += 0L
            offsets[n - 1] = w.count
            w.ascii("$n 0 obj\n"); body(); w.ascii("\nendobj\n")
        }
        w.ascii("%PDF-1.4\n"); w.raw(byteArrayOf('%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()))
        // Objects: 1 catalog, 2 pages, 3 info, then per page: page, image, content.
        val pageIds = pages.indices.map { 4 + it * 3 }
        obj(1) { w.ascii("<< /Type /Catalog /Pages 2 0 R >>") }
        obj(2) { w.ascii("<< /Type /Pages /Count ${pages.size} /Kids [${pageIds.joinToString(" ") { "$it 0 R" }}] >>") }
        obj(3) { w.ascii("<< /Producer (PrintRev) /Title (${escape(title)}) >>") }
        pages.forEachIndexed { idx, p ->
            val pageId = pageIds[idx]; val imgId = pageId + 1; val contentId = pageId + 2
            val info = Jpeg.info(p.jpeg) ?: throw IllegalArgumentException("page ${idx + 1} is not a JPEG")
            val wPt = fmt(p.widthPt); val hPt = fmt(p.heightPt)
            obj(pageId) {
                w.ascii("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $wPt $hPt] /Resources << /XObject << /Im0 $imgId 0 R >> /ProcSet [/PDF /ImageB /ImageC] >> /Contents $contentId 0 R >>")
            }
            val cs = when (info.components) { 1 -> "/DeviceGray"; 4 -> "/DeviceCMYK /Decode [1 0 1 0 1 0 1 0]"; else -> "/DeviceRGB" }
            obj(imgId) {
                w.ascii("<< /Type /XObject /Subtype /Image /Width ${info.width} /Height ${info.height} /ColorSpace $cs /BitsPerComponent 8 /Filter /DCTDecode /Length ${p.jpeg.size} >>\nstream\n")
                w.raw(p.jpeg); w.ascii("\nendstream")
            }
            val content = "q $wPt 0 0 $hPt 0 0 cm /Im0 Do Q".toByteArray(Charsets.US_ASCII)
            obj(contentId) { w.ascii("<< /Length ${content.size} >>\nstream\n"); w.raw(content); w.ascii("\nendstream") }
        }
        val xref = w.count
        w.ascii("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { w.ascii(String.format(java.util.Locale.ROOT, "%010d 00000 n \n", it)) }
        w.ascii("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R /Info 3 0 R >>\nstartxref\n$xref\n%%EOF\n")
        w.flush()
    }

    fun toBytes(pages: List<PdfImagePage>, title: String = "Scan"): ByteArray = ByteArrayOutputStream().also { write(pages, it, title) }.toByteArray()

    private fun fmt(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else "%.2f".format(java.util.Locale.ROOT, v)
    private fun escape(s: String) = s.filter { it.code in 32..126 }.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")

    private class CountingOutput(private val out: OutputStream) {
        var count = 0L; private set
        fun raw(b: ByteArray) { out.write(b); count += b.size }
        fun ascii(s: String) = raw(s.toByteArray(Charsets.ISO_8859_1))
        fun flush() = out.flush()
    }
}
