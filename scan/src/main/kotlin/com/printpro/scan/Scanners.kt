package com.printpro.scan

import com.printpro.core.model.ScanProtocol
import com.printpro.core.model.ScanSettings
import com.printpro.core.model.ScannerInfo

/** One page scanned from the glass: image bytes as the scanner sent them, and the resolution used. */
class ScannedImage(val bytes: ByteArray, val dpi: Int)

/** A scanner the app can use, whichever protocol it speaks. */
interface Scanner {
    val info: ScannerInfo
    fun scan(settings: ScanSettings): ScannedImage
    fun state(): String?
}

private class Escl(override val info: ScannerInfo, http: Http) : Scanner {
    private val client = EsclScanner(info.url, http)
    override fun scan(settings: ScanSettings) = ScannedImage(client.scan(info, settings), EsclScanner.pickResolution(info, settings.dpi))
    override fun state() = client.state()
}

private class Wsd(override val info: ScannerInfo, http: Http) : Scanner {
    private val client = WsdScanner(info.url, http)
    override fun scan(settings: ScanSettings) = ScannedImage(client.scan(info, settings), EsclScanner.pickResolution(info, settings.dpi))
    override fun state() = client.state()
}

object Scanners {
    /** Builds a scanner from saved information without touching the network. */
    fun open(info: ScannerInfo, http: Http = Http(connectTimeoutMs = 6_000, readTimeoutMs = 120_000)): Scanner = when (info.protocol) {
        ScanProtocol.ESCL -> Escl(info, http)
        ScanProtocol.WSD -> Wsd(info, http)
    }

    /**
     * Looks for a scanner on [host] (the printer's address). Tries eSCL first ([esclPaths] on ports 80 and 443,
     * plus [esclHint] from mDNS when known), then WSD. Returns null when the device offers neither.
     */
    fun probe(
        host: String,
        esclHint: String? = null,
        http: Http = Http(connectTimeoutMs = 3_000, readTimeoutMs = 6_000),
        wsdProbe: (String) -> List<WsdDevice> = { WsDiscovery.probe(it) },
        log: (String) -> Unit = { com.printpro.core.Diag.log("scan", it) },
    ): ScannerInfo? {
        val h = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        // mDNS hint first (exact port and path), then the usual places: plain HTTP, HTTPS (newer Canon), port 8080.
        val candidates = listOfNotNull(esclHint) + esclPaths.flatMap { p -> listOf("http://$h$p", "https://$h$p", "http://$h:8080$p") }
        for (base in candidates.distinct()) {
            try {
                val info = EsclScanner(base, http).capabilities()
                log("eSCL found at $base")
                return info
            } catch (e: Exception) { log("eSCL $base: ${e.message}") }
        }
        try {
            val devices = wsdProbe(host)
            log("WSD probe: ${devices.size} device(s) " + devices.joinToString { "${it.address} ${it.xaddrs}" })
            for (dev in devices) {
                val service = WsdScanner.findScanService(http, dev) ?: run { log("WSD: no scanner service in metadata of ${dev.xaddrs}"); null } ?: continue
                val info = WsdScanner(service, http).capabilities(dev.address)
                log("WSD found at $service")
                return info
            }
        } catch (e: Exception) { log("WSD: ${e.javaClass.simpleName} ${e.message}") }
        log("no scanner found on $host")
        return null
    }

    private val esclPaths = listOf("/eSCL", "/escl")
}
