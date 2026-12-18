package com.printpro.scan

import com.printpro.core.model.ScanColor
import com.printpro.core.model.ScanProtocol
import com.printpro.core.model.ScanSettings
import com.printpro.core.model.ScannerInfo
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.UUID
import kotlin.math.roundToInt

/** A device found by WS-Discovery: its endpoint address (urn:uuid:...) and metadata URLs. */
data class WsdDevice(val address: String, val xaddrs: List<String>, val types: String)

/**
 * WS-Discovery (UDP port 3702). We send a Probe for scan devices straight to the printer's address
 * (unicast is allowed by the spec and avoids multicast problems on phones), and also to the multicast group.
 */
object WsDiscovery {
    const val PORT = 3702
    const val MULTICAST = "239.255.255.250"

    fun probeXml(messageId: String = "urn:uuid:" + UUID.randomUUID()) = """<?xml version="1.0" encoding="utf-8"?>
<soap:Envelope xmlns:soap="http://www.w3.org/2003/05/soap-envelope" xmlns:wsa="http://schemas.xmlsoap.org/ws/2004/08/addressing" xmlns:wsd="http://schemas.xmlsoap.org/ws/2005/04/discovery" xmlns:wscn="http://schemas.microsoft.com/windows/2006/08/wdp/scan">
<soap:Header><wsa:To>urn:schemas-xmlsoap-org:ws:2005:04:discovery</wsa:To><wsa:Action>http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</wsa:Action><wsa:MessageID>$messageId</wsa:MessageID></soap:Header>
<soap:Body><wsd:Probe><wsd:Types>wscn:ScanDeviceType</wsd:Types></wsd:Probe></soap:Body>
</soap:Envelope>"""

    fun resolveXml(address: String, messageId: String = "urn:uuid:" + UUID.randomUUID()) = """<?xml version="1.0" encoding="utf-8"?>
<soap:Envelope xmlns:soap="http://www.w3.org/2003/05/soap-envelope" xmlns:wsa="http://schemas.xmlsoap.org/ws/2004/08/addressing" xmlns:wsd="http://schemas.xmlsoap.org/ws/2005/04/discovery">
<soap:Header><wsa:To>urn:schemas-xmlsoap-org:ws:2005:04:discovery</wsa:To><wsa:Action>http://schemas.xmlsoap.org/ws/2005/04/discovery/Resolve</wsa:Action><wsa:MessageID>$messageId</wsa:MessageID></soap:Header>
<soap:Body><wsd:Resolve><wsa:EndpointReference><wsa:Address>${Xml.esc(address)}</wsa:Address></wsa:EndpointReference></wsd:Resolve></soap:Body>
</soap:Envelope>"""

    /** Reads ProbeMatch / ResolveMatch entries from a reply. */
    fun parseMatches(xml: ByteArray): List<WsdDevice> {
        val doc = Xml.parse(xml)
        val matches = Xml.all(doc, "ProbeMatch") + Xml.all(doc, "ResolveMatch")
        return matches.mapNotNull { m ->
            val addr = Xml.text(m, "Address") ?: return@mapNotNull null
            WsdDevice(addr, Xml.text(m, "XAddrs")?.split(Regex("\\s+"))?.filter { it.startsWith("http") } ?: emptyList(), Xml.text(m, "Types") ?: "")
        }
    }

    /** Probes [host] (and the multicast group) and returns scan devices that answered from that host. */
    fun probe(host: String, timeoutMs: Int = 2_500, includeMulticast: Boolean = true): List<WsdDevice> {
        val target = InetAddress.getByName(host)
        val found = linkedMapOf<String, WsdDevice>()
        DatagramSocket().use { sock ->
            sock.soTimeout = 400
            val probe = probeXml().toByteArray(Charsets.UTF_8)
            // UDP is unreliable: the spec repeats the probe; two tries are enough on a home network.
            repeat(2) {
                sock.send(DatagramPacket(probe, probe.size, target, PORT))
                if (includeMulticast) try { sock.send(DatagramPacket(probe, probe.size, InetAddress.getByName(MULTICAST), PORT)) } catch (_: Exception) {}
            }
            val deadline = System.currentTimeMillis() + timeoutMs
            val buf = ByteArray(65_535)
            while (System.currentTimeMillis() < deadline) {
                val pkt = DatagramPacket(buf, buf.size)
                try { sock.receive(pkt) } catch (_: SocketTimeoutException) { continue }
                if (pkt.address != target) continue
                try {
                    parseMatches(buf.copyOf(pkt.length)).forEach { d -> found.merge(d.address, d) { a, b -> if (a.xaddrs.isEmpty()) b else a } }
                } catch (_: Exception) {}
                if (found.values.any { it.xaddrs.isNotEmpty() }) break
            }
            // A match without XAddrs must be resolved to get its metadata URL.
            found.values.filter { it.xaddrs.isEmpty() }.forEach { d ->
                val resolve = resolveXml(d.address).toByteArray(Charsets.UTF_8)
                sock.send(DatagramPacket(resolve, resolve.size, target, PORT))
                val end = System.currentTimeMillis() + 1_500
                while (System.currentTimeMillis() < end) {
                    val pkt = DatagramPacket(buf, buf.size)
                    try { sock.receive(pkt) } catch (_: SocketTimeoutException) { continue }
                    val r = try { parseMatches(buf.copyOf(pkt.length)) } catch (_: Exception) { emptyList() }
                    r.firstOrNull { it.address == d.address && it.xaddrs.isNotEmpty() }?.let { found[d.address] = it; return@forEach }
                }
            }
        }
        return found.values.toList()
    }
}

/**
 * WS-Scan (WSD scanning, the protocol Windows uses for network scanners). SOAP 1.2 over HTTP:
 * GetScannerElements, CreateScanJob, then RetrieveImage, whose answer carries the image as an MTOM part.
 */
class WsdScanner(val serviceUrl: String, private val http: Http = Http(), private val sleep: (Long) -> Unit = { Thread.sleep(it) }) {

    fun capabilities(deviceAddress: String? = null): ScannerInfo {
        val r = soap(ACTION_ELEMENTS, """<wscn:GetScannerElementsRequest><wscn:RequestedElements>
<wscn:Name>wscn:ScannerDescription</wscn:Name><wscn:Name>wscn:ScannerConfiguration</wscn:Name><wscn:Name>wscn:ScannerStatus</wscn:Name>
</wscn:RequestedElements></wscn:GetScannerElementsRequest>""")
        return parseElements(serviceUrl, r, deviceAddress)
    }

    fun state(): String? = try {
        val r = soap(ACTION_ELEMENTS, """<wscn:GetScannerElementsRequest><wscn:RequestedElements><wscn:Name>wscn:ScannerStatus</wscn:Name></wscn:RequestedElements></wscn:GetScannerElementsRequest>""")
        Xml.text(Xml.parse(r), "ScannerState")
    } catch (e: Exception) { null }

    fun scan(info: ScannerInfo, s: ScanSettings, timeoutMs: Long = 180_000): ByteArray {
        if (state()?.equals("Processing", ignoreCase = true) == true) throw ScanException("busy", "Scanner is busy")
        val created = Xml.parse(soap(ACTION_CREATE, createJobXml(info, s)))
        val jobId = Xml.text(created, "JobId") ?: throw ScanException("job_refused", "No JobId")
        val token = Xml.text(created, "JobToken") ?: ""
        val deadline = System.currentTimeMillis() + timeoutMs
        var image: ByteArray? = null
        while (image == null) {
            val r = soapRaw(ACTION_RETRIEVE, """<wscn:RetrieveImageRequest><wscn:JobId>${Xml.esc(jobId)}</wscn:JobId><wscn:JobToken>${Xml.esc(token)}</wscn:JobToken>
<wscn:DocumentDescription><wscn:DocumentName>PrintPro</wscn:DocumentName></wscn:DocumentDescription></wscn:RetrieveImageRequest>""")
            if (r.code == 200) {
                image = Mime.imagePart(r.header("Content-Type") ?: "", r.body)?.takeIf { it.isNotEmpty() }
                if (image == null) throw ScanException("no_image", "RetrieveImage answered without an image")
            } else {
                val fault = faultCode(r.body)
                val waiting = fault != null && (fault.contains("NoImagesAvailable", ignoreCase = true) || fault.contains("Busy", ignoreCase = true))
                // "No images yet" while the scanner head is moving: keep asking until the image is ready.
                if (!waiting) throw ScanException("job_failed", "RetrieveImage: HTTP ${r.code} ${fault ?: ""}")
                if (System.currentTimeMillis() > deadline) throw ScanException("timeout", "Scan took too long")
                sleep(800)
            }
        }
        return requireNotNull(image)
    }

    private fun soap(action: String, body: String): ByteArray {
        val r = soapRaw(action, body)
        if (r.code != 200) {
            val fault = faultCode(r.body)
            throw ScanException(if (fault?.contains("Busy", true) == true) "busy" else "wsd_fault", "$action: HTTP ${r.code} ${fault ?: ""}")
        }
        // Some devices answer every call as MTOM; take the XML part.
        return Mime.xmlPart(r.header("Content-Type") ?: "", r.body) ?: r.body
    }

    private fun soapRaw(action: String, body: String): HttpResponse {
        val env = envelope(serviceUrl, action, body).toByteArray(Charsets.UTF_8)
        val r = http.post(serviceUrl, env, "application/soap+xml; charset=utf-8; action=\"$action\"")
        val type = r.header("Content-Type") ?: ""
        com.printpro.core.Diag.log("scan", "WSD ${action.substringAfterLast('/')} -> HTTP ${r.code} $type ${r.body.size} bytes" +
            if (r.code != 200 || !type.contains("multipart")) ": " + r.text.take(2000) else "")
        return r
    }

    companion object {
        const val NS_SCAN = "http://schemas.microsoft.com/windows/2006/08/wdp/scan"
        const val ACTION_ELEMENTS = "$NS_SCAN/GetScannerElements"
        const val ACTION_CREATE = "$NS_SCAN/CreateScanJob"
        const val ACTION_RETRIEVE = "$NS_SCAN/RetrieveImage"
        const val ACTION_GET = "http://schemas.xmlsoap.org/ws/2004/09/transfer/Get"
        private const val MILS_PER_MM = 1000.0 / 25.4

        fun envelope(to: String, action: String, body: String, messageId: String = "urn:uuid:" + UUID.randomUUID()) = """<?xml version="1.0" encoding="utf-8"?>
<soap:Envelope xmlns:soap="http://www.w3.org/2003/05/soap-envelope" xmlns:wsa="http://schemas.xmlsoap.org/ws/2004/08/addressing" xmlns:wscn="$NS_SCAN">
<soap:Header><wsa:To>${Xml.esc(to)}</wsa:To><wsa:Action>$action</wsa:Action><wsa:MessageID>$messageId</wsa:MessageID><wsa:ReplyTo><wsa:Address>http://schemas.xmlsoap.org/ws/2004/08/addressing/role/anonymous</wsa:Address></wsa:ReplyTo></soap:Header>
<soap:Body>$body</soap:Body>
</soap:Envelope>"""

        fun faultCode(body: ByteArray): String? = try {
            val d = Xml.parse(body)
            (Xml.all(d, "Subcode").flatMap { Xml.texts(it, "Value") } + Xml.texts(d, "Text")).joinToString(" ").ifBlank { null }
        } catch (_: Exception) { null }

        /** Asks a device's metadata URL which of its hosted services scans; returns that service URL. */
        fun findScanService(http: Http, device: WsdDevice): String? {
            for (x in device.xaddrs) {
                try {
                    val env = envelope(device.address, ACTION_GET, "").toByteArray(Charsets.UTF_8)
                    val r = http.post(x, env, "application/soap+xml; charset=utf-8")
                    com.printpro.core.Diag.log("scan", "WSD metadata $x -> HTTP ${r.code}: ${r.text.take(2500)}")
                    if (r.code != 200) continue
                    parseScanService(Mime.xmlPart(r.header("Content-Type") ?: "", r.body) ?: r.body)?.let { return it }
                } catch (e: Exception) { com.printpro.core.Diag.log("scan", "WSD metadata $x failed: ${e.javaClass.simpleName} ${e.message}") }
            }
            return null
        }

        fun parseScanService(metadata: ByteArray): String? {
            val d = Xml.parse(metadata)
            for (hosted in Xml.all(d, "Hosted")) {
                val types = Xml.text(hosted, "Types") ?: ""
                if (types.contains("ScannerServiceType")) {
                    Xml.texts(hosted, "Address").firstOrNull { it.startsWith("http") }?.let { return it }
                }
            }
            return null
        }

        fun parseElements(serviceUrl: String, xml: ByteArray, deviceAddress: String?): ScannerInfo {
            val d = Xml.parse(xml)
            val cfg = Xml.first(d, "ScannerConfiguration") ?: d
            val platen = Xml.first(cfg, "Platen") ?: cfg
            val formats = Xml.texts(Xml.first(cfg, "DocumentFormats") ?: cfg, "FormatValue")
            val colors = Xml.texts(Xml.first(platen, "PlatenColor") ?: platen, "ColorEntry").toSet()
            val resW = Xml.first(platen, "PlatenResolutions")?.let { pr -> Xml.first(pr, "Widths")?.let { Xml.texts(it, "Width") } }
                ?.mapNotNull { it.toIntOrNull() } ?: emptyList()
            val maxSize = Xml.first(platen, "PlatenMaximumSize")
            val maxW = maxSize?.let { Xml.text(it, "Width")?.toDoubleOrNull() }
            val maxH = maxSize?.let { Xml.text(it, "Height")?.toDoubleOrNull() }
            val fmt = listOf("jfif", "exif", "jpeg").firstOrNull { f -> formats.any { it.equals(f, true) } } ?: formats.firstOrNull() ?: "jfif"
            return ScannerInfo(
                protocol = ScanProtocol.WSD,
                url = serviceUrl,
                name = Xml.text(d, "ScannerName"),
                resolutions = resW.distinct().sorted().ifEmpty { listOf(75, 150, 300, 600) },
                colors = buildList {
                    if (colors.isEmpty() || "RGB24" in colors) add(ScanColor.COLOR)
                    if (colors.isEmpty() || "Grayscale8" in colors) add(ScanColor.GRAY)
                    if (colors.isEmpty() || "Grayscale8" in colors || "BlackAndWhite1" in colors) add(ScanColor.BW)
                }.ifEmpty { listOf(ScanColor.COLOR) },
                maxWidthMm = maxW?.let { it / MILS_PER_MM } ?: 216.0,
                maxHeightMm = maxH?.let { it / MILS_PER_MM } ?: 297.0,
                wsdFormat = fmt,
                wsdDevice = deviceAddress,
            )
        }

        fun createJobXml(info: ScannerInfo, s: ScanSettings): String {
            val (wMm, hMm) = s.area.sizeOn(info)
            val w = (wMm * MILS_PER_MM).roundToInt()
            val h = (hMm * MILS_PER_MM).roundToInt()
            val dpi = EsclScanner.pickResolution(info, s.dpi)
            val color = when (s.color) { ScanColor.COLOR -> "RGB24"; else -> "Grayscale8" }
            return """<wscn:CreateScanJobRequest><wscn:ScanTicket>
<wscn:JobDescription><wscn:JobName>PrintPro</wscn:JobName><wscn:JobOriginatingUserName>PrintPro</wscn:JobOriginatingUserName><wscn:JobInformation>PrintPro scan</wscn:JobInformation></wscn:JobDescription>
<wscn:DocumentParameters>
<wscn:Format>${info.wsdFormat ?: "jfif"}</wscn:Format>
<wscn:ImagesToTransfer>1</wscn:ImagesToTransfer>
<wscn:InputSource>Platen</wscn:InputSource>
<wscn:InputSize><wscn:InputMediaSize><wscn:Width>$w</wscn:Width><wscn:Height>$h</wscn:Height></wscn:InputMediaSize></wscn:InputSize>
<wscn:MediaSides><wscn:MediaFront>
<wscn:ScanRegion><wscn:ScanRegionXOffset>0</wscn:ScanRegionXOffset><wscn:ScanRegionYOffset>0</wscn:ScanRegionYOffset><wscn:ScanRegionWidth>$w</wscn:ScanRegionWidth><wscn:ScanRegionHeight>$h</wscn:ScanRegionHeight></wscn:ScanRegion>
<wscn:ColorProcessing>$color</wscn:ColorProcessing>
<wscn:Resolution><wscn:Width>$dpi</wscn:Width><wscn:Height>$dpi</wscn:Height></wscn:Resolution>
</wscn:MediaFront></wscn:MediaSides>
</wscn:DocumentParameters>
</wscn:ScanTicket></wscn:CreateScanJobRequest>"""
        }
    }
}

/** Minimal multipart/related (MTOM/XOP) reader for WSD replies. */
object Mime {
    private fun boundary(contentType: String): String? =
        Regex("boundary=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(contentType)?.groupValues?.get(1)

    /** Splits a multipart body into (headers, content) pairs. */
    fun parts(contentType: String, body: ByteArray): List<Pair<Map<String, String>, ByteArray>> {
        val b = boundary(contentType) ?: return emptyList()
        val delim = ("--$b").toByteArray(Charsets.ISO_8859_1)
        val starts = mutableListOf<Int>()
        var i = indexOf(body, delim, 0)
        while (i >= 0) { starts += i; i = indexOf(body, delim, i + delim.size) }
        val out = mutableListOf<Pair<Map<String, String>, ByteArray>>()
        for (k in 0 until starts.size - 1) {
            var s = starts[k] + delim.size
            if (s + 1 < body.size && body[s] == '-'.code.toByte() && body[s + 1] == '-'.code.toByte()) break
            while (s < body.size && (body[s] == '\r'.code.toByte() || body[s] == '\n'.code.toByte())) s++
            var e = starts[k + 1]
            if (e >= 2 && body[e - 2] == '\r'.code.toByte() && body[e - 1] == '\n'.code.toByte()) e -= 2 else if (e >= 1 && body[e - 1] == '\n'.code.toByte()) e -= 1
            val headerEnd = indexOf(body, "\r\n\r\n".toByteArray(), s).let { if (it in s until e) it + 4 else -1 }
                .let { if (it == -1) indexOf(body, "\n\n".toByteArray(), s).let { j -> if (j in s until e) j + 2 else s } else it }
            val headers = String(body, s, headerEnd - s, Charsets.ISO_8859_1).lines().mapNotNull { line ->
                val c = line.indexOf(':'); if (c <= 0) null else line.substring(0, c).trim().lowercase() to line.substring(c + 1).trim()
            }.toMap()
            out += headers to body.copyOfRange(headerEnd, e.coerceAtLeast(headerEnd))
        }
        return out
    }

    fun imagePart(contentType: String, body: ByteArray): ByteArray? {
        if (!contentType.contains("multipart", true)) return if (looksLikeImage(body)) body else null
        val ps = parts(contentType, body)
        return ps.firstOrNull { (h, c) -> (h["content-type"] ?: "").let { it.startsWith("image/") || it.contains("octet") || it.contains("binary") } && c.isNotEmpty() && !c.looksLikeXml() }?.second
            ?: ps.map { it.second }.firstOrNull { looksLikeImage(it) }
    }

    fun xmlPart(contentType: String, body: ByteArray): ByteArray? {
        if (!contentType.contains("multipart", true)) return null
        return parts(contentType, body).firstOrNull { (h, c) -> (h["content-type"] ?: "").contains("xml") || c.looksLikeXml() }?.second
    }

    private fun ByteArray.looksLikeXml(): Boolean {
        val s = String(this, 0, minOf(size, 64), Charsets.ISO_8859_1).trimStart()
        return s.startsWith("<")
    }

    private fun looksLikeImage(b: ByteArray) = b.size > 3 && (
        (b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte()) || (b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte()) ||
            (b[0] == 'I'.code.toByte() && b[1] == 'I'.code.toByte()) || (b[0] == 'M'.code.toByte() && b[1] == 'M'.code.toByte()))

    fun indexOf(hay: ByteArray, needle: ByteArray, from: Int): Int {
        if (needle.isEmpty()) return from
        var i = from.coerceAtLeast(0)
        outer@ while (i <= hay.size - needle.size) {
            for (j in needle.indices) if (hay[i + j] != needle[j]) { i++; continue@outer }
            return i
        }
        return -1
    }
}
