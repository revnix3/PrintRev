package com.printrev.app.print

import com.printrev.app.render.TestPages
import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfDocument
import android.net.Uri
import com.printrev.app.AppContainer
import com.printrev.app.render.Documents
import com.printrev.app.render.PrintableDocument
import com.printrev.app.render.SideRaster
import com.printrev.core.color.ByteLut
import com.printrev.core.duplex.PrintStep
import com.printrev.core.layout.Imposer
import com.printrev.core.layout.SheetFormat
import com.printrev.core.layout.SideSpec
import com.printrev.core.layout.SourcePage
import com.printrev.core.duplex.PageRef
import com.printrev.core.model.ColorMode
import com.printrev.core.model.DocumentFormats
import com.printrev.core.model.PrintSettings
import com.printrev.core.model.PrinterCapabilities
import com.printrev.core.model.PrinterIssue
import com.printrev.core.model.QueueItem
import com.printrev.core.model.SavedPrinter
import com.printrev.core.model.SourceKind
import com.printrev.core.model.SpecialLayout
import com.printrev.core.pages.PageRange
import com.printrev.core.raster.BlankRaster
import com.printrev.core.raster.PageRaster
import com.printrev.ipp.BorderlessStrategy
import com.printrev.ipp.IppException
import com.printrev.ipp.IppPrinterClient
import com.printrev.ipp.IppTransport
import com.printrev.ipp.JobOptions
import com.printrev.ipp.PwgEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.net.URI
import java.util.Locale

/** What the UI shows while a job runs. */
data class Progress(
    val itemName: String,
    val sidesSent: Int,
    val sidesTotal: Int,
    val issues: List<PrinterIssue> = emptyList(),
    val printerMessage: String? = null,
)

/** A document set ready to print: opened files, their pages laid out on sides, and the sheet format. */
class PreparedJob(
    val docs: List<PrintableDocument>,
    /** Sides per planned file (one entry per queue item, or one for an auto-packed group). */
    val sidesByFile: List<List<SideSpec>>,
    val fmt: SheetFormat,
    val settings: PrintSettings,
    val format: String,
    val lut: ByteLut?,
) : Closeable {
    val totalSides: Int get() = sidesByFile.sumOf { it.size }
    fun raster(ref: PageRef?, rotate180: Boolean): PageRaster =
        if (ref == null) BlankRaster(fmt.widthPx, fmt.heightPx)
        else SideRaster(sidesByFile[ref.file][ref.page], fmt, { docs[it] }, rotate180, settings.mirror, lut, settings.watermarkText)
    override fun close() { docs.forEach { runCatching { it.close() } } }
}

class PrintEngine(private val context: Context, private val c: AppContainer) {

    /** Network printers are reached at their URI; a cable printer through a local bridge (see [UsbBridge]). */
    fun client(printer: SavedPrinter): IppPrinterClient {
        val uri = if (printer.isUsb) URI("ipp://127.0.0.1:" + com.printrev.app.usb.UsbBridge.portFor(context, printer.uri) + "/ipp/print")
        else URI(printer.uri)
        return IppPrinterClient(uri, IppTransport(c.tofu))
    }

    fun printer(id: String?): SavedPrinter? {
        val s = c.settings.value
        return s.printers.firstOrNull { it.id == (id ?: s.defaultPrinterId) } ?: s.printers.firstOrNull()
    }

    /** Reads capabilities from the printer and stores them with the saved printer. */
    suspend fun refreshCapabilities(printer: SavedPrinter): PrinterCapabilities = withContext(Dispatchers.IO) {
        val caps = client(printer).getCapabilities()
        c.settings.update { s -> s.copy(printers = s.printers.map { if (it.id == printer.id) it.copy(capabilities = caps, lastSeen = System.currentTimeMillis()) else it }) }
        caps
    }

    fun effectiveSettings(item: QueueItem?): PrintSettings = (item?.settings ?: c.queue.value.batchSettings).normalized()

    private val rtl: Boolean get() = Locale.getDefault().language == "ar"

    /**
     * Opens [items] and lays them out. With AUTO_PACK all pictures are packed together as one file.
     * Borderless is only kept when the printer reports zero margins for that paper size.
     */
    fun prepare(items: List<QueueItem>, settingsIn: PrintSettings, caps: PrinterCapabilities): PreparedJob {
        val borderless = settingsIn.borderless && caps.supportsBorderless(settingsIn.media, settingsIn.mediaType)
        val mediaType = caps.matchMediaType(settingsIn.mediaType)
        if (settingsIn.borderless && !borderless) com.printrev.core.Diag.log("print", "borderless switched off: not offered for ${settingsIn.media.keyword} on ${settingsIn.mediaType}")
        val settings = settingsIn.copy(borderless = borderless, mediaType = mediaType)
        val dpi = caps.rasterDpi(settings.quality)
        val fmt = SheetFormat.of(settings.media, caps.marginsFor(settings.media, settings.mediaType), dpi, borderless, settings.customMarginMm)
        val docs = ArrayList<PrintableDocument>()
        try {
            val pagesByFile = items.mapIndexed { fi, item ->
                val doc = Documents.open(context, Uri.parse(item.uri), item.kind, item.mimeType, item.password)
                docs += doc
                val chosen = PageRange.select(settings.pageRange, doc.pageCount, settings.pageSubset, settings.reverseOrder)
                chosen.map { p -> val (w, h) = doc.pageSizeMm(p); SourcePage(PageRef(fi, p), w, h) }
            }
            val sidesByFile = if (settings.special == SpecialLayout.AUTO_PACK) listOf(Imposer.impose(pagesByFile.flatten(), settings, fmt, rtl))
            else pagesByFile.map { Imposer.impose(it, settings, fmt, rtl) }
            val singlePhoto = items.size == 1 && items[0].kind == SourceKind.IMAGE && settings.nUp == 1 && settings.special == SpecialLayout.NONE
            val format = caps.chooseFormat(singlePhoto) ?: DocumentFormats.PDF
            val profile = c.settings.value.colorProfiles.firstOrNull { it.id == settings.colorProfileId }
                ?: c.settings.value.profileFor(c.queue.value.printerId ?: c.settings.value.defaultPrinterId, settings.mediaType, settings.quality)
            // Colour test pages already carry the adjustments being tried; a saved profile on top would count twice.
            val testing = items.all { it.kind == SourceKind.TEST_PAGE && TestPages.isCalibration(it.uri) }
            val lut = if (settings.colorMode == ColorMode.COLOR && !testing) profile?.takeIf { !it.adjustments.isNeutral }?.lut()?.toByteLut() else null
            return PreparedJob(docs, sidesByFile, fmt, settings, format, lut)
        } catch (e: Throwable) {
            docs.forEach { runCatching { it.close() } }
            throw e
        }
    }

    /** Works out (once) how this printer wants borderless requested, using Validate-Job (no paper used). */
    private fun borderlessStrategy(printer: SavedPrinter, client: IppPrinterClient, base: JobOptions): BorderlessStrategy {
        // The standard IPP request (media-col with zero margins) is what Mopria printers such as the G3410 expect.
        // The keyword variants are CUPS conventions; the G3410 accepted them in Validate-Job but aborted the job.
        if (printer.capabilities?.mediaColDatabase?.isNotEmpty() == true) return BorderlessStrategy.MEDIA_COL_ZERO_MARGINS
        BorderlessStrategy.parse(printer.borderlessStrategy)?.let { return it }
        val found = try { client.probeBorderless(base) } catch (e: IppException) { null } ?: BorderlessStrategy.MEDIA_COL_ZERO_MARGINS
        c.settings.update { s -> s.copy(printers = s.printers.map { if (it.id == printer.id) it.copy(borderlessStrategy = found.name) else it }) }
        return found
    }

    private fun jobOptions(job: PreparedJob, name: String, format: String): JobOptions {
        val s = job.settings
        return JobOptions(
            jobName = name,
            documentFormat = format,
            media = s.media,
            mediaType = s.mediaType,
            mediaSource = s.mediaSource,
            borderless = s.borderless,
            quality = s.quality,
            colorMode = s.colorMode,
            // The raster is already exactly the paper size; asking the printer to scale only invites a refusal.
            printScaling = null,
        )
    }

    /**
     * Sends [refs] (sides of [job]) as one printer job and waits until the printer reports it finished.
     * Returns how many sides the printer accepted. JPEG-only printers get one job per side.
     */
    suspend fun sendSides(
        printer: SavedPrinter,
        job: PreparedJob,
        name: String,
        refs: List<Pair<PageRef?, Boolean>>,
        onProgress: (Progress) -> Unit,
    ): Int = withContext(Dispatchers.IO) {
        if (refs.isEmpty()) return@withContext 0
        val client = client(printer)
        com.printrev.core.Diag.log("print", "job '$name' to ${printer.uri}: ${refs.size} sides, format=${job.format}, ${job.fmt.widthPx}x${job.fmt.heightPx} px at ${job.fmt.dpi} dpi, " +
            "media=${job.settings.media.keyword} type=${job.settings.mediaType} quality=${job.settings.quality} color=${job.settings.colorMode} borderless=${job.settings.borderless}")
        var opts = jobOptions(job, name, job.format)
        if (opts.borderless) opts = opts.copy(borderlessStrategy = borderlessStrategy(printer, client, opts))
        onProgress(Progress(name, 0, refs.size))
        when (job.format) {
            DocumentFormats.PWG_RASTER -> {
                val color = job.settings.colorMode == ColorMode.COLOR
                val res = client.print(opts) { out ->
                    // Each side is rendered only when the encoder reaches it, and closed by the encoder once sent.
                    val seq = refs.asSequence().map { r -> job.raster(r.first, r.second) }
                    PwgEncoder.write(out, seq, job.fmt.dpi, color, job.settings.quality, job.settings.mediaType, job.settings.media.keyword) { sent ->
                        onProgress(Progress(name, sent, refs.size))
                    }
                }
                waitForJob(client, res.jobId, name, refs.size, onProgress)
            }
            DocumentFormats.JPEG -> {
                for ((i, r) in refs.withIndex()) {
                    val bytes = sideBitmap(job, r.first, r.second, 300).let { bmp ->
                        ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it); bmp.recycle() }.toByteArray()
                    }
                    val res = client.print(opts) { it.write(bytes) }
                    waitForJob(client, res.jobId, name, refs.size, onProgress, i)
                    onProgress(Progress(name, i + 1, refs.size))
                }
            }
            else -> {
                val pdf = buildPdf(job, refs)
                val res = client.print(opts.copy(documentFormat = DocumentFormats.PDF)) { it.write(pdf) }
                waitForJob(client, res.jobId, name, refs.size, onProgress)
            }
        }
        refs.size
    }

    private fun sideBitmap(job: PreparedJob, ref: PageRef?, rotate: Boolean, maxDpi: Int): Bitmap {
        val raster = job.raster(ref, rotate)
        val scale = minOf(1f, maxDpi.toFloat() / job.fmt.dpi)
        return try {
            (raster as? SideRaster)?.toBitmap(scale) ?: Bitmap.createBitmap(
                (job.fmt.widthPx * scale).toInt().coerceAtLeast(1), (job.fmt.heightPx * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888,
            ).apply { eraseColor(android.graphics.Color.WHITE) }
        } finally { (raster as? Closeable)?.close() }
    }

    /** Last resort for printers without PWG raster or JPEG: a PDF whose pages are the rendered sides. */
    private fun buildPdf(job: PreparedJob, refs: List<Pair<PageRef?, Boolean>>): ByteArray {
        val doc = PdfDocument()
        val wPt = (job.settings.media.widthMm / 25.4 * 72).toInt()
        val hPt = (job.settings.media.heightMm / 25.4 * 72).toInt()
        try {
            refs.forEachIndexed { i, r ->
                val page = doc.startPage(PdfDocument.PageInfo.Builder(wPt, hPt, i + 1).create())
                val bmp = sideBitmap(job, r.first, r.second, 200)
                page.canvas.drawBitmap(bmp, null, android.graphics.RectF(0f, 0f, wPt.toFloat(), hPt.toFloat()), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                bmp.recycle()
                doc.finishPage(page)
            }
            return ByteArrayOutputStream().also { doc.writeTo(it) }.toByteArray()
        } finally { doc.close() }
    }

    /** Polls the job (and the printer, for paper/ink problems) until it completes, fails or is cancelled. */
    private suspend fun waitForJob(client: IppPrinterClient, jobId: Int, name: String, total: Int, onProgress: (Progress) -> Unit, done: Int = total) {
        if (jobId <= 0) return
        try {
            while (true) {
                delay(2000)
                val st = try { client.jobStatus(jobId) } catch (e: IppException) { if (e.userKey == "not_found") return else throw e }
                val printerReasons = try { client.getState().second } catch (_: Exception) { emptyList() }
                val issues = PrinterIssue.from(printerReasons)
                com.printrev.core.Diag.log("print", "job $jobId state=${st.state} reasons=${st.reasons} impressions=${st.impressionsCompleted} printer=$printerReasons")
                onProgress(Progress(name, done, total, issues))
                if (st.isFinished) {
                    if (!st.isSuccess) throw IppException(if (st.state == 7) "job_canceled" else "job_aborted", "Job $jobId ended in state ${st.state} ${st.reasons}")
                    return
                }
            }
        } catch (e: CancellationException) {
            withContext(kotlinx.coroutines.NonCancellable) { runCatching { client.cancel(jobId) } }
            throw e
        }
    }

    /** Sends one duplex pass: steps with page == null are blank sides that only feed the sheet through. */
    suspend fun sendDuplexPass(printer: SavedPrinter, job: PreparedJob, name: String, steps: List<PrintStep>, onProgress: (Progress) -> Unit): Int =
        sendSides(printer, job, name, steps.map { it.page to (it.rotation == 180) }, onProgress)
}
