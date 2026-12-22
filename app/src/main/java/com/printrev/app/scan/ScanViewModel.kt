package com.printrev.app.scan

import android.app.Application
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.printrev.app.container
import com.printrev.app.ui.UiMessage
import com.printrev.core.model.ScanColor
import com.printrev.core.model.ScanPage
import com.printrev.core.model.ScanSettings
import com.printrev.core.model.SavedPrinter
import com.printrev.core.model.ScannerInfo
import com.printrev.scan.ScanException
import com.printrev.scan.Scanners
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What the scan tab knows about the scanner of the selected printer. */
sealed class ScannerState {
    object NoPrinter : ScannerState()
    object Checking : ScannerState()
    data class Ready(val printer: SavedPrinter, val info: ScannerInfo) : ScannerState()
    data class NotFound(val printer: SavedPrinter) : ScannerState()
}

/** Long-running work shown on screen; [what] picks the label. */
enum class ScanWork { SCANNING, IMPORTING, EXPORTING, PRINTING, COPYING }

class ScanViewModel(app: Application) : AndroidViewModel(app) {
    private val c = app.container
    val stack = c.scans.flow

    private val _checking = MutableStateFlow(false)
    val checking: StateFlow<Boolean> get() = _checking
    private val _work = MutableStateFlow<ScanWork?>(null)
    val work: StateFlow<ScanWork?> get() = _work
    private val _message = MutableStateFlow<UiMessage?>(null)
    val message: StateFlow<UiMessage?> get() = _message
    fun consumeMessage() { _message.value = null }
    private fun say(key: String, detail: String? = null) { _message.value = UiMessage(key, detail) }

    fun printer(): SavedPrinter? {
        val id = c.queue.value.printerId ?: c.settings.value.defaultPrinterId
        return c.settings.value.printers.firstOrNull { it.id == id }
    }

    fun state(checking: Boolean): ScannerState {
        val p = printer() ?: return ScannerState.NoPrinter
        p.scanner?.let { return ScannerState.Ready(p, it) }
        return if (checking || p.scannerCheckedAt == 0L) ScannerState.Checking else ScannerState.NotFound(p)
    }

    /** Looks for the scanner of the selected printer. Without [force], only when never checked or a minute has passed. */
    fun detect(force: Boolean = false) {
        val p = printer() ?: return
        // A cable printer has no network address to look for a scanner at (scan over USB isn't supported yet).
        if (p.isUsb) return
        if (_checking.value) return
        if (!force && (p.scanner != null || System.currentTimeMillis() - p.scannerCheckedAt < 60_000)) return
        val host = try { URI(p.uri).host?.trim('[', ']') } catch (_: Exception) { null } ?: return
        _checking.value = true
        viewModelScope.launch {
            // Listen briefly for the printer's own scan advertisement (exact eSCL address), then probe.
            val wasRunning = c.discovery.running
            c.discovery.start()
            var hint: String? = null
            for (i in 0 until 8) { hint = c.discovery.esclFor(host); if (hint != null) break; kotlinx.coroutines.delay(500) }
            if (!wasRunning) c.discovery.stop()
            com.printrev.core.Diag.log("scan", "looking for scanner on $host (printer ${p.uri}), mDNS hint=$hint")
            val info = withContext(Dispatchers.IO) {
                try { Scanners.probe(host, esclHint = hint) } catch (e: Exception) { com.printrev.core.Diag.error("scan", "probe", e); null }
            }
            c.settings.update { s -> s.copy(printers = s.printers.map { if (it.id == p.id) it.copy(scanner = info, scannerCheckedAt = System.currentTimeMillis()) else it }) }
            _checking.value = false
            if (info != null) say("scanner_found") else if (force) say("err_scan_not_found")
        }
    }

    fun updateSettings(f: (ScanSettings) -> ScanSettings) = c.scans.update { it.copy(settings = f(it.settings)) }
    fun setTwoSided(on: Boolean) = c.scans.update { it.copy(twoSidedOriginal = on) }

    /** Side label of the next page when scanning a two-sided original. */
    fun nextSide(): String? = c.scans.value.let { if (!it.twoSidedOriginal) null else if (it.pages.size % 2 == 0) "front" else "back" }

    /** Scans one page from the glass into the stack. */
    fun scan() {
        val info = printer()?.scanner ?: run { say("err_scan_not_found"); return }
        if (_work.value != null) return
        _work.value = ScanWork.SCANNING
        viewModelScope.launch {
            try {
                val s = c.scans.value.settings
                val page = withContext(Dispatchers.IO) {
                    val img = Scanners.open(info).scan(s)
                    ScanImages.saveScanned(getApplication(), img.bytes, img.dpi, s.color)
                }
                addPage(page)
            } catch (e: ScanException) {
                com.printrev.core.Diag.error("scan", "scan failed (${e.key})", e)
                say("err_scan_" + e.key, e.message)
            } catch (e: OutOfMemoryError) {
                say("err_scan_memory")
            } catch (e: Exception) {
                com.printrev.core.Diag.error("scan", "scan failed", e)
                say("err_scan_failed", e.message)
            } finally { _work.value = null }
        }
    }

    private fun nextSideFor(st: com.printrev.core.model.ScanStack) = if (!st.twoSidedOriginal) null else if (st.pages.size % 2 == 0) "front" else "back"

    /** Adds photos (camera or gallery) to the stack, for when the scanner can't be reached or for loose pages. */
    fun importImages(uris: List<Uri>, source: String) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            // A scan or a save may still be running; the photos wait for it instead of hiding its progress.
            _work.first { it == null }
            _work.value = ScanWork.IMPORTING
            var failed = 0
            for (u in uris) {
                try {
                    val page = withContext(Dispatchers.IO) { ScanImages.importImage(getApplication(), u, source) }
                    addPage(page)
                } catch (e: Throwable) { failed++ }
            }
            _work.value = null
            if (failed > 0) say("err_import", failed.toString())
        }
    }

    /** One filter for every page of the stack, and for the pages still to come. */
    fun setFilter(f: com.printrev.core.scan.DocFilter) {
        c.scans.update { st -> st.copy(filter = f, pages = st.pages.map { it.copy(filter = f) }) }
        autoSavePdf()
    }

    fun rotate(id: String) {
        c.scans.update { st -> st.copy(pages = st.pages.map { if (it.id == id) it.copy(rotation = (it.rotation + 90) % 360) else it }) }
        autoSavePdf()
    }

    fun move(id: String, delta: Int) {
        c.scans.update { st ->
            val i = st.pages.indexOfFirst { it.id == id }
            val j = i + delta
            if (i < 0 || j !in st.pages.indices) st else st.copy(pages = st.pages.toMutableList().apply { add(j, removeAt(i)) })
        }
        autoSavePdf()
    }

    fun remove(id: String) {
        val page = c.scans.value.pages.firstOrNull { it.id == id } ?: return
        c.scans.update { st -> st.copy(pages = st.pages.filterNot { it.id == id }) }
        ScanImages.delete(page)
        autoSavePdf()
    }

    /** Empties the stack. A file already auto-saved stays in its folder; the next scan starts a new one. */
    fun clear() {
        val pages = c.scans.value.pages
        c.scans.update { it.copy(pages = emptyList(), autoSaveDocUri = null) }
        pages.forEach { ScanImages.delete(it) }
    }

    // ---------------- adding pages and auto-save ----------------

    private suspend fun addPage(page: ScanPage) {
        val st = c.scans.update { st -> st.copy(pages = st.pages + page.copy(side = nextSideFor(st), filter = st.filter)) }
        val cfg = c.settings.value.scanAutoSave
        if (!cfg.enabled) return
        try {
            withContext(Dispatchers.IO) {
                if (cfg.format == com.printrev.core.model.AutoSaveFormat.JPEG) ScanAutoSaver.saveJpeg(getApplication(), cfg, page, st.pages.size)
                else savePdfNow()
            }
        } catch (e: Exception) {
            com.printrev.core.Diag.error("scan", "auto-save failed", e)
            say("err_autosave", e.message)
        }
    }

    private var autoSaveJob: kotlinx.coroutines.Job? = null

    /** PDF auto-save after a page was turned, moved or removed (a newer change replaces a pending one). */
    private fun autoSavePdf() {
        val cfg = c.settings.value.scanAutoSave
        if (!cfg.enabled || cfg.format != com.printrev.core.model.AutoSaveFormat.PDF || c.scans.value.autoSaveDocUri == null) return
        autoSaveJob?.cancel()
        autoSaveJob = viewModelScope.launch(Dispatchers.IO) {
            kotlinx.coroutines.delay(800)
            try { savePdfNow() } catch (e: Exception) { withContext(Dispatchers.Main) { say("err_autosave", e.message) } }
        }
    }

    private fun savePdfNow() {
        val st = c.scans.value
        if (st.pages.isEmpty()) return
        val uri = ScanAutoSaver.savePdf(getApplication(), c.settings.value.scanAutoSave, st)
        if (uri != st.autoSaveDocUri) c.scans.update { it.copy(autoSaveDocUri = uri) }
    }

    // ---------------- camera document scan ----------------

    private val _capture = MutableStateFlow<DocCapture?>(null)
    /** A camera photo waiting for its corners to be checked. */
    val capture: StateFlow<DocCapture?> get() = _capture

    /** A photo from the camera: find the page and open the corner editor. */
    fun startDocCapture(uri: Uri) {
        viewModelScope.launch {
            _work.first { it == null }
            _work.value = ScanWork.IMPORTING
            try {
                _capture.value = withContext(Dispatchers.Default) { DocScan.capture(getApplication(), uri) }
            } catch (e: Throwable) {
                com.printrev.core.Diag.error("scan", "camera capture", e)
                say("err_import", "1")
            } finally { _work.value = null }
        }
    }

    fun setCaptureFilter(f: com.printrev.core.scan.DocFilter) { _capture.value = _capture.value?.copy(filter = f) }

    /** Keeps the photo: straightened with [quad] and cleaned with its filter, it joins the stack. */
    fun finishDocCapture(quad: com.printrev.core.scan.Quad) {
        val cap = _capture.value ?: return
        _capture.value = null
        _work.value = ScanWork.IMPORTING
        viewModelScope.launch {
            try {
                val page = withContext(Dispatchers.Default) { DocScan.finish(getApplication(), cap, quad, cap.filter) }
                addPage(page)
            } catch (e: OutOfMemoryError) {
                say("err_scan_memory")
            } catch (e: Throwable) {
                com.printrev.core.Diag.error("scan", "straighten", e)
                say("err_import", "1")
            } finally { _work.value = null }
        }
    }

    fun cancelDocCapture() { _capture.value?.let { DocScan.discard(it) }; _capture.value = null }

    fun defaultFileName(): String = "Scan_" + SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.ROOT).format(Date()) + ".pdf"

    /** Writes the stack as a PDF to a place the user chose (Storage Access Framework). */
    fun exportPdf(target: Uri) {
        val pages = c.scans.value.pages.takeIf { it.isNotEmpty() } ?: return
        _work.value = ScanWork.EXPORTING
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(target, "w")?.use { ScanImages.writePdf(pages, it, "Scan") }
                        ?: throw IllegalStateException("cannot write")
                }
                say("pdf_saved")
            } catch (e: Throwable) { say("err_export", e.message) } finally { _work.value = null }
        }
    }

    /** Makes a PDF in the app's cache and hands back a shareable content:// address. */
    fun pdfForSharing(onReady: (Uri) -> Unit) {
        val pages = c.scans.value.pages.takeIf { it.isNotEmpty() } ?: return
        _work.value = ScanWork.EXPORTING
        viewModelScope.launch {
            try {
                val uri = withContext(Dispatchers.IO) {
                    val app = getApplication<Application>()
                    val dir = File(app.cacheDir, "exports").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
                    val f = File(dir, defaultFileName())
                    f.outputStream().use { ScanImages.writePdf(pages, it, "Scan") }
                    FileProvider.getUriForFile(app, app.packageName + ".files", f)
                }
                onReady(uri)
            } catch (e: Throwable) { say("err_export", e.message) } finally { _work.value = null }
        }
    }

    /** Saves every page as a JPEG in Pictures/PrintRev (Android 10+: no permission needed). */
    fun saveImagesToGallery() {
        val pages = c.scans.value.pages.takeIf { it.isNotEmpty() } ?: return
        if (Build.VERSION.SDK_INT < 29) { say("err_gallery_old_android"); return }
        _work.value = ScanWork.EXPORTING
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val cr = getApplication<Application>().contentResolver
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date())
                    pages.forEachIndexed { i, p ->
                        val values = ContentValues().apply {
                            put(MediaStore.Images.Media.DISPLAY_NAME, "Scan_${stamp}_${i + 1}.jpg")
                            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/PrintRev")
                            put(MediaStore.Images.Media.IS_PENDING, 1)
                        }
                        val uri = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: throw IllegalStateException("insert")
                        cr.openOutputStream(uri)?.use { it.write(ScanImages.pageJpeg(p)) }
                        cr.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
                    }
                }
                say("images_saved", pages.size.toString())
            } catch (e: Throwable) { say("err_export", e.message) } finally { _work.value = null }
        }
    }

    /** Builds the PDF that will be printed, in the queue's own folder so it survives until printed. */
    fun pdfForPrinting(pages: List<ScanPage> = c.scans.value.pages, onReady: (File, Int) -> Unit) {
        if (pages.isEmpty()) return
        _work.value = ScanWork.PRINTING
        viewModelScope.launch {
            try {
                val f = withContext(Dispatchers.IO) {
                    val dir = File(getApplication<Application>().filesDir, "queue_files").apply { mkdirs() }
                    File(dir, System.currentTimeMillis().toString() + "_" + defaultFileName()).also { f -> f.outputStream().use { ScanImages.writePdf(pages, it, "Scan") } }
                }
                onReady(f, pages.size)
            } catch (e: Throwable) { say("err_export", e.message) } finally { _work.value = null }
        }
    }

    /** Quick copy: scans the glass once and hands the page straight to printing; nothing is added to the stack. */
    fun quickCopy(onReady: (File) -> Unit) {
        val info = printer()?.scanner ?: run { say("err_scan_not_found"); return }
        if (_work.value != null) return
        _work.value = ScanWork.COPYING
        viewModelScope.launch {
            try {
                val s = c.scans.value.settings.let { if (it.color == ScanColor.BW) it.copy(color = ScanColor.GRAY) else it }.copy(dpi = 300)
                val f = withContext(Dispatchers.IO) {
                    val app = getApplication<Application>()
                    val img = Scanners.open(info).scan(s)
                    val page = ScanImages.saveScanned(app, img.bytes, img.dpi, s.color)
                    val dir = File(app.filesDir, "queue_files").apply { mkdirs() }
                    val out = File(dir, System.currentTimeMillis().toString() + "_Copy.pdf")
                    out.outputStream().use { ScanImages.writePdf(listOf(page), it, "Copy") }
                    ScanImages.delete(page)
                    out
                }
                onReady(f)
            } catch (e: ScanException) { say("err_scan_" + e.key, e.message) } catch (e: Throwable) { say("err_scan_failed", e.message) } finally { _work.value = null }
        }
    }
}
