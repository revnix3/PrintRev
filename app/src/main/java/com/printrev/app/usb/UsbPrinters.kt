package com.printrev.app.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat

/** A printer on the USB cable that speaks IPP-over-USB (USB class 7, subclass 1, protocol 4). */
data class UsbPrinter(
    val name: String,
    /** usb://vvvv-pppp/serial, saved as the printer's URI. */
    val uri: String,
    val deviceName: String,
)

object UsbPrinters {
    const val CLASS_PRINTER = UsbConstants.USB_CLASS_PRINTER // 7
    const val SUBCLASS_PRINTER = 1
    const val PROTOCOL_IPP_USB = 4
    private const val ACTION_PERMISSION = "com.printrev.app.USB_PERMISSION"

    fun manager(context: Context): UsbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager

    /** IPP-over-USB interfaces of a device (printers usually offer two; one job at a time uses one). */
    fun ippInterfaces(device: UsbDevice): List<UsbInterface> =
        (0 until device.interfaceCount).map { device.getInterface(it) }.filter {
            it.interfaceClass == CLASS_PRINTER && it.interfaceSubclass == SUBCLASS_PRINTER && it.interfaceProtocol == PROTOCOL_IPP_USB
        }

    fun uriOf(device: UsbDevice, serial: String?): String =
        "usb://%04x-%04x/%s".format(device.vendorId, device.productId, serial?.takeIf { it.isNotBlank() } ?: "-")

    /** Reading the serial needs permission; without it the URI uses "-" and matches the first such device. */
    private fun serialOf(m: UsbManager, d: UsbDevice): String? =
        if (m.hasPermission(d)) runCatching { d.serialNumber }.getOrNull() else null

    fun list(context: Context): List<UsbPrinter> {
        val m = manager(context)
        return m.deviceList.values.filter { ippInterfaces(it).isNotEmpty() }.map { d ->
            val name = listOfNotNull(d.manufacturerName, d.productName).joinToString(" ").ifBlank { "USB printer %04x:%04x".format(d.vendorId, d.productId) }
            UsbPrinter(name, uriOf(d, serialOf(m, d)), d.deviceName)
        }
    }

    /** The plugged-in device a saved usb:// URI points at, or null when it isn't connected. */
    fun find(context: Context, uri: String): UsbDevice? {
        val m = manager(context)
        val rest = uri.removePrefix("usb://")
        val ids = rest.substringBefore('/')
        val serial = rest.substringAfter('/', "-")
        val candidates = m.deviceList.values.filter { "%04x-%04x".format(it.vendorId, it.productId) == ids && ippInterfaces(it).isNotEmpty() }
        if (serial == "-" || serial.isBlank()) return candidates.firstOrNull()
        return candidates.firstOrNull { serialOf(m, it) == serial } ?: candidates.singleOrNull()
    }

    /** Asks Android for access to the printer when needed, then calls [onResult] on the main thread. */
    fun withPermission(context: Context, p: UsbPrinter, onResult: (Boolean) -> Unit) {
        val m = manager(context)
        val device = m.deviceList[p.deviceName] ?: return onResult(false)
        if (m.hasPermission(device)) return onResult(true)
        val app = context.applicationContext
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                runCatching { app.unregisterReceiver(this) }
                onResult(intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) || m.hasPermission(device))
            }
        }
        ContextCompat.registerReceiver(app, receiver, IntentFilter(ACTION_PERMISSION), ContextCompat.RECEIVER_NOT_EXPORTED)
        val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val pi = PendingIntent.getBroadcast(app, 0, Intent(ACTION_PERMISSION).setPackage(app.packageName), flags)
        m.requestPermission(device, pi)
    }
}
