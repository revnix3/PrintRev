package com.printrev.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.printrev.app.data.HistoryStore
import com.printrev.app.data.JsonStore
import com.printrev.app.data.DuplexSession
import com.printrev.app.discovery.PrinterDiscovery
import com.printrev.app.print.PrintEngine
import com.printrev.core.model.AppSettings
import com.printrev.core.model.QueueState
import com.printrev.core.model.ScanStack
import com.printrev.ipp.TofuTrust
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/**
 * Manual dependency container (kept deliberately small instead of Hilt so the project has fewer moving
 * parts). Everything is local: no accounts, no analytics, no network calls except to the printer.
 */
class AppContainer(val app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = JsonStore(app, "settings.json", AppSettings.serializer(), AppSettings(presets = AppSettings.defaultPresets()))
    val queue = JsonStore(app, "queue.json", QueueState.serializer(), QueueState())
    val duplex = JsonStore(app, "duplex_session.json", DuplexSession.serializer(), DuplexSession())
    val history = HistoryStore(app)
    val scans = JsonStore(app, "scan_stack.json", ScanStack.serializer(), ScanStack())
    val pins = JsonStore(app, "tls_pins.json", MapSerializer(String.serializer(), String.serializer()), emptyMap())
    val tofu = TofuTrust(pins.value.toMutableMap()) { host, pin -> pins.update { it + (host to pin) } }
    val printerDb = com.printrev.app.data.AssetPrinterDb.load(app)
    val discovery = PrinterDiscovery(app)
    val engine = PrintEngine(app, this)
}

class PrintRevApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        com.printrev.app.data.DiagFile.install(this)
        container = AppContainer(this)
        val fontCache = HashMap<com.printrev.app.render.TextFont, android.graphics.Typeface?>()
        com.printrev.app.render.EditFonts.resolve = { f ->
            synchronized(fontCache) {
                fontCache.getOrPut(f) {
                    val res = when (f) {
                        com.printrev.app.render.TextFont.PLEX -> R.font.plex_arabic_regular
                        com.printrev.app.render.TextFont.NASKH -> R.font.naskh_var
                        com.printrev.app.render.TextFont.TAJAWAL -> R.font.tajawal_regular
                        com.printrev.app.render.TextFont.LEMONADA -> R.font.lemonada_var
                        com.printrev.app.render.TextFont.MARHEY -> R.font.marhey_var
                        else -> 0
                    }
                    if (res == 0) null else runCatching { androidx.core.content.res.ResourcesCompat.getFont(this, res) }.getOrNull()
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_PRINT, getString(R.string.channel_print), NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ACTION, getString(R.string.channel_action), NotificationManager.IMPORTANCE_HIGH))
        }
        // Home-screen widget follows the queue and the chosen printer.
        container.scope.launch {
            container.queue.flow.map { q -> Triple(q.items.map { it.status }, q.printerId, q.paused) }
                .distinctUntilChanged()
                .collect { com.printrev.app.system.QueueWidget.updateAll(this@PrintRevApp) }
        }
        com.printrev.app.system.MaintenanceWorker.schedule(this)
        // A cable printer that is unplugged ends its bridge; the next print opens a new one.
        val detach = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context, intent: android.content.Intent) {
                com.printrev.app.usb.UsbBridge.closeAll()
            }
        }
        androidx.core.content.ContextCompat.registerReceiver(
            this, detach, android.content.IntentFilter(android.hardware.usb.UsbManager.ACTION_USB_DEVICE_DETACHED),
            androidx.core.content.ContextCompat.RECEIVER_EXPORTED,
        )
    }

    companion object {
        const val CHANNEL_PRINT = "print_progress"
        const val CHANNEL_ACTION = "print_action"
    }
}

val android.content.Context.container: AppContainer get() = (applicationContext as PrintRevApp).container
