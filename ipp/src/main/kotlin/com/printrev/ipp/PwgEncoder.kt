package com.printrev.ipp

import com.hp.jipp.model.PrintQuality as JQuality
import com.hp.jipp.pdl.ColorSpace
import com.hp.jipp.pdl.OutputSettings
import com.hp.jipp.pdl.RenderableDocument
import com.hp.jipp.pdl.RenderablePage
import com.hp.jipp.pdl.pwg.PwgSettings
import com.hp.jipp.pdl.pwg.PwgWriter
import com.printrev.core.model.PrintQuality
import com.printrev.core.raster.PageRaster
import java.io.ByteArrayInputStream
import java.io.OutputStream

/** Encodes rendered sides as PWG Raster (PWG 5102.4) using HP's jipp-pdl writer, band by band. */
object PwgEncoder {

    private class RasterPage(private val src: PageRaster) : RenderablePage(src.widthPx, src.heightPx) {
        private var buf = ByteArray(0)
        override fun render(yOffset: Int, swathHeight: Int, colorSpace: ColorSpace, byteArray: ByteArray) {
            val need = swathHeight * src.widthPx * 3
            if (buf.size < need) buf = ByteArray(need)
            src.readRgb(yOffset, swathHeight, buf)
            when (colorSpace) {
                ColorSpace.Rgb -> System.arraycopy(buf, 0, byteArray, 0, need)
                ColorSpace.Grayscale -> {
                    var o = 0; var i = 0
                    val n = swathHeight * src.widthPx
                    while (o < n) {
                        val r = buf[i].toInt() and 0xFF; val g = buf[i + 1].toInt() and 0xFF; val b = buf[i + 2].toInt() and 0xFF
                        byteArray[o] = ((r * 54 + g * 183 + b * 19) shr 8).toByte()
                        o++; i += 3
                    }
                }
                ColorSpace.Rgba -> {
                    var o = 0; var i = 0
                    val n = swathHeight * src.widthPx
                    repeat(n) {
                        byteArray[o] = buf[i]; byteArray[o + 1] = buf[i + 1]; byteArray[o + 2] = buf[i + 2]; byteArray[o + 3] = 0xFF.toByte()
                        o += 4; i += 3
                    }
                }
            }
        }
    }

    /**
     * Writes [sides] to [out] as PWG Raster, strictly one page at a time: header, then every row of that
     * page, then the page is closed and the next one is rendered. (jipp's own PwgWriter builds the whole page
     * list first, which renders or releases pages before they are encoded; that broke the stream after the
     * first header, so the printer fed paper and then stopped.) [onPageWritten] gets the count of pages sent.
     */
    fun write(
        out: OutputStream,
        sides: Sequence<PageRaster>,
        dpi: Int,
        color: Boolean,
        quality: PrintQuality,
        mediaType: String?,
        mediaSizeName: String?,
        onPageWritten: (Int) -> Unit = {},
    ) {
        val jq = when (quality) { PrintQuality.DRAFT -> JQuality.draft; PrintQuality.NORMAL -> JQuality.normal; PrintQuality.HIGH -> JQuality.high }
        val cs = if (color) ColorSpace.Rgb else ColorSpace.Grayscale
        val settings = PwgSettings(output = OutputSettings(colorSpace = cs, quality = jq))
        // buildHeader only reads the resolution from the document.
        val doc = object : RenderableDocument() {
            override val dpi: Int = dpi
            override fun iterator(): Iterator<RenderablePage> = emptyList<RenderablePage>().iterator()
        }
        out.write(PwgWriter.MAGIC_NUMBER)
        var count = 0
        var buf = ByteArray(0)
        for (raster in sides) {
            try {
                val page = RasterPage(raster)
                val base = settings.buildHeader(doc, page, count)
                val header = base.copy(mediaType = mediaType ?: base.mediaType, pageSizeName = mediaSizeName ?: base.pageSizeName)
                header.write(out)
                var y = 0
                while (y < page.heightPixels) {
                    val h = minOf(SWATH_ROWS, page.heightPixels - y)
                    val size = page.renderSize(h, cs)
                    if (buf.size != size) buf = ByteArray(size)
                    page.render(y, h, cs, buf)
                    header.packBits.encode(ByteArrayInputStream(buf, 0, size), out)
                    y += h
                }
            } finally {
                (raster as? java.io.Closeable)?.close()
            }
            count++
            out.flush()
            onPageWritten(count)
        }
        out.flush()
    }

    private const val SWATH_ROWS = 64
}
