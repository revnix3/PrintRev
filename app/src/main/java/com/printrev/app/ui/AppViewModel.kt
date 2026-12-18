package com.printrev.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.printrev.app.container
import com.printrev.app.data.DuplexSession
import com.printrev.app.print.DuplexPlans
import com.printrev.app.print.PrintWorker
import com.printrev.app.print.SystemPrint
import com.printrev.app.render.DocumentException
import com.printrev.app.render.Documents
import com.printrev.app.render.LocalCopies
import com.printrev.app.render.SideRaster
import com.printrev.app.render.TestPages
import com.printrev.core.color.ColorAdjustments
import com.printrev.core.color.ColorProfile
import com.printrev.core.color.RingAround
import com.printrev.core.duplex.DuplexPlan
import com.printrev.core.duplex.DuplexPlanner
import com.printrev.core.duplex.JamRecovery
import com.printrev.core.duplex.PaperPathProfile
import com.printrev.core.model.AppSettings
import com.printrev.core.model.DuplexMode
import com.printrev.core.model.JobStatus
import com.printrev.core.model.MediaTypes
import com.printrev.core.model.PaperSizes
import com.printrev.core.model.Preset
import com.printrev.core.model.PrintSettings
import com.printrev.core.model.PrinterCapabilities
import com.printrev.core.model.QueueItem
import com.printrev.core.model.SavedPrinter
import com.printrev.core.model.SourceKind
import com.printrev.ipp.IppException
import com.printrev.ipp.PrinterUris
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val c = app.container
    val settings = c.settings.flow
    val queue = c.queue.flow
    val duplex = c.duplex.flow
    val history = c.history.flow
    val found = c.discovery.printers
    val searching = c.discovery.searching
    val progress = PrintWorker.progress
    val work = PrintWorker.workInfo(app)

    /** One-line messages for a snackbar: a string resource key plus an optional detail. */
    private val _message = MutableStateFlow<UiMessage?>(null)
    val message: StateFlow<UiMessage?> get() = _message
    fun consumeMessage() { _message.value = null }
    private fun say(key: String, detail: String? = null) { _message.value = UiMessage(key, detail) }
    /** Lets other screens (the scan tab) show a message in the shared snackbar. */
    fun notify(m: UiMessage) { _message.value = m }

    // ---------------- printers ----------------

    fun startDiscovery() = c.discovery.start()
    fun stopDiscovery() = c.discovery.stop()

    fun currentPrinter(): SavedPrinter? = c.engine.printer(c.queue.value.printerId)
    fun currentCaps(): PrinterCapabilities? = currentPrinter()?.capabilities

    /** Adds a printer from a discovered record or a typed address, then reads what it can do. */
    fun addPrinter(name: String, uriText: String) {
        val uri = PrinterUris.fromUserInput(uriText) ?: run { say("bad_address"); return }
        val id = UUID.randomUUID().toString()
        val existing = c.settings.value.printers.firstOrNull { it.uri == uri.toString() }
        val p = existing ?: SavedPrinter(id, name.ifBlank { uri.host ?: "Printer" }, uri.toString())
        if (existing == null) c.settings.update { s -> s.copy(printers = s.printers + p, defaultPrinterId = s.defaultPrinterId ?: p.id) }
        c.queue.update { it.copy(printerId = p.id) }
        refresh(p)
    }

    fun refresh(p: SavedPrinter) {
        viewModelScope.launch {
            try {
                c.engine.refreshCapabilities(p)
                say("printer_ready")
            } catch (e: IppException) {
                say("err_" + e.userKey.substringBefore('_').let { if (e.userKey.startsWith("http_")) "http" else e.userKey }, e.message)
            } catch (e: Exception) {
                say("err_unreachable", e.message)
            }
        }
    }

    fun selectPrinter(id: String) {
        c.queue.update { it.copy(printerId = id) }
        c.settings.update { it.copy(defaultPrinterId = id) }
    }

    fun removePrinter(id: String) {
        c.settings.update { s -> s.copy(printers = s.printers.filterNot { it.id == id }, defaultPrinterId = if (s.defaultPrinterId == id) null else s.defaultPrinterId) }
        if (c.queue.value.printerId == id) c.queue.update { it.copy(printerId = null) }
    }

    // ---------------- queue ----------------

    /** Adds files from the picker or the share sheet. Shared files are copied so they stay readable. */
    fun addUris(uris: List<Uri>, copy: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val added = mutableListOf<QueueItem>()
            for (u in uris) {
                val (name, mime) = describe(u)
                val kind = Documents.kindFor(mime, name)
                try {
                    val stored = if (copy) LocalCopies.copy(app, u, name) else u.also { takePermission(it) }
                    val pages = try { Documents.open(app, stored, kind, mime).use { it.pageCount } } catch (e: DocumentException) {
                        if (e.key.startsWith("pdf_password")) null else throw e
                    }
                    added += QueueItem(UUID.randomUUID().toString(), stored.toString(), name, mime ?: "", kind, pages, addedAt = System.currentTimeMillis(),
                        status = if (pages == null) JobStatus.NEEDS_USER else JobStatus.WAITING, error = if (pages == null) "pdf_password" else null)
                } catch (e: DocumentException) {
                    withContext(Dispatchers.Main) { say("err_" + e.key, name) }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) { say("err_cannot_open", name) }
                }
            }
            if (added.isNotEmpty()) c.queue.update { it.copy(items = it.items + added) }
        }
    }

    private fun takePermission(u: Uri) {
        try {
            getApplication<Application>().contentResolver.takePersistableUriPermission(u, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {}
    }

    private fun describe(u: Uri): Pair<String, String?> {
        val cr = getApplication<Application>().contentResolver
        var name = u.lastPathSegment ?: "file"
        try {
            cr.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur ->
                if (cur.moveToFirst()) cur.getString(0)?.let { name = it }
            }
        } catch (_: Exception) {}
        return name to cr.getType(u)
    }

    fun addTestPage(kind: String, args: String = "", settings: PrintSettings? = null) {
        val uri = if (args.isEmpty()) TestPages.uri(kind) else TestPages.uri(kind, args)
        val item = QueueItem(UUID.randomUUID().toString(), uri, testName(kind), "application/x-printrev-test", SourceKind.TEST_PAGE,
            pageCount = if (kind == TestPages.DUPLEX_CAL) 4 else 1,
            settings = settings ?: PrintSettings(media = PaperSizes.A4, mediaType = MediaTypes.PLAIN, scaleMode = com.printrev.core.model.ScaleMode.ACTUAL_SIZE),
            addedAt = System.currentTimeMillis())
        c.queue.update { it.copy(items = it.items + item) }
        PrintWorker.startQueue(getApplication())
    }

    /** Queues [pages] sheets of a writing/drawing template, printed at actual size so the spacing is exact. */
    fun addTemplate(kind: String, paper: com.printrev.core.model.MediaSize, spacingMm: Double, pages: Int, rtl: Boolean) {
        val args = "w=${paper.widthMm}&h=${paper.heightMm}&sp=$spacingMm&n=$pages&rtl=${if (rtl) 1 else 0}"
        val name = getApplication<Application>().getString(com.printrev.app.R.string.tpl_queue_name, templateLabel(kind), pages)
        val item = QueueItem(UUID.randomUUID().toString(), TestPages.uri(kind, args), name, "application/x-printrev-test", SourceKind.TEST_PAGE,
            pageCount = pages,
            settings = PrintSettings(media = paper, mediaType = MediaTypes.PLAIN, colorMode = if (kind == com.printrev.app.render.Templates.LINED) com.printrev.core.model.ColorMode.COLOR else com.printrev.core.model.ColorMode.MONOCHROME,
                scaleMode = com.printrev.core.model.ScaleMode.ACTUAL_SIZE),
            addedAt = System.currentTimeMillis())
        c.queue.update { it.copy(items = it.items + item) }
        say("template_added")
    }

    private fun templateLabel(kind: String): String = getApplication<Application>().getString(when (kind) {
        com.printrev.app.render.Templates.LINED -> com.printrev.app.R.string.tpl_lined
        com.printrev.app.render.Templates.GRAPH -> com.printrev.app.R.string.tpl_graph
        com.printrev.app.render.Templates.DOTS -> com.printrev.app.R.string.tpl_dots
        com.printrev.app.render.Templates.ISOMETRIC -> com.printrev.app.R.string.tpl_iso
        com.printrev.app.render.Templates.RULER_FRAME -> com.printrev.app.R.string.tpl_ruler
        com.printrev.app.render.Templates.MUSIC -> com.printrev.app.R.string.tpl_music
        else -> com.printrev.app.R.string.tpl_cornell
    })

    private fun testName(kind: String): String = getApplication<Application>().getString(when (kind) {
        TestPages.RULER -> com.printrev.app.R.string.testname_ruler
        TestPages.COLOR_CHECK -> com.printrev.app.R.string.testname_color
        TestPages.RING -> com.printrev.app.R.string.testname_ring
        else -> com.printrev.app.R.string.testname_other
    })

    fun setPassword(id: String, password: String) {
        val item = c.queue.value.items.firstOrNull { it.id == id } ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val pages = Documents.open(getApplication(), Uri.parse(item.uri), item.kind, item.mimeType, password).use { it.pageCount }
                update(id) { it.copy(password = password, pageCount = pages, status = JobStatus.WAITING, error = null) }
            } catch (e: DocumentException) {
                withContext(Dispatchers.Main) { say("err_" + e.key) }
            }
        }
    }

    private fun update(id: String, f: (QueueItem) -> QueueItem) =
        c.queue.update { q -> q.copy(items = q.items.map { if (it.id == id) f(it) else it }) }

    // ---------------- light editor ----------------

    /** Renders [page] of [item] so its long side is about [maxLong] pixels, for editing. */
    suspend fun loadForEdit(item: QueueItem, page: Int, maxLong: Int): Bitmap? = withContext(Dispatchers.IO) {
        try {
            Documents.open(getApplication(), Uri.parse(item.uri), item.kind, item.mimeType, item.password).use { doc ->
                val (wMm, hMm) = doc.pageSizeMm(page.coerceIn(0, doc.pageCount - 1))
                // Pages are drawn at up to 300 dpi; pictures at their own size, both capped at maxLong.
                val natural = if (item.kind == SourceKind.IMAGE) maxLong.toDouble() else maxOf(wMm, hMm) / 25.4 * 300
                val long = minOf(maxLong.toDouble(), natural)
                val k = long / maxOf(wMm, hMm)
                doc.render(page, (wMm * k).toInt().coerceAtLeast(1), (hMm * k).toInt().coerceAtLeast(1))
            }
        } catch (e: Exception) {
            withContext(Dispatchers.Main) { say("err_cannot_open", item.displayName) }
            null
        }
    }

    /**
     * Saves the edit at full size. A picture is replaced by its edited copy; an edited page of a PDF or
     * text file is added as a new picture right after the file, so the original stays untouched.
     */
    fun saveEdit(item: QueueItem, page: Int, e: com.printrev.app.render.EditState, done: () -> Unit) {
        viewModelScope.launch(Dispatchers.Default) {
            val app = getApplication<Application>()
            val am = app.getSystemService(android.app.ActivityManager::class.java)
            val maxLong = if (am?.isLowRamDevice == true) 2000 else 3200
            try {
                val src = loadForEdit(item, page, maxLong) ?: return@launch
                val out = com.printrev.app.render.EditPipeline.render(src, e)
                src.recycle()
                val dir = java.io.File(app.filesDir, "queue_files").apply { mkdirs() }
                val f = java.io.File(dir, "${System.currentTimeMillis()}_edit.jpg")
                f.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 94, it) }
                out.recycle()
                val uri = Uri.fromFile(f).toString()
                if (item.kind == SourceKind.IMAGE) {
                    val old = item.uri
                    update(item.id) { it.copy(uri = uri, mimeType = "image/jpeg") }
                    LocalCopies.delete(old)
                    withContext(Dispatchers.Main) { say("edit_saved") }
                } else {
                    val name = app.getString(com.printrev.app.R.string.ed_page_name, item.displayName.substringBeforeLast('.'), page + 1)
                    val added = QueueItem(UUID.randomUUID().toString(), uri, name, "image/jpeg", SourceKind.IMAGE, 1,
                        settings = item.settings, addedAt = System.currentTimeMillis())
                    c.queue.update { q ->
                        val i = q.items.indexOfFirst { it.id == item.id }
                        q.copy(items = q.items.toMutableList().apply { add(if (i < 0) size else i + 1, added) })
                    }
                    withContext(Dispatchers.Main) { say("edit_page_added") }
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) { say("err_cannot_open", item.displayName) }
            } finally {
                withContext(Dispatchers.Main) { done() }
            }
        }
    }

    fun remove(id: String) {
        val item = c.queue.value.items.firstOrNull { it.id == id } ?: return
        c.queue.update { q -> q.copy(items = q.items.filterNot { it.id == id }) }
        LocalCopies.delete(item.uri)
    }

    fun move(id: String, delta: Int) = c.queue.update { q ->
        val i = q.items.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j !in q.items.indices) q else q.copy(items = q.items.toMutableList().apply { add(j, removeAt(i)) })
    }

    fun retry(id: String) = update(id) { it.copy(status = JobStatus.WAITING, error = null) }

    /** After an interruption: start again from the last finished tray load, or from the beginning. */
    fun resume(id: String, fromStart: Boolean) = update(id) { it.copy(status = JobStatus.WAITING, error = null, sidesDone = if (fromStart) 0 else it.sidesDone) }

    fun cancelItem(id: String) {
        val item = c.queue.value.items.firstOrNull { it.id == id } ?: return
        update(id) { it.copy(status = JobStatus.CANCELLED) }
        if (item.status == JobStatus.PRINTING || item.status == JobStatus.PREPARING) {
            PrintWorker.cancel(getApplication())
            update(id) { it.copy(status = JobStatus.CANCELLED) }
            if (c.queue.value.items.any { it.status == JobStatus.WAITING }) PrintWorker.startQueue(getApplication())
        }
    }

    fun clearFinished() {
        val gone = c.queue.value.items.filter { it.status == JobStatus.DONE || it.status == JobStatus.CANCELLED }
        c.queue.update { q -> q.copy(items = q.items - gone.toSet()) }
        gone.forEach { LocalCopies.delete(it.uri) }
    }

    fun setItemSettings(id: String, s: PrintSettings?) = update(id) { it.copy(settings = s) }
    fun setBatchSettings(s: PrintSettings) = c.queue.update { it.copy(batchSettings = s.normalized()) }
    fun setTrayCapacity(n: Int) = c.queue.update { it.copy(trayCapacity = n.coerceIn(1, 500)) }

    fun startPrinting() {
        if (currentPrinter() == null) { say("err_no_printer"); return }
        c.queue.update { it.copy(paused = false) }
        val duplexItems = c.queue.value.items.filter { it.status == JobStatus.WAITING && c.engine.effectiveSettings(it).duplex != DuplexMode.OFF }
        if (duplexItems.isNotEmpty() && c.queue.value.items.none { it.status == JobStatus.WAITING && c.engine.effectiveSettings(it).duplex == DuplexMode.OFF }) {
            startDuplex(duplexItems); return
        }
        PrintWorker.startQueue(getApplication())
    }

    /**
     * Adds a ready PDF (a scan or a copy) to the queue with its own settings and starts it.
     * Returns true when the job is two-sided: the G3410 only duplexes by hand, so the flip wizard takes over
     * and the caller should open it.
     */
    fun enqueueDocument(file: java.io.File, name: String, pages: Int, settings: PrintSettings): Boolean {
        if (currentPrinter() == null) { say("err_no_printer"); return false }
        val item = QueueItem(UUID.randomUUID().toString(), Uri.fromFile(file).toString(), name, "application/pdf", SourceKind.PDF, pages,
            settings = settings.normalized(), addedAt = System.currentTimeMillis())
        c.queue.update { it.copy(items = it.items + item, paused = false) }
        if (settings.duplex != DuplexMode.OFF) { startDuplex(listOf(item)); return true }
        PrintWorker.startQueue(getApplication())
        say("sent_to_printer")
        return false
    }

    fun pause() {
        c.queue.update { it.copy(paused = true) }
        PrintWorker.cancel(getApplication())
    }

    fun systemPrint(items: List<QueueItem>) {
        if (items.isEmpty()) return
        SystemPrint.print(getApplication(), items, c.engine.effectiveSettings(items.first()))
    }

    // ---------------- presets ----------------

    fun savePreset(name: String, s: PrintSettings) = c.settings.update { it.copy(presets = it.presets + Preset(UUID.randomUUID().toString(), name, s)) }
    fun deletePreset(id: String) = c.settings.update { it.copy(presets = it.presets.filterNot { p -> p.id == id }) }
    fun updateAppSettings(f: (AppSettings) -> AppSettings) = c.settings.update(f)

    // ---------------- previews ----------------

    private val _preview = MutableStateFlow<Bitmap?>(null)
    val preview: StateFlow<Bitmap?> get() = _preview
    private val _previewInfo = MutableStateFlow<PreviewInfo?>(null)
    val previewInfo: StateFlow<PreviewInfo?> get() = _previewInfo

    private var previewJob: kotlinx.coroutines.Job? = null

    /** Renders the first side of [item] with [s] at low resolution for the settings screen. A newer call cancels an older one. */
    fun renderPreview(item: QueueItem?, s: PrintSettings) {
        previewJob?.cancel()
        val target = item ?: c.queue.value.items.firstOrNull { it.status == JobStatus.WAITING } ?: run { _preview.value = null; return }
        val caps = currentCaps() ?: fallbackCaps()
        previewJob = viewModelScope.launch(Dispatchers.Default) {
            try {
                val lowCaps = caps.copy(pwgResolutions = emptyList())
                c.engine.prepare(listOf(target), s, lowCaps).use { job ->
                    val first = job.sidesByFile.firstOrNull()?.firstOrNull()
                    val sides = job.totalSides
                    val sheets = if (s.duplex == DuplexMode.OFF) sides * s.copies else DuplexPlanner.estimateSheets(List(s.copies) { sides }, s.startEachFileOnNewSheet)
                    _previewInfo.value = PreviewInfo(sides, sheets, job.settings.borderless, job.format)
                    if (first == null) { _preview.value = null; return@use }
                    val scale = 600f / maxOf(job.fmt.widthPx, job.fmt.heightPx)
                    val raster = SideRaster(first, job.fmt, { job.docs[it] }, false, s.mirror, job.lut, s.watermarkText, maxSourcePx = 900)
                    val bmp = raster.toBitmap(minOf(1f, scale))
                    raster.close()
                    ensureActive()
                    _preview.value = bmp
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                _preview.value = null
                _previewInfo.value = null
            }
        }
    }

    /** Lets previews work before a printer is added: typical inkjet margins, all G3410 borderless sizes. */
    private fun fallbackCaps() = PrinterCapabilities(
        mediaSupported = PaperSizes.ALL,
        mediaColDatabase = PaperSizes.ALL.map { com.printrev.core.model.MediaEntry(it, com.printrev.core.model.Margins.DEFAULT_INKJET) } +
            PaperSizes.G3410_BORDERLESS.map { com.printrev.core.model.MediaEntry(it, com.printrev.core.model.Margins.ZERO, MediaTypes.GLOSSY) },
        documentFormats = listOf(com.printrev.core.model.DocumentFormats.PWG_RASTER),
    )

    // ---------------- duplex ----------------

    fun startDuplex(items: List<QueueItem>) {
        val printer = currentPrinter() ?: run { say("err_no_printer"); return }
        if (items.isEmpty()) return
        val s = c.engine.effectiveSettings(items.first())
        c.duplex.update {
            DuplexSession(active = true, items = items, copies = s.copies, settings = s.copy(copies = 1, duplex = if (s.duplex == DuplexMode.OFF) DuplexMode.MANUAL_LONG_EDGE else s.duplex),
                printerId = printer.id, startedAt = System.currentTimeMillis())
        }
        items.forEach { i -> update(i.id) { it.copy(status = JobStatus.PRINTING, error = null) } }
        computePlan()
    }

    /** Two sheets numbered 1-4 with arrows: shows which way this printer wants the paper turned over. */
    fun startDuplexCalibration() {
        val printer = currentPrinter() ?: run { say("err_no_printer"); return }
        val item = QueueItem("cal", TestPages.uri(TestPages.DUPLEX_CAL), "Duplex calibration", "application/x-printrev-test", SourceKind.TEST_PAGE, 4)
        c.duplex.update {
            DuplexSession(active = true, items = listOf(item), copies = 1,
                settings = PrintSettings(media = PaperSizes.A4, mediaType = MediaTypes.PLAIN, duplex = DuplexMode.MANUAL_LONG_EDGE, scaleMode = com.printrev.core.model.ScaleMode.FIT),
                printerId = printer.id, calibration = true, startedAt = System.currentTimeMillis())
        }
        computePlan()
    }

    private val _plan = MutableStateFlow<DuplexPlan?>(null)
    val plan: StateFlow<DuplexPlan?> get() = _plan

    /** Computes the plan off the main thread so the wizard can show sheets and what to remove. */
    fun computePlan() {
        val s = c.duplex.value
        if (!s.active) { _plan.value = null; return }
        val printer = currentPrinter() ?: return
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val caps = printer.capabilities ?: fallbackCaps()
                val counts = c.engine.prepare(s.items, s.settings, caps).use { job -> job.sidesByFile.map { it.size } }
                val session = c.duplex.update { it.copy(fileSideCounts = counts) }
                _plan.value = DuplexPlans.plan(session, paperPath(), c.settings.value.duplexChunkSheets)
            } catch (e: Throwable) {
                c.duplex.update { it.copy(error = (e as? DocumentException)?.key ?: "unexpected:" + (e.message ?: "")) }
            }
        }
    }

    fun paperPath(): PaperPathProfile = c.settings.value.paperPathFor(c.duplex.value.printerId ?: currentPrinter()?.id ?: "default")

    fun duplexPrintFronts() {
        c.duplex.update { it.copy(phase = DuplexSession.PHASE_READY, error = null) }
        PrintWorker.startDuplexPass(getApplication())
    }

    fun duplexPrintBacks() {
        c.duplex.update { it.copy(phase = DuplexSession.PHASE_FLIP, error = null) }
        // The worker reads PHASE_FLIP as "print backs".
        PrintWorker.startDuplexPass(getApplication())
    }

    fun duplexNextChunk() {
        val plan = _plan.value ?: return
        val s = c.duplex.value
        if (s.chunkIndex + 1 >= plan.chunks.size) { finishDuplex(); return }
        c.duplex.update { it.copy(chunkIndex = it.chunkIndex + 1, phase = DuplexSession.PHASE_READY) }
    }

    /** After a jam: which sheets to reprint. The UI shows the result and offers to send them. */
    fun jamRecovery(pass: Int, sheetInBatch: Int): JamRecovery? {
        val plan = _plan.value ?: return null
        val chunk = plan.chunks.getOrNull(c.duplex.value.chunkIndex) ?: return null
        // The user counts sheets within the batch; the planner uses sheet indexes across the whole job.
        val failedSheetIndex = chunk.sheets.getOrNull(sheetInBatch)?.index ?: return null
        // The sheet number may not belong to this pass (for example a blank-back sheet): show nothing then.
        return runCatching { DuplexPlanner.jamRecovery(chunk, pass, failedSheetIndex) }.getOrNull()
    }

    /** Re-sends the given steps as a small job (used by jam recovery). */
    fun reprintSteps(steps: List<com.printrev.core.duplex.PrintStep>) {
        val s = c.duplex.value
        val printer = currentPrinter() ?: return
        viewModelScope.launch {
            try {
                val caps = printer.capabilities ?: c.engine.refreshCapabilities(printer)
                withContext(Dispatchers.IO) {
                    c.engine.prepare(s.items, s.settings, caps).use { job ->
                        c.engine.sendDuplexPass(printer, job, "reprint", DuplexPlans.mapSteps(s, steps)) {}
                    }
                }
                say("reprint_sent")
            } catch (e: IppException) { say("err_" + e.userKey) } catch (e: Exception) { say("err_unexpected", e.message) }
        }
    }

    fun answerCalibration(numbersMatch: Boolean, arrowsSame: Boolean) {
        val current = paperPath()
        val next = DuplexPlanner.interpretCalibration(current, numbersMatch, arrowsSame)
        c.settings.update { s -> s.copy(paperPaths = s.paperPaths.filterNot { it.printerId == next.printerId } + next) }
        finishDuplex()
        say(if (numbersMatch && arrowsSame) "cal_confirmed" else "cal_updated")
    }

    fun finishDuplex() {
        val s = c.duplex.value
        if (!s.calibration) s.items.forEach { i -> update(i.id) { if (it.status == JobStatus.PRINTING) it.copy(status = JobStatus.DONE) else it } }
        c.duplex.update { DuplexSession() }
        _plan.value = null
    }

    fun cancelDuplex() {
        PrintWorker.cancel(getApplication())
        val s = c.duplex.value
        if (!s.calibration) s.items.forEach { i -> update(i.id) { it.copy(status = JobStatus.WAITING) } }
        c.duplex.update { DuplexSession() }
        _plan.value = null
    }

    // ---------------- colour ----------------

    private val _ring = MutableStateFlow(RingState())
    val ring: StateFlow<RingState> get() = _ring

    fun ringStart(mediaType: String, quality: com.printrev.core.model.PrintQuality) {
        _ring.value = RingState(active = true, mediaType = mediaType, quality = quality)
        printRing()
    }

    fun printRing() {
        val r = _ring.value
        addTestPage(TestPages.RING, TestPages.ringUri(r.current, r.round).substringAfter('?'),
            PrintSettings(media = PaperSizes.A4, mediaType = r.mediaType, quality = r.quality, scaleMode = com.printrev.core.model.ScaleMode.ACTUAL_SIZE))
    }

    fun ringPick(index: Int) {
        val r = _ring.value
        val next = RingAround.choose(r.current, r.round, index)
        val done = index == 4 || r.round >= 2
        _ring.value = r.copy(current = next, round = r.round + 1, finished = done)
        if (!done) printRing()
    }

    fun saveProfile(name: String, adj: ColorAdjustments, mediaType: String, quality: com.printrev.core.model.PrintQuality, method: String) {
        val printerId = currentPrinter()?.id
        val p = ColorProfile(UUID.randomUUID().toString(), name, printerId ?: "any", mediaType, quality.name, adj, method, System.currentTimeMillis())
        c.settings.update { s -> s.copy(colorProfiles = s.colorProfiles.filterNot { it.printerId == printerId && it.mediaType == mediaType && it.quality == quality.name } + p) }
        _ring.value = RingState()
        say("profile_saved")
    }

    // ---------------- calibration chart ----------------

    private val _calPhoto = MutableStateFlow<String?>(null)
    /** The user's own picture used on the calibration chart (a local copy), or null for ramps only. */
    val calPhoto: StateFlow<String?> get() = _calPhoto

    fun setCalPhoto(u: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val (name, _) = describe(u)
                val local = LocalCopies.copy(getApplication(), u, "cal_" + name)
                _calPhoto.value?.let { LocalCopies.delete(it) }
                _calPhoto.value = local.toString()
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { say("err_cannot_open") }
            }
        }
    }

    fun clearCalPhoto() { _calPhoto.value?.let { LocalCopies.delete(it) }; _calPhoto.value = null }

    /** Small copy of the chart photo for the live preview. */
    suspend fun calPhotoSmall(): Bitmap? = withContext(Dispatchers.IO) {
        _calPhoto.value?.let { com.printrev.app.render.CalChart.loadPhoto(getApplication(), Uri.parse(it), 560) }
    }

    /** Queues the A4 chart drawn with [adj], so the print can be compared with the screen. */
    fun printCalChart(adj: ColorAdjustments, mediaType: String, quality: com.printrev.core.model.PrintQuality) {
        val item = QueueItem(UUID.randomUUID().toString(), TestPages.calChartUri(adj, _calPhoto.value), getApplication<Application>().getString(com.printrev.app.R.string.cal_chart_name),
            "application/x-printrev-test", SourceKind.TEST_PAGE, pageCount = 1,
            settings = PrintSettings(media = PaperSizes.A4, mediaType = mediaType, quality = quality, scaleMode = com.printrev.core.model.ScaleMode.FIT),
            addedAt = System.currentTimeMillis())
        c.queue.update { it.copy(items = it.items + item) }
        PrintWorker.startQueue(getApplication())
        say("cal_chart_sent")
    }

    fun deleteProfile(id: String) = c.settings.update { s -> s.copy(colorProfiles = s.colorProfiles.filterNot { it.id == id }) }
    fun cancelRing() { _ring.value = RingState() }

    fun clearHistory() = c.history.clear()
    fun reprint(entry: com.printrev.core.model.HistoryEntry) {
        val kind = Documents.kindFor(null, entry.displayName)
        val item = QueueItem(UUID.randomUUID().toString(), entry.uri, entry.displayName, "", kind, settings = entry.settings, addedAt = System.currentTimeMillis())
        c.queue.update { it.copy(items = it.items + item) }
        say("added_to_queue")
    }
}

data class UiMessage(val key: String, val detail: String? = null)
data class PreviewInfo(val sides: Int, val sheets: Int, val borderless: Boolean, val format: String)
data class RingState(
    val active: Boolean = false,
    val round: Int = 0,
    val current: ColorAdjustments = ColorAdjustments(),
    val finished: Boolean = false,
    val mediaType: String = MediaTypes.PLAIN,
    val quality: com.printrev.core.model.PrintQuality = com.printrev.core.model.PrintQuality.NORMAL,
)
