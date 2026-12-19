package com.printrev.app.usb

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import com.printrev.core.Diag
import com.printrev.core.net.HttpFraming
import com.printrev.ipp.IppException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * IPP-over-USB: the printer speaks plain HTTP over a pair of bulk endpoints. The bridge listens on
 * 127.0.0.1 and relays one HTTP exchange at a time to the cable, so the normal IPP client works unchanged.
 * One bridge per printer URI; it ends when the cable is unplugged or the device stops answering.
 */
class UsbBridge private constructor(
    val uri: String,
    private val conn: UsbDeviceConnection,
    private val intf: UsbInterface,
    inEp: UsbEndpoint,
    outEp: UsbEndpoint,
) {
    private val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = server.localPort
    @Volatile var closed = false; private set
    private val devIn = BulkIn(conn, inEp)
    private val devOut = BulkOut(conn, outEp)

    init {
        thread(name = "usb-bridge", isDaemon = true) {
            try {
                while (!closed) {
                    val s = server.accept()
                    serve(s)
                }
            } catch (e: IOException) {
                if (!closed) Diag.log("usb", "bridge stopped: ${e.message}")
            } finally { close() }
        }
    }

    /** Requests are handled one after another: the printer can't take two over one interface. */
    private fun serve(s: Socket) {
        s.use { sock ->
            sock.soTimeout = 120_000
            sock.tcpNoDelay = true
            val inp = sock.getInputStream().buffered()
            val out = sock.getOutputStream().buffered()
            try {
                while (HttpFraming.relayExchange(inp, out, devIn, devOut, closeClient = true)) { /* next request */ }
            } catch (e: IOException) {
                Diag.log("usb", "exchange failed: ${e.message}")
                devIn.drain()
            }
        }
    }

    fun close() {
        if (closed) return
        closed = true
        runCatching { server.close() }
        runCatching { conn.releaseInterface(intf) }
        runCatching { conn.close() }
        synchronized(bridges) { if (bridges[uri] === this) bridges.remove(uri) }
    }

    private class BulkIn(private val conn: UsbDeviceConnection, private val ep: UsbEndpoint) : InputStream() {
        private val buf = ByteArray(maxOf(ep.maxPacketSize, 512) * 32)
        private var pos = 0; private var len = 0
        private fun fill(timeoutMs: Int = 60_000): Boolean {
            var waited = 0
            while (true) {
                val n = conn.bulkTransfer(ep, buf, buf.size, 2_000)
                if (n > 0) { pos = 0; len = n; return true }
                waited += 2_000
                if (waited >= timeoutMs) throw IOException("Printer didn't answer over USB")
            }
        }
        override fun read(): Int { if (pos >= len) fill(); return buf[pos++].toInt() and 0xff }
        override fun read(b: ByteArray, off: Int, l: Int): Int {
            if (l == 0) return 0
            if (pos >= len) fill()
            val n = minOf(l, len - pos)
            System.arraycopy(buf, pos, b, off, n); pos += n
            return n
        }
        /** Throws away whatever the printer still had queued after a failed exchange. */
        fun drain() { pos = 0; len = 0; repeat(8) { if (conn.bulkTransfer(ep, buf, buf.size, 200) <= 0) return } }
    }

    private class BulkOut(private val conn: UsbDeviceConnection, private val ep: UsbEndpoint) : OutputStream() {
        private val buf = ByteArray(16 * 1024); private var n = 0
        override fun write(b: Int) { if (n == buf.size) flush(); buf[n++] = b.toByte() }
        override fun write(b: ByteArray, off: Int, l: Int) {
            var o = off; var r = l
            while (r > 0) { if (n == buf.size) flush(); val k = minOf(r, buf.size - n); System.arraycopy(b, o, buf, n, k); n += k; o += k; r -= k }
        }
        override fun flush() {
            var o = 0
            while (o < n) {
                val sent = conn.bulkTransfer(ep, buf, o, n - o, 30_000)
                if (sent < 0) throw IOException("USB write failed")
                o += sent
            }
            n = 0
        }
    }

    companion object {
        private val bridges = HashMap<String, UsbBridge>()

        /** The local port for a cable printer, starting the bridge when needed. Throws an [IppException] the UI understands. */
        fun portFor(context: Context, uri: String): Int = synchronized(bridges) {
            bridges[uri]?.takeIf { !it.closed }?.let { return it.port }
            val m = UsbPrinters.manager(context)
            val dev = UsbPrinters.find(context, uri) ?: throw IppException("usb_unplugged", "USB printer not connected")
            if (!m.hasPermission(dev)) throw IppException("usb_permission", "No permission for USB printer")
            val conn = m.openDevice(dev) ?: throw IppException("usb_unplugged", "Couldn't open USB printer")
            for (intf in UsbPrinters.ippInterfaces(dev)) {
                val eps = (0 until intf.endpointCount).map { intf.getEndpoint(it) }.filter { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK }
                val inEp = eps.firstOrNull { it.direction == UsbConstants.USB_DIR_IN } ?: continue
                val outEp = eps.firstOrNull { it.direction == UsbConstants.USB_DIR_OUT } ?: continue
                if (!conn.claimInterface(intf, true)) continue
                // Interfaces with alternate settings: select this one (setInterface sends SET_INTERFACE).
                runCatching { conn.setInterface(intf) }
                val b = UsbBridge(uri, conn, intf, inEp, outEp)
                bridges[uri] = b
                Diag.log("usb", "bridge for $uri on port ${b.port}, interface ${intf.id}/${intf.alternateSetting}")
                return b.port
            }
            conn.close()
            throw IppException("usb_busy", "USB printer interface busy")
        }

        /** Ends every bridge (cable unplugged). */
        fun closeAll() { synchronized(bridges) { bridges.values.toList() }.forEach { it.close() } }
    }
}
