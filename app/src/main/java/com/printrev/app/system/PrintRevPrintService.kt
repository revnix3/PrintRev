package com.printrev.app.system

import android.net.Uri
import android.print.PrintAttributes
import android.print.PrinterCapabilitiesInfo
import android.print.PrinterId
import android.print.PrinterInfo
import android.printservice.PrintJob
import android.printservice.PrintService
import android.printservice.PrinterDiscoverySession
import com.printrev.app.R
import com.printrev.app.container
import com.printrev.app.print.PrintWorker
import com.printrev.app.render.Documents
import com.printrev.core.model.ColorMode
import com.printrev.core.model.DuplexMode
import com.printrev.core.model.JobStatus
import com.printrev.core.model.MediaSize
import com.printrev.core.model.PaperSizes
import com.printrev.core.model.QueueItem
import com.printrev.core.model.SavedPrinter
import com.printrev.core.model.ScaleMode
import com.printrev.core.model.SourceKind
import com.printrev.core.pages.PageRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.util.UUID

/**
 * "Print from anywhere": Android's own print system. Once the user turns PrintRev on under
 * Settings > Printing, every app's Print menu lists the saved printers ("PrintRev · G3410") and a
 * "PrintRev queue" entry. A job arrives as a PDF already laid out by the other app; it is copied into
 * the queue with the chosen paper, colour, copies, pages and two-sided setting, and the normal
 * PrintRev queue prints it (so calibration, tray loads, interruptions and the duplex wizard all apply).
 */
class PrintRevPrintService : PrintService() {

    override fun onCreatePrinterDiscoverySession(): PrinterDiscoverySession = Session()

    override fun onRequestCancelPrintJob(printJob: PrintJob) {
        if (!printJob.isCompleted && !printJob.isCancelled) printJob.cancel()
    }

    override fun onPrintJobQueued(printJob: PrintJob) {
        if (!printJob.isQueued) return
        printJob.start()
        val info = printJob.info
        val localId = printJob.info.printerId?.localId
        val data = printJob.document.data ?: run { printJob.fail(getString(R.string.ps_err_no_data)); return }
        val c = container
        c.scope.launch(Dispatchers.IO) {
            val result = runCatching {
                val dir = File(filesDir, "queue_files").apply { mkdirs() }
                val label = (info.label.ifBlank { "document" }).replace(Regex("[^\\p{L}\\p{N}._ -]"), "_").take(60)
                val f = File(dir, "${System.currentTimeMillis()}_$label.pdf")
                data.use { pfd -> FileInputStream(pfd.fileDescriptor).use { input -> f.outputStream().use { input.copyTo(it) } } }
                val uri = Uri.fromFile(f)
                val pages = Documents.open(this@PrintRevPrintService, uri, SourceKind.PDF, "application/pdf").use { it.pageCount }
                val printer = c.settings.value.printers.firstOrNull { it.id == localId }
                val base = printer?.defaultSettings ?: c.queue.value.batchSettings
                val attrs = info.attributes
                val media = attrs.mediaSize?.let { mediaFor(it, printer) } ?: base.media
                // Page ranges come 0-based from Android; ALL_PAGES means everything.
                val ranges = info.pages?.takeIf { r -> r.none { it == android.print.PageRange.ALL_PAGES } }
                val chosen = ranges?.flatMap { r -> (r.start..r.end).toList() }?.filter { it in 0 until pages }
                val settings = base.copy(
                    media = media,
                    // The other app already laid the page out at this paper size: print it as it is.
                    scaleMode = ScaleMode.FIT,
                    borderless = false,
                    nUp = 1,
                    placeZoom = 1.0, placeOffsetXmm = 0.0, placeOffsetYmm = 0.0,
                    copies = info.copies.coerceIn(1, 99),
                    pageRange = chosen?.let { PageRange.format(it, pages) } ?: "",
                    colorMode = if (attrs.colorMode == PrintAttributes.COLOR_MODE_MONOCHROME) ColorMode.MONOCHROME else ColorMode.COLOR,
                    duplex = when (attrs.duplexMode) {
                        PrintAttributes.DUPLEX_MODE_LONG_EDGE -> DuplexMode.MANUAL_LONG_EDGE
                        PrintAttributes.DUPLEX_MODE_SHORT_EDGE -> DuplexMode.MANUAL_SHORT_EDGE
                        else -> DuplexMode.OFF
                    },
                ).normalized()
                val item = QueueItem(UUID.randomUUID().toString(), uri.toString(), info.label.ifBlank { f.name }, "application/pdf", SourceKind.PDF, pages,
                    settings = settings, addedAt = System.currentTimeMillis(), status = JobStatus.WAITING)
                c.queue.update { q -> q.copy(items = q.items + item, printerId = printer?.id ?: q.printerId) }
                val startNow = printer != null && c.settings.value.systemJobsStartAtOnce
                if (startNow) {
                    c.queue.update { it.copy(paused = false) }
                    PrintWorker.startQueue(this@PrintRevPrintService)
                }
                Triple(settings.duplex != DuplexMode.OFF, startNow, printer)
            }
            withContext(Dispatchers.Main) {
                result.onSuccess { (twoSided, startNow, _) ->
                    // The job now lives in PrintRev's queue; Android's own job is done.
                    printJob.complete()
                    val msg = when {
                        twoSided -> R.string.ps_toast_duplex
                        startNow -> R.string.ps_toast_printing
                        else -> R.string.ps_toast_queued
                    }
                    android.widget.Toast.makeText(this@PrintRevPrintService, msg, android.widget.Toast.LENGTH_LONG).show()
                    if (twoSided) startActivity(AppActions.intent(this@PrintRevPrintService, AppActions.OPEN_DUPLEX).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }.onFailure { e ->
                    com.printrev.core.Diag.error("printservice", "job failed", e)
                    printJob.fail(getString(R.string.ps_err_copy))
                }
            }
        }
    }

    /** The saved size with the same dimensions (so its borderless/margins data applies), else a custom one. */
    private fun mediaFor(m: PrintAttributes.MediaSize, printer: SavedPrinter?): MediaSize {
        val wHmm = Math.round(m.widthMils * 2.54).toInt()
        val hHmm = Math.round(m.heightMils * 2.54).toInt()
        val known = (printer?.capabilities?.mediaSupported.orEmpty() + PaperSizes.ALL)
        fun close(a: MediaSize) = (kotlin.math.abs(a.widthHmm - wHmm) < 150 && kotlin.math.abs(a.heightHmm - hHmm) < 150) ||
            (kotlin.math.abs(a.widthHmm - hHmm) < 150 && kotlin.math.abs(a.heightHmm - wHmm) < 150)
        known.firstOrNull { it.keyword == m.id }?.let { return it }
        known.firstOrNull { close(it) }?.let { return it }
        return MediaSize("custom_${wHmm / 100}x${hHmm / 100}mm", minOf(wHmm, hHmm), maxOf(wHmm, hHmm))
    }

    private inner class Session : PrinterDiscoverySession() {
        override fun onStartPrinterDiscovery(priorityList: MutableList<PrinterId>) { publish() }
        override fun onStopPrinterDiscovery() {}
        override fun onValidatePrinters(printerIds: MutableList<PrinterId>) { publish() }
        override fun onStartPrinterStateTracking(printerId: PrinterId) { publish() }
        override fun onStopPrinterStateTracking(printerId: PrinterId) {}
        override fun onDestroy() {}

        private fun publish() {
            val printers = container.settings.value.printers
            val infos = printers.map { info(it) } + queueOnly()
            val stale = this.printers.map { it.id }.filter { id -> infos.none { it.id == id } }
            if (stale.isNotEmpty()) removePrinters(stale)
            addPrinters(infos)
        }

        private fun info(p: SavedPrinter): PrinterInfo {
            val id = generatePrinterId(p.id)
            return PrinterInfo.Builder(id, getString(R.string.ps_printer_name, p.name), PrinterInfo.STATUS_IDLE)
                .setDescription(p.capabilities?.makeAndModel ?: p.uri)
                .setCapabilities(caps(id, p))
                .build()
        }

        /** Holds the job in PrintRev's queue without printing (to edit it, or to print later on any printer). */
        private fun queueOnly(): PrinterInfo {
            val id = generatePrinterId(QUEUE_ONLY_ID)
            return PrinterInfo.Builder(id, getString(R.string.ps_queue_only), PrinterInfo.STATUS_IDLE)
                .setDescription(getString(R.string.ps_queue_only_desc))
                .setCapabilities(caps(id, null))
                .build()
        }

        private fun caps(id: PrinterId, p: SavedPrinter?): PrinterCapabilitiesInfo {
            val caps = p?.capabilities
            val sizes = caps?.mediaSupported?.takeIf { it.isNotEmpty() } ?: PaperSizes.ALL
            val default = caps?.mediaDefault?.let { d -> sizes.firstOrNull { it.keyword == d } } ?: sizes.firstOrNull { it.sameSizeAs(PaperSizes.A4) } ?: sizes.first()
            val b = PrinterCapabilitiesInfo.Builder(id)
            for (s in sizes.distinctBy { it.keyword }) {
                val mils = { hmm: Int -> Math.round(hmm / 2.54).toInt() }
                b.addMediaSize(PrintAttributes.MediaSize(s.keyword, PaperSizes.shortLabel(s), mils(s.widthHmm), mils(s.heightHmm)), s.keyword == default.keyword)
            }
            val dpi = caps?.rasterDpi(com.printrev.core.model.PrintQuality.NORMAL) ?: 300
            b.addResolution(PrintAttributes.Resolution("r$dpi", "$dpi dpi", dpi, dpi), true)
            val m = caps?.marginsFor(default, null)
            if (m != null) {
                val mils = { hmm: Int -> Math.round(hmm / 2.54).toInt() }
                b.setMinMargins(PrintAttributes.Margins(mils(m.left), mils(m.top), mils(m.right), mils(m.bottom)))
            } else b.setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            val mono = caps?.colorModes?.isNotEmpty() == true && caps.colorModes.none { it.contains("color") }
            if (mono) b.setColorModes(PrintAttributes.COLOR_MODE_MONOCHROME, PrintAttributes.COLOR_MODE_MONOCHROME)
            else b.setColorModes(PrintAttributes.COLOR_MODE_COLOR or PrintAttributes.COLOR_MODE_MONOCHROME, PrintAttributes.COLOR_MODE_COLOR)
            // Two-sided is offered even on printers without a duplexer: PrintRev walks the user through flipping the paper.
            b.setDuplexModes(PrintAttributes.DUPLEX_MODE_NONE or PrintAttributes.DUPLEX_MODE_LONG_EDGE or PrintAttributes.DUPLEX_MODE_SHORT_EDGE, PrintAttributes.DUPLEX_MODE_NONE)
            return b.build()
        }
    }

    companion object {
        const val QUEUE_ONLY_ID = "printrev_queue"
    }
}
