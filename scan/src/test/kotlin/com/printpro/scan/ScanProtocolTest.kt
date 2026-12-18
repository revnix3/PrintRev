package com.printpro.scan

import com.printpro.core.model.ScanArea
import com.printpro.core.model.ScanColor
import com.printpro.core.model.ScanProtocol
import com.printpro.core.model.ScanSettings
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import javax.imageio.ImageIO

/** Fake eSCL and WSD scanners on localhost; each answers "busy" once before delivering the page. */
class ScanProtocolTest {
    private lateinit var server: HttpServer
    private lateinit var base: String
    private val requests = mutableListOf<Pair<String, String>>()
    private val jpeg = tinyJpeg()

    @Before fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        base = "http://127.0.0.1:${server.address.port}"
        var nextDocCalls = 0
        var retrieveCalls = 0
        server.createContext("/") { ex ->
            val body = ex.requestBody.readBytes()
            val path = ex.requestURI.path
            requests += (ex.requestMethod + " " + path) to String(body)
            fun send(code: Int, bytes: ByteArray, type: String? = null, location: String? = null) {
                type?.let { ex.responseHeaders.add("Content-Type", it) }
                location?.let { ex.responseHeaders.add("Location", it) }
                ex.sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
                if (bytes.isNotEmpty()) ex.responseBody.use { it.write(bytes) } else ex.close()
            }
            when {
                path == "/eSCL/ScannerCapabilities" -> send(200, ESCL_CAPS.toByteArray(), "text/xml")
                path == "/eSCL/ScannerStatus" -> send(200, "<scan:ScannerStatus xmlns:scan=\"x\" xmlns:pwg=\"y\"><pwg:State>Idle</pwg:State></scan:ScannerStatus>".toByteArray(), "text/xml")
                path == "/eSCL/ScanJobs" && ex.requestMethod == "POST" -> send(201, ByteArray(0), location = "/eSCL/ScanJobs/42")
                path == "/eSCL/ScanJobs/42/NextDocument" -> if (nextDocCalls++ == 0) send(503, ByteArray(0)) else send(200, jpeg, "image/jpeg")
                path == "/eSCL/ScanJobs/42" && ex.requestMethod == "DELETE" -> send(200, ByteArray(0))
                path == "/wsd/meta" -> send(200, WSD_META.replace("SCANURL", "$base/wsd/scan").toByteArray(), "application/soap+xml")
                path == "/wsd/scan" -> {
                    val b = String(body)
                    when {
                        b.contains("GetScannerElementsRequest") -> send(200, WSD_ELEMENTS.toByteArray(), "application/soap+xml")
                        b.contains("CreateScanJobRequest") -> send(200, WSD_CREATED.toByteArray(), "application/soap+xml")
                        b.contains("RetrieveImageRequest") -> if (retrieveCalls++ == 0) send(500, WSD_FAULT_NOT_READY.toByteArray(), "application/soap+xml") else {
                            val boundary = "uuid:abc-123"
                            val out = ByteArrayOutputStream()
                            out.write("--$boundary\r\nContent-Type: application/xop+xml; type=\"application/soap+xml\"\r\n\r\n<soap:Envelope xmlns:soap=\"s\"><soap:Body/></soap:Envelope>\r\n".toByteArray())
                            out.write("--$boundary\r\nContent-Type: application/binary\r\nContent-ID: <image@x>\r\n\r\n".toByteArray())
                            out.write(jpeg); out.write("\r\n--$boundary--\r\n".toByteArray())
                            send(200, out.toByteArray(), "multipart/related; type=\"application/xop+xml\"; boundary=\"$boundary\"; start-info=\"application/soap+xml\"")
                        }
                        else -> send(400, ByteArray(0))
                    }
                }
                else -> send(404, ByteArray(0))
            }
        }
        server.start()
    }

    @After fun stop() { server.stop(0) }

    @Test fun esclCapabilitiesAreRead() {
        val info = EsclScanner("$base/eSCL").capabilities()
        assertEquals(ScanProtocol.ESCL, info.protocol)
        assertEquals("Canon G3010 series", info.name)
        assertEquals(listOf(75, 150, 300, 600), info.resolutions)
        assertEquals(215.9, info.maxWidthMm, 0.2)
        assertEquals(297.0, info.maxHeightMm, 0.3)
        assertTrue(ScanColor.BW in info.colors)
    }

    @Test fun esclScanWaitsWhileBusyAndReturnsImage() {
        val sc = EsclScanner("$base/eSCL", sleep = {})
        val info = sc.capabilities()
        val img = sc.scan(info, ScanSettings(ScanColor.GRAY, 200, ScanArea.A4))
        assertArrayEquals(jpeg, img)
        val job = requests.first { it.first == "POST /eSCL/ScanJobs" }.second
        assertTrue(job.contains("<scan:ColorMode>Grayscale8</scan:ColorMode>"))
        assertTrue("200 dpi is not offered, so 300 is used", job.contains("<scan:XResolution>300</scan:XResolution>"))
        assertTrue("A4 width in 1/300 inch", job.contains("<pwg:Width>2480</pwg:Width>"))
        assertTrue(requests.any { it.first == "DELETE /eSCL/ScanJobs/42" })
    }

    @Test fun probeFindsEsclWithoutWsd() {
        val port = server.address.port
        val info = Scanners.probe("127.0.0.1", esclHint = "http://127.0.0.1:$port/eSCL", wsdProbe = { error("must not be needed") })
        assertNotNull(info); assertEquals(ScanProtocol.ESCL, info!!.protocol)
    }

    @Test fun wsdMetadataElementsAndMtomImage() {
        val service = WsdScanner.findScanService(Http(), WsdDevice("urn:uuid:dev-1", listOf("$base/wsd/meta"), "wscn:ScanDeviceType"))
        assertEquals("$base/wsd/scan", service)
        val sc = WsdScanner(service!!, sleep = {})
        val info = sc.capabilities("urn:uuid:dev-1")
        assertEquals(ScanProtocol.WSD, info.protocol)
        assertEquals("jfif", info.wsdFormat)
        assertEquals(listOf(75, 150, 300, 600), info.resolutions)
        assertEquals(216.0, info.maxWidthMm, 0.5)
        val img = sc.scan(info, ScanSettings(ScanColor.COLOR, 300, ScanArea.A4))
        assertArrayEquals(jpeg, img)
        val create = requests.first { it.second.contains("CreateScanJobRequest") }.second
        assertTrue(create.contains("<wscn:ColorProcessing>RGB24</wscn:ColorProcessing>"))
        assertTrue("A4 width in 1/1000 inch", create.contains("<wscn:Width>8268</wscn:Width>"))
        assertTrue(create.contains("action") || create.contains("wsa:Action"))
    }

    @Test fun probeFallsBackToWsd() {
        val info = Scanners.probe("127.0.0.1", esclHint = "$base/none", http = Http(1000, 3000),
            wsdProbe = { listOf(WsdDevice("urn:uuid:dev-1", listOf("$base/wsd/meta"), "")) })
        assertNotNull(info); assertEquals(ScanProtocol.WSD, info!!.protocol)
    }

    @Test fun discoveryRepliesAreParsed() {
        val reply = """<s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope" xmlns:a="http://schemas.xmlsoap.org/ws/2004/08/addressing" xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery">
<s:Body><d:ProbeMatches><d:ProbeMatch><a:EndpointReference><a:Address>urn:uuid:00000000-0000-1000-8000-00bbc1234567</a:Address></a:EndpointReference>
<d:Types>wscn:ScanDeviceType wprt:PrintDeviceType</d:Types><d:XAddrs>http://192.168.1.20:80/wsd/devicemetadata.cgi http://[fe80::1]:80/wsd</d:XAddrs></d:ProbeMatch></d:ProbeMatches></s:Body></s:Envelope>"""
        val m = WsDiscovery.parseMatches(reply.toByteArray()).single()
        assertEquals("urn:uuid:00000000-0000-1000-8000-00bbc1234567", m.address)
        assertEquals("http://192.168.1.20:80/wsd/devicemetadata.cgi", m.xaddrs.first())
        assertTrue(WsDiscovery.probeXml().contains("wscn:ScanDeviceType"))
    }

    @Test fun mimeWithoutMultipartIsTheImageItself() {
        assertArrayEquals(jpeg, Mime.imagePart("image/jpeg", jpeg))
        assertNull(Mime.imagePart("text/xml", "<x/>".toByteArray()))
    }

    companion object {
        fun tinyJpeg(): ByteArray {
            val img = BufferedImage(24, 16, BufferedImage.TYPE_INT_RGB)
            for (x in 0 until 24) for (y in 0 until 16) img.setRGB(x, y, (x * 10 shl 16) or (y * 15 shl 8) or 128)
            return ByteArrayOutputStream().also { ImageIO.write(img, "jpg", it) }.toByteArray()
        }

        const val ESCL_CAPS = """<?xml version="1.0" encoding="UTF-8"?>
<scan:ScannerCapabilities xmlns:scan="http://schemas.hp.com/imaging/escl/2011/05/03" xmlns:pwg="http://www.pwg.org/schemas/2010/12/sm">
<pwg:Version>2.63</pwg:Version><pwg:MakeAndModel>Canon G3010 series</pwg:MakeAndModel>
<scan:Platen><scan:PlatenInputCaps>
<scan:MinWidth>16</scan:MinWidth><scan:MaxWidth>2550</scan:MaxWidth><scan:MinHeight>16</scan:MinHeight><scan:MaxHeight>3508</scan:MaxHeight>
<scan:SettingProfiles><scan:SettingProfile>
<scan:ColorModes><scan:ColorMode>RGB24</scan:ColorMode><scan:ColorMode>Grayscale8</scan:ColorMode></scan:ColorModes>
<scan:DocumentFormats><pwg:DocumentFormat>image/jpeg</pwg:DocumentFormat><pwg:DocumentFormat>application/pdf</pwg:DocumentFormat></scan:DocumentFormats>
<scan:SupportedResolutions><scan:DiscreteResolutions>
<scan:DiscreteResolution><scan:XResolution>75</scan:XResolution><scan:YResolution>75</scan:YResolution></scan:DiscreteResolution>
<scan:DiscreteResolution><scan:XResolution>150</scan:XResolution><scan:YResolution>150</scan:YResolution></scan:DiscreteResolution>
<scan:DiscreteResolution><scan:XResolution>300</scan:XResolution><scan:YResolution>300</scan:YResolution></scan:DiscreteResolution>
<scan:DiscreteResolution><scan:XResolution>600</scan:XResolution><scan:YResolution>600</scan:YResolution></scan:DiscreteResolution>
</scan:DiscreteResolutions></scan:SupportedResolutions>
</scan:SettingProfile></scan:SettingProfiles>
</scan:PlatenInputCaps></scan:Platen>
</scan:ScannerCapabilities>"""

        const val WSD_META = """<soap:Envelope xmlns:soap="http://www.w3.org/2003/05/soap-envelope" xmlns:wsa="http://schemas.xmlsoap.org/ws/2004/08/addressing" xmlns:mex="http://schemas.xmlsoap.org/ws/2004/09/mex" xmlns:wsdp="http://schemas.xmlsoap.org/ws/2006/02/devprof">
<soap:Body><mex:Metadata><mex:MetadataSection Dialect="http://schemas.xmlsoap.org/ws/2006/02/devprof/Relationship"><wsdp:Relationship>
<wsdp:Hosted><wsa:EndpointReference><wsa:Address>http://192.168.1.20/wsd/print</wsa:Address></wsa:EndpointReference><wsdp:Types>wprt:PrinterServiceType</wsdp:Types></wsdp:Hosted>
<wsdp:Hosted><wsa:EndpointReference><wsa:Address>SCANURL</wsa:Address></wsa:EndpointReference><wsdp:Types>wscn:ScannerServiceType</wsdp:Types></wsdp:Hosted>
</wsdp:Relationship></mex:MetadataSection></mex:Metadata></soap:Body></soap:Envelope>"""

        const val WSD_ELEMENTS = """<soap:Envelope xmlns:soap="http://www.w3.org/2003/05/soap-envelope" xmlns:wscn="http://schemas.microsoft.com/windows/2006/08/wdp/scan">
<soap:Body><wscn:GetScannerElementsResponse><wscn:ScannerElements>
<wscn:ElementData Name="wscn:ScannerDescription" Valid="true"><wscn:ScannerDescription><wscn:ScannerName>Canon G3010 series</wscn:ScannerName></wscn:ScannerDescription></wscn:ElementData>
<wscn:ElementData Name="wscn:ScannerConfiguration" Valid="true"><wscn:ScannerConfiguration>
<wscn:DeviceSettings><wscn:FormatsSupported><wscn:FormatValue>jfif</wscn:FormatValue><wscn:FormatValue>pdf-a</wscn:FormatValue></wscn:FormatsSupported></wscn:DeviceSettings>
<wscn:DocumentFormats><wscn:FormatValue>pdf-a</wscn:FormatValue><wscn:FormatValue>jfif</wscn:FormatValue></wscn:DocumentFormats>
<wscn:Platen><wscn:PlatenColor><wscn:ColorEntry>RGB24</wscn:ColorEntry><wscn:ColorEntry>Grayscale8</wscn:ColorEntry></wscn:PlatenColor>
<wscn:PlatenMaximumSize><wscn:Width>8500</wscn:Width><wscn:Height>11690</wscn:Height></wscn:PlatenMaximumSize>
<wscn:PlatenResolutions><wscn:Widths><wscn:Width>75</wscn:Width><wscn:Width>150</wscn:Width><wscn:Width>300</wscn:Width><wscn:Width>600</wscn:Width></wscn:Widths>
<wscn:Heights><wscn:Height>75</wscn:Height><wscn:Height>150</wscn:Height><wscn:Height>300</wscn:Height><wscn:Height>600</wscn:Height></wscn:Heights></wscn:PlatenResolutions>
</wscn:Platen></wscn:ScannerConfiguration></wscn:ElementData>
<wscn:ElementData Name="wscn:ScannerStatus" Valid="true"><wscn:ScannerStatus><wscn:ScannerState>Idle</wscn:ScannerState></wscn:ScannerStatus></wscn:ElementData>
</wscn:ScannerElements></wscn:GetScannerElementsResponse></soap:Body></soap:Envelope>"""

        const val WSD_CREATED = """<soap:Envelope xmlns:soap="http://www.w3.org/2003/05/soap-envelope" xmlns:wscn="http://schemas.microsoft.com/windows/2006/08/wdp/scan">
<soap:Body><wscn:CreateScanJobResponse><wscn:JobId>7</wscn:JobId><wscn:JobToken>tok-7</wscn:JobToken></wscn:CreateScanJobResponse></soap:Body></soap:Envelope>"""

        const val WSD_FAULT_NOT_READY = """<soap:Envelope xmlns:soap="http://www.w3.org/2003/05/soap-envelope" xmlns:wscn="http://schemas.microsoft.com/windows/2006/08/wdp/scan">
<soap:Body><soap:Fault><soap:Code><soap:Value>soap:Sender</soap:Value><soap:Subcode><soap:Value>wscn:ClientErrorNoImagesAvailable</soap:Value></soap:Subcode></soap:Code>
<soap:Reason><soap:Text xml:lang="en">No images</soap:Text></soap:Reason></soap:Fault></soap:Body></soap:Envelope>"""
    }
}
