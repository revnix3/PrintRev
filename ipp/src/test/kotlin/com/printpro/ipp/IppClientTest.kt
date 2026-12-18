package com.printpro.ipp

import com.hp.jipp.encoding.AttributeGroup.Companion.groupOf
import com.hp.jipp.encoding.IppInputStream
import com.hp.jipp.encoding.IppPacket
import com.hp.jipp.encoding.Tag
import com.hp.jipp.model.MediaCol
import com.hp.jipp.model.Operation
import com.hp.jipp.model.Status
import com.hp.jipp.model.Types
import com.hp.jipp.pdl.pwg.PwgReader
import com.printpro.core.model.ColorMode
import com.printpro.core.model.PaperSizes
import com.printpro.core.model.PrintQuality
import com.printpro.core.raster.ArrayRaster
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.URI

/** A tiny fake IPP printer that looks like a G3410 and records what it receives. */
class IppClientTest {
    private lateinit var server: HttpServer
    private lateinit var uri: URI
    private val received = mutableListOf<Pair<IppPacket, ByteArray>>()

    private fun g3410Attributes(): IppPacket {
        fun entry(w: Int, h: Int, margin: Int, type: String) = com.hp.jipp.model.MediaColDatabase(
            mediaSize = com.hp.jipp.model.MediaColDatabase.MediaSize(com.hp.jipp.encoding.IntOrIntRange(w), com.hp.jipp.encoding.IntOrIntRange(h)),
            mediaTopMargin = margin, mediaBottomMargin = margin, mediaLeftMargin = margin, mediaRightMargin = margin,
            mediaType = com.hp.jipp.encoding.KeywordOrName(type),
        )
        val db = listOf(
            entry(21000, 29700, 300, "stationery"),
            entry(21000, 29700, 0, "photographic-glossy"),
            entry(10160, 15240, 0, "photographic-glossy"),
            entry(10160, 15240, 300, "photographic-glossy"),
            entry(14800, 21000, 300, "stationery"),
        )
        return IppPacket.response(Status.successfulOk)
            .putAttributes(Tag.printerAttributes,
                Types.printerMakeAndModel.of("Canon G3010 series"),
                Types.printerName.of("Canon G3410"),
                Types.mediaSupported.of("iso_a4_210x297mm", "na_index-4x6_4x6in", "iso_a5_148x210mm"),
                Types.mediaDefault.of("iso_a4_210x297mm"),
                Types.mediaColDatabase.of(db),
                Types.mediaTypeSupported.of("stationery", "photographic-glossy"),
                Types.mediaSourceSupported.of("main"),
                Types.printColorModeSupported.of("color", "monochrome"),
                Types.documentFormatSupported.of("application/octet-stream", "image/pwg-raster", "image/jpeg", "image/urf"),
                Types.printerState.of(com.hp.jipp.model.PrinterState.idle),
                Types.printerStateReasons.of("none"),
            ).build()
    }

    @Before fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/ipp/print") { ex ->
            val all = ex.requestBody.readBytes()
            val input = IppInputStream(ByteArrayInputStream(all))
            val req = input.readPacket()
            val doc = input.readBytes()
            synchronized(received) { received += req to doc }
            val resp = when (req.operation) {
                Operation.getPrinterAttributes -> g3410Attributes()
                Operation.printJob -> IppPacket.response(Status.successfulOk)
                    .putAttributes(Tag.jobAttributes, Types.jobId.of(42), Types.jobState.of(com.hp.jipp.model.JobState.processing)).build()
                Operation.validateJob -> IppPacket.response(Status.successfulOk).build()
                Operation.getJobAttributes -> IppPacket.response(Status.successfulOk)
                    .putAttributes(Tag.jobAttributes, Types.jobState.of(com.hp.jipp.model.JobState.completed), Types.jobImpressionsCompleted.of(2)).build()
                else -> IppPacket.response(Status.serverErrorOperationNotSupported).build()
            }
            val bytes = ByteArrayOutputStream().also { resp.write(it) }.toByteArray()
            ex.responseHeaders.add("Content-Type", "application/ipp")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        uri = URI("ipp://127.0.0.1:${server.address.port}/ipp/print")
    }

    @After fun stop() = server.stop(0)

    @Test fun capabilitiesFindBorderlessSizes() {
        val caps = IppPrinterClient(uri).getCapabilities()
        assertEquals("Canon G3010 series", caps.makeAndModel)
        assertTrue(caps.borderlessSizes.isNotEmpty())
        val bl = caps.borderlessSizes.map { it.keyword }
        assertTrue(bl.toString(), bl.any { PaperSizes.A4.sameSizeAs(caps.borderlessSizes.first { s -> s.keyword == it }) })
        assertEquals(2, caps.borderlessSizes.size)
        assertTrue(caps.supportsColor)
        assertEquals("image/pwg-raster", caps.chooseFormat(false))
    }

    @Test fun printSendsZeroMarginsAndPwg() {
        val client = IppPrinterClient(uri)
        val opts = JobOptions(
            jobName = "photo.jpg", documentFormat = "image/pwg-raster", media = PaperSizes.PHOTO_10x15,
            mediaType = "photographic-glossy", mediaSource = null, borderless = true,
            quality = PrintQuality.HIGH, colorMode = ColorMode.COLOR, printScaling = "fill",
        )
        val raster = ArrayRaster(40, 60).also { r -> for (y in 0 until 60) for (x in 0 until 40) r.set(x, y, 255, 0, 0) }
        val res = client.print(opts) { out ->
            PwgEncoder.write(out, sequenceOf(raster, raster), 300, true, PrintQuality.HIGH, "photographic-glossy", PaperSizes.PHOTO_10x15.keyword)
        }
        assertEquals(42, res.jobId)
        val (req, doc) = received.last { it.first.operation == Operation.printJob }
        val col = req[Tag.jobAttributes]!!.getValue(Types.mediaCol)!!
        assertEquals(0, col.mediaTopMargin); assertEquals(0, col.mediaLeftMargin)
        assertEquals(10160, col.mediaSize!!.xDimension)
        assertEquals("photographic-glossy", col.mediaType?.keyword)
        // Two PWG pages came through with the right size.
        val pages = PwgReader(ByteArrayInputStream(doc)).readDocument().toList()
        assertEquals(2, pages.size)
        assertEquals(40, pages[0].widthPixels)
        val status = client.jobStatus(42)
        assertTrue(status.isSuccess)
    }

    @Test fun borderlessKeywordStrategy() {
        val client = IppPrinterClient(uri)
        val opts = JobOptions("x", "image/pwg-raster", PaperSizes.A4, null, null, true,
            BorderlessStrategy.MEDIA_KEYWORD_BORDERLESS, PrintQuality.NORMAL, ColorMode.COLOR)
        val attrs = client.jobAttributes(opts)
        assertTrue(attrs.any { it.name == "media" && it[0].toString().contains(".Borderless") })
        assertTrue(attrs.none { it.name == "media-col" })
        assertEquals(BorderlessStrategy.MEDIA_COL_ZERO_MARGINS, client.probeBorderless(opts))
    }

    @Test fun uriParsing() {
        assertEquals("ipp://192.168.1.20:631/ipp/print", PrinterUris.fromUserInput("192.168.1.20").toString())
        assertEquals("ipp://192.168.1.20:631/ipp/print", PrinterUris.fromUserInput("١٩٢.١٦٨.١.٢٠").toString())
        assertEquals("ipps://p.local:443/ipp/print", PrinterUris.fromUserInput("https://p.local:443").toString())
        assertEquals("ipp://h:631/ipp/print", PrinterUris.fromService("h", 631, "ipp/print", false).toString())
        assertEquals("http://h:631/ipp/print", IppTransport().httpUrl(URI("ipp://h/ipp/print")).toString())
    }
}
