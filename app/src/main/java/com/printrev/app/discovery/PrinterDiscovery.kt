package com.printrev.app.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.printrev.ipp.PrinterUris
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

data class FoundPrinter(
    val name: String,
    val host: String,
    val port: Int,
    val uri: String,
    val secure: Boolean,
    /** TXT "ty" (make and model) if advertised. */
    val model: String?,
    /** TXT "UUID" if advertised; used to recognise a printer whose IP changed. */
    val uuid: String?,
    val hasScanner: Boolean = false,
)

/**
 * Finds printers on the Wi-Fi with DNS-SD (mDNS), the same way Mopria and AirPrint do:
 * _ipp._tcp and _ipps._tcp for printing, _uscan._tcp to note that the device also scans.
 * Android resolves one service at a time on older versions, so resolves are queued.
 */
class PrinterDiscovery(private val context: Context) {
    private val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val found = MutableStateFlow<List<FoundPrinter>>(emptyList())
    val printers: StateFlow<List<FoundPrinter>> get() = found
    private val _searching = MutableStateFlow(false)
    val searching: StateFlow<Boolean> get() = _searching

    private val listeners = mutableListOf<NsdManager.DiscoveryListener>()
    private val resolveQueue = ConcurrentLinkedQueue<NsdServiceInfo>()
    private val resolving = AtomicBoolean(false)
    private var multicastLock: WifiManager.MulticastLock? = null
    private val scanners = mutableSetOf<String>()
    /** eSCL base URLs advertised over mDNS (_uscan / _uscans), by host address. */
    private val escl = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun esclFor(host: String): String? = escl[host.trim('[', ']')]
    val running: Boolean get() = listeners.isNotEmpty()

    fun start() {
        if (listeners.isNotEmpty()) return
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        multicastLock = wifi.createMulticastLock("printrev-mdns").apply { setReferenceCounted(false); acquire() }
        _searching.value = true
        for (type in listOf(TYPE_IPP, TYPE_IPPS, TYPE_USCAN, TYPE_USCANS)) {
            val l = listener(type)
            listeners += l
            try { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, l) } catch (_: Exception) {}
        }
    }

    fun stop() {
        listeners.forEach { try { nsd.stopServiceDiscovery(it) } catch (_: Exception) {} }
        listeners.clear()
        multicastLock?.let { if (it.isHeld) it.release() }
        multicastLock = null
        _searching.value = false
    }

    private fun listener(type: String) = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(serviceType: String) {}
        override fun onDiscoveryStopped(serviceType: String) {}
        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        override fun onServiceFound(info: NsdServiceInfo) {
            if (type == TYPE_USCAN || type == TYPE_USCANS) synchronized(scanners) { scanners += info.serviceName }
            resolveQueue.add(info); pump()
        }
        override fun onServiceLost(info: NsdServiceInfo) {
            found.value = found.value.filterNot { it.name == info.serviceName }
        }
    }

    @Suppress("DEPRECATION")
    private fun pump() {
        if (!resolving.compareAndSet(false, true)) return
        val next = resolveQueue.poll()
        if (next == null) {
            resolving.set(false)
            // One may have arrived between the empty look and the flag: look again.
            if (resolveQueue.isNotEmpty()) pump()
            return
        }
        try {
            nsd.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) { resolving.set(false); pump() }
                override fun onServiceResolved(info: NsdServiceInfo) {
                    add(info)
                    resolving.set(false); pump()
                }
            })
        } catch (e: Exception) { resolving.set(false); pump() }
    }

    @Suppress("DEPRECATION")
    private fun add(info: NsdServiceInfo) {
        val host = (if (Build.VERSION.SDK_INT >= 34) info.hostAddresses.firstOrNull() else info.host)?.hostAddress ?: return
        val txt = info.attributes.mapValues { (_, v) -> v?.let { String(it, Charsets.UTF_8) } }
        if (info.serviceType.contains("uscan")) {
            // AirScan advertisement: the scanner's exact port and resource path ("rs", usually eSCL).
            val scheme = if (info.serviceType.contains("uscans")) "https" else "http"
            val h = if (host.contains(':')) "[$host]" else host
            val url = "$scheme://$h:${info.port}/" + (txt["rs"]?.trim('/')?.ifEmpty { null } ?: "eSCL")
            if (scheme == "http" || escl[host] == null) escl[host] = url
            com.printrev.core.Diag.log("mdns", "scanner ${info.serviceName} at $url txt=$txt")
            return
        }
        com.printrev.core.Diag.log("mdns", "printer ${info.serviceName} ${info.serviceType} $host:${info.port} ty=${txt["ty"]} pdl=${txt["pdl"]} rp=${txt["rp"]}")
        val secure = info.serviceType.contains("ipps")
        val uri = PrinterUris.fromService(host, info.port, txt["rp"], secure).toString()
        val p = FoundPrinter(
            name = info.serviceName, host = host, port = info.port, uri = uri, secure = secure,
            model = txt["ty"], uuid = txt["UUID"] ?: txt["uuid"],
            hasScanner = synchronized(scanners) { scanners.any { it == info.serviceName } },
        )
        // One entry per printer: prefer the plain ipp record (fewer certificate problems on home printers).
        val others = found.value.filterNot { it.name == p.name && (it.secure == p.secure || !it.secure) }
        if (found.value.any { it.name == p.name && !it.secure } && p.secure) return
        found.value = (others + p).sortedBy { it.name }
    }

    companion object {
        const val TYPE_IPP = "_ipp._tcp."
        const val TYPE_IPPS = "_ipps._tcp."
        const val TYPE_USCAN = "_uscan._tcp."
        const val TYPE_USCANS = "_uscans._tcp."
    }
}
