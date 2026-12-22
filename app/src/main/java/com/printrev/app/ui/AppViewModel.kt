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
    private val waitingMessages = ArrayDeque<UiMessage>()
    /** The shown message is done: bring up the next one, if several came at once. */
    fun consumeMessage() = synchronized(waitingMessages) { _message.value = waitingMessages.removeFirstOrNull() }
    private fun say(key: String, detail: String? = null) = notify(UiMessage(key, detail))
    /** Lets other screens (the scan tab) show a message in the shared snackbar. */
    fun notify(m: UiMessage) = synchronized(waitingMessages) {
        when {
            _message.value == null -> _message.value = m
            _message.value != m && m !in waitingMessages && waitingMessages.size < 3 -> waitingMessages.addLast(m)
        }
    }

    /** Where a tile, the widget or a notification asked the app to go (see AppActions); the UI consumes it. */
    private val _pendingAction = MutableStateFlow<String?>(null)
    val pendingAction: StateFlow<String?> get() = _pendingAction
    fun requestAction(a: String) { _pendingAction.value = a }
    fun consumeAction() { _pendingAction.value = null }

    /** A PDF another app asked PrintRev to open, on its way to the reader. */
    private val _toRead = MutableStateFlow<String?>(null)
    val toRead: StateFlow<String?> get() = _toRead
    fun consumeRead() { _toRead.value = null }
    fun openInReader(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val d = runCatching { com.printrev.app.reader.ReaderStore(getApplication()).add(uri) }.getOrNull()
            withContext(Dispatchers.Main) { if (d != null) _toRead.value = d.uri else say("err_pdf_cannot_open") }
        }
    }

    // ---------------- printers ----------------

    fun startDiscovery() = c.discovery.start()
    fun stopDiscovery() = c.discovery.stop()

    fun currentPrinter(): SavedPrinter? = c.engine.printer(c.queue.value.printerId)
    fun currentCaps(): PrinterCapabilities? = currentPrinter()?.capabilities
    val knownPrinters: List<com.printrev.core.printers.PrinterProfile> get() = c.printerDb.profiles
    fun matchedProfile(p: SavedPrinter? = currentPrinter()): com.printrev.core.printers.PrinterProfile? =
        com.printrev.app.data.AssetPrinterDb.match(c.printerDb, p)

    fun applyPrinterYields(profile: com.printrev.core.printers.PrinterProfile) {
        val ink = profile.ink ?: return
        c.settings.update {
            it.copy(inkPrices = it.inkPrices.copy(blackYieldPages = ink.blackYieldPages, colorYieldPages = ink.colorYieldPages))
        }
        say("ink_yields_applied")
    }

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
        // A printer with its own starting settings brings them along (paper, type, quality...).
        val own = c.settings.value.printers.firstOrNull { it.id == id }?.defaultSettings
        c.queue.update { it.copy(printerId = id, batchSettings = own ?: it.batchSettings) }
        c.settings.update { it.copy(defaultPrinterId = id) }
    }

    /** The user just filled the tanks: the ink estimate starts again from full. */
    fun markInkRefilled(printerId: String) {
        setTankLevels(printerId, com.printrev.core.model.Tank.entries.associateWith { 1f }, com.printrev.core.model.TankSource.REFILL)
        say("ink_refilled_saved")
    }

    /** Records known levels (0..1) for some tanks of a printer; the estimate counts printing from now. */
    fun setTankLevels(printerId: String, levels: Map<com.printrev.core.model.Tank, Float>, source: com.printrev.core.model.TankSource) {
        val now = System.currentTimeMillis()
        val add = levels.map { (t, v) -> com.printrev.core.model.TankReading(t, v.coerceIn(0f, 1f), now, source) }
        c.settings.update { st -> st.copy(printers = st.printers.map { p ->
            if (p.id != printerId) p
            else {
                // A level someone looked at tells how far off the estimate was, so the next one is closer.
                val before = com.printrev.core.ink.InkEstimator.estimate(c.history.flow.value, p.name, p.tankReadings, st.inkPrices, p.inkFactors)
                val learned = if (before == null || source == com.printrev.core.model.TankSource.REFILL) p.inkFactors else p.inkFactors + add.mapNotNull { r ->
                    val start = p.tankReadings.filter { it.tank == r.tank }.maxByOrNull { it.at }?.level ?: return@mapNotNull null
                    val thought = before.levels[r.tank] ?: return@mapNotNull null
                    r.tank to com.printrev.core.ink.InkEstimator.learn(p.inkFactors[r.tank] ?: 1f, start, thought, r.level)
                }
                // Keep only the newest reading per tank: older ones no longer matter to the estimate.
                p.copy(tankReadings = p.tankReadings.filter { r -> r.tank !in levels.keys } + add, inkFactors = learned)
            }
        }) }
    }

    /** Keeps [s] as [printerId]'s own starting settings (null forgets them). */
    fun setPrinterDefaults(printerId: String, s: PrintSettings?) {
        // Per-job choices are not part of a printer's profile.
        val clean = s?.copy(copies = 1, pageRange = "", pageSubset = com.printrev.core.model.PageSubset.ALL, reverseOrder = false,
            placeZoom = 1.0, placeOffsetXmm = 0.0, placeOffsetYmm = 0.0, watermarkText = null, watermark = null)?.normalized()
        c.settings.update { st -> st.copy(printers = st.printers.map { if (it.id == printerId) it.copy(defaultSettings = clean) else it }) }
        say(if (clean == null) "printer_defaults_cleared" else "printer_defaults_saved")
    }

    // ---------------- USB cable ----------------

    private val _usb = MutableStateFlow<List<com.printrev.app.usb.UsbPrinter>>(emptyList())
    /** IPP-over-USB printers on the cable right now. */
    val usb: StateFlow<List<com.printrev.app.usb.UsbPrinter>> get() = _usb

    fun scanUsb() { _usb.value = com.printrev.app.usb.UsbPrinters.list(getApplication()) }

    /** A printer was just plugged in: show it on the Printers tab. */
    fun usbAttached() {
        scanUsb()
        requestAction(ACTION_OPEN_PRINTERS)
    }

    /** Saves a USB printer (asking Android for permission first when needed) and reads what it can do. */
    fun addUsbPrinter(p: com.printrev.app.usb.UsbPrinter) {
        val app = getApplication<Application>()
        com.printrev.app.usb.UsbPrinters.withPermission(app, p) { granted ->
            if (!granted) { say("err_usb_permission"); return@withPermission }
            val existing = c.settings.value.printers.firstOrNull { it.uri == p.uri }
            val saved = existing ?: SavedPrinter(UUID.randomUUID().toString(), p.name, p.uri)
            if (existing == null) c.settings.update { s -> s.copy(printers = s.printers + saved, defaultPrinterId = s.defaultPrinterId ?: saved.id) }
            c.queue.update { it.copy(printerId = saved.id) }
            refresh(saved)
        }
    }

    // ---------------- maintenance ----------------

    /** Prints the nozzle-check page (lightly: plain paper, draft) and remembers when, for the reminder. */
    fun printNozzleCheck() {
        if (currentPrinter() == null) { say("err_no_printer"); return }
        addTestPage(TestPages.NOZZLE, settings = PrintSettings(media = PaperSizes.A4, mediaType = MediaTypes.PLAIN,
            quality = com.printrev.core.model.PrintQuality.NORMAL, scaleMode = com.printrev.core.model.ScaleMode.ACTUAL_SIZE))
        c.settings.update { it.copy(lastMaintenancePrint = System.currentTimeMillis()) }
        say("nozzle_sent")
    }

    fun removePrinter(id: String) {
        c.settings.update { s -> s.copy(printers = s.printers.filterNot { it.id == id }, defaultPrinterId = if (s.defaultPrinterId == id) null else s.defaultPrinterId) }
        if (c.queue.value.printerId == id) c.queue.update { it.copy(printerId = null) }
    }

    // ---------------- queue ----------------

    // Files opened for editing from Tools stay out of the print queue until the user adds them.
    private val _loose = kotlinx.coroutines.flow.MutableStateFlow<List<QueueItem>>(emptyList())
    val loose: StateFlow<List<QueueItem>> = _loose
    fun isLoose(id: String) = _loose.value.any { it.id == id }
    fun dropLoose(id: String) { _loose.value.firstOrNull { it.id == id }?.let { LocalCopies.delete(it.uri) }; _loose.value = _loose.value.filterNot { it.id == id } }
    fun queueLoose(id: String) {
        val item = _loose.value.firstOrNull { it.id == id } ?: return
        _loose.value = _loose.value.filterNot { it.id == id }
        c.queue.update { it.copy(items = it.items + item.copy(addedAt = System.currentTimeMillis())) }
        say("tr_queued")
    }

    /** Opens one picked file for editing, outside the queue, and hands back its id (for "Edit a file" in Tools). */
    fun addForEdit(uri: Uri, open: (String) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val (name, mime) = describe(uri)
            val kind = Documents.kindFor(mime, name)
            try {
                val stored = LocalCopies.copy(app, uri, name)
                val pages = Documents.open(app, stored, kind, mime).use { it.pageCount }
                val item = QueueItem(UUID.randomUUID().toString(), stored.toString(), name, mime ?: "", kind, pages, addedAt = System.currentTimeMillis())
                _loose.value = _loose.value + item
                withContext(Dispatchers.Main) { open(item.id) }
            } catch (e: DocumentException) {
                withContext(Dispatchers.Main) { say("err_" + e.key, name) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { say("err_cannot_open", name) }
            }
        }
    }

    /** Runs a file tool off the main thread and reports the outcome in the snackbar. */
    fun runFileTool(work: suspend () -> String, done: () -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            val key = try { work() } catch (e: com.printrev.app.files.PdfToolException) { "err_" + e.key }
                catch (e: OutOfMemoryError) { "err_pdf_too_big" } catch (e: Exception) { "err_pdf_cannot_open" }
            withContext(Dispatchers.Main) { say(key); done() }
        }
    }

    /** Adds files from the picker or the share sheet. Shared files are copied so they stay readable. [done] is said once they are in. */
    fun addUris(uris: List<Uri>, copy: Boolean, done: String? = null) {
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
            if (added.isNotEmpty()) {
                c.queue.update { it.copy(items = it.items + added) }
                if (done != null) withContext(Dispatchers.Main) { say(done) }
            }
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
        PrintWorker.startOne(getApplication(), item.id)
    }

    /** Queues [pages] sheets of a writing/drawing template, printed at actual size so the spacing is exact. */
    fun addTemplate(kind: String, paper: com.printrev.core.model.MediaSize, spacingMm: Double, pages: Int, rtl: Boolean,
                    style: com.printrev.core.model.TemplateStyle = com.printrev.core.model.TemplateStyle()) {
        val args = "w=${paper.widthMm}&h=${paper.heightMm}&sp=$spacingMm&n=$pages&rtl=${if (rtl) 1 else 0}" +
            style.toQuery { Uri.encode(it) }
        val name = getApplication<Application>().getString(com.printrev.app.R.string.tpl_queue_name, templateLabel(kind), pages)
        val item = QueueItem(UUID.randomUUID().toString(), TestPages.uri(kind, args), name, "application/x-printrev-test", SourceKind.TEST_PAGE,
            pageCount = pages,
            settings = PrintSettings(media = paper, mediaType = MediaTypes.PLAIN, colorMode = if (kind == com.printrev.app.render.Templates.LINED) com.printrev.core.model.ColorMode.COLOR else com.printrev.core.model.ColorMode.MONOCHROME,
                scaleMode = com.printrev.core.model.ScaleMode.ACTUAL_SIZE),
            addedAt = System.currentTimeMillis())
        c.queue.update { it.copy(items = it.items + item) }
        say("template_added")
    }

    /** Remembers the look of one kind of ready-made page. */
    fun setTemplateStyle(kind: String, style: com.printrev.core.model.TemplateStyle) {
        c.settings.update { it.copy(templateStyles = it.templateStyles + (kind to style)) }
    }

    /** Copies a picked logo or signature into the app (shrunk, as PNG) and returns its file:// address. */
    suspend fun keepTemplateImage(src: Uri, name: String): String? = withContext(Dispatchers.IO) {
        val app = getApplication<Application>()
        // PNG and WebP keep their see-through parts; other pictures go through the photo loader, which turns them upright.
        val clear = app.contentResolver.getType(src) in setOf("image/png", "image/webp")
        val bmp = (if (clear) runCatching { app.contentResolver.openInputStream(src)?.use { android.graphics.BitmapFactory.decodeStream(it) } }.getOrNull()?.let { b ->
            val k = 1400f / maxOf(b.width, b.height)
            if (k >= 1f) b else Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true)
        } else null) ?: com.printrev.app.render.CalChart.loadPhoto(app, src, 1400) ?: return@withContext null
        val dir = java.io.File(app.filesDir, "template_assets").apply { mkdirs() }
        val f = java.io.File(dir, "${name}_${System.currentTimeMillis()}.png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        Uri.fromFile(f).toString()
    }

    private fun templateLabel(kind: String): String = getApplication<Application>().getString(when (kind) {
        com.printrev.app.render.Templates.LINED -> com.printrev.app.R.string.tpl_lined
        com.printrev.app.render.Templates.CHECKLIST -> com.printrev.app.R.string.tpl_checklist
        com.printrev.app.render.Templates.WEEKLY -> com.printrev.app.R.string.tpl_weekly
        com.printrev.app.render.Templates.HANDWRITING -> com.printrev.app.R.string.tpl_handwriting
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
        TestPages.NOZZLE -> com.printrev.app.R.string.testname_nozzle
        TestPages.CAM_CAL -> com.printrev.app.R.string.testname_camcal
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
                if (isLoose(item.id)) {
                    // Opened from Tools: the edit replaces the loose copy and waits for the user's choice.
                    val old = item.uri
                    val name = item.displayName.substringBeforeLast('.') + (if (item.kind == SourceKind.IMAGE) "" else " (${page + 1})") + ".jpg"
                    _loose.value = _loose.value.map { if (it.id == item.id) it.copy(uri = uri, mimeType = "image/jpeg", kind = SourceKind.IMAGE, pageCount = 1, displayName = name) else it }
                    LocalCopies.delete(old)
                    withContext(Dispatchers.Main) { say("edit_saved") }
                } else if (item.kind == SourceKind.IMAGE) {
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
        // The list on screen shows the waiting files only, so one step means past the next waiting one.
        val waiting = q.items.indices.filter { q.items[it].status == JobStatus.WAITING }
        val j = waiting.getOrNull(waiting.indexOf(i) + delta)
        if (i !in waiting || j == null) q else q.copy(items = q.items.toMutableList().apply { add(j, removeAt(i)) })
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
                    val raster = SideRaster(first, job.fmt, { job.docs[it] }, false, s.mirror, job.lut, s.stamp, maxSourcePx = 900)
                    val bmp = raster.toBitmap(minOf(1f, scale))
                    raster.close()
                    ensureActive()
                    _preview.value = bmp
                    // Rough ink cost: the first side's coverage, times every side that will print.
                    val rawPrices = c.settings.value.inkPrices
                    val prices = if (rawPrices.blackYieldPages == 6000 && rawPrices.colorYieldPages == 7000) {
                        matchedProfile()?.applyYields(rawPrices) ?: rawPrices
                    } else rawPrices
                    if (prices.isSet) {
                        val px = IntArray(bmp.width * bmp.height).also { bmp.getPixels(it, 0, bmp.width, 0, 0, bmp.width, bmp.height) }
                        val est = com.printrev.core.ink.InkCost.estimate(com.printrev.core.ink.InkCost.coverage(px), sides * s.copies, prices, s)
                        _previewInfo.value = _previewInfo.value?.copy(ink = est, currency = prices.currency)
                    }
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

    fun paperPath(): PaperPathProfile {
        val p = c.engine.printer(c.duplex.value.printerId) ?: currentPrinter()
        val id = c.duplex.value.printerId ?: p?.id ?: "default"
        val known = com.printrev.app.data.AssetPrinterDb.match(c.printerDb, p)?.paperPath(id)
        return c.settings.value.paperPathFor(id, known)
    }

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

    /** Queues the 24-patch camera calibration target at 1:1 physical size (without any profile on top). */
    fun printCameraCalTarget(mediaType: String, quality: com.printrev.core.model.PrintQuality) {
        addTestPage(
            TestPages.CAM_CAL,
            settings = PrintSettings(media = PaperSizes.A4, mediaType = mediaType, quality = quality, scaleMode = com.printrev.core.model.ScaleMode.ACTUAL_SIZE),
        )
        PrintWorker.startQueue(getApplication())
        say("camcal_sent")
    }

    fun deleteProfile(id: String) = c.settings.update { s -> s.copy(colorProfiles = s.colorProfiles.filterNot { it.id == id }) }
    fun cancelRing() { _ring.value = RingState() }

    fun clearHistory() = c.history.clear()
    fun reprint(entry: com.printrev.core.model.HistoryEntry) {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val u = Uri.parse(entry.uri)
            val test = entry.uri.startsWith("printrev://")
            val mime = if (test) "application/x-printrev-test" else runCatching { app.contentResolver.getType(u) }.getOrNull()
            // Edited pictures keep their old name, so the file itself decides before the name does.
            val kind = if (test) SourceKind.TEST_PAGE else Documents.kindFor(mime, u.lastPathSegment?.takeIf { u.scheme == "file" && '.' in it } ?: entry.displayName)
            try {
                // The copy made for the first print may be gone; a fresh one keeps this job safe from the next clean-up.
                val stored = if (u.scheme == "file") LocalCopies.copy(app, u, u.lastPathSegment?.substringAfter('_') ?: entry.displayName).toString() else entry.uri
                val pages = Documents.open(app, Uri.parse(stored), kind, mime).use { it.pageCount }
                val item = QueueItem(UUID.randomUUID().toString(), stored, entry.displayName, mime ?: "", kind, pages, settings = entry.settings, addedAt = System.currentTimeMillis())
                c.queue.update { it.copy(items = it.items + item) }
                withContext(Dispatchers.Main) { say("added_to_queue") }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { say("err_file_gone", entry.displayName) }
            }
        }
    }

    // ---------------- quick note & settings backup ----------------

    /** Formats a quick typed/pasted note (or checklist) and adds it straight to the queue. */
    fun addQuickNote(title: String, body: String, asChecklist: Boolean) {
        val app = getApplication<Application>()
        val cleanTitle = title.trim()
        val cleanBody = body.trim()
        if (cleanTitle.isEmpty() && cleanBody.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            val html = buildString {
                append("<html><body>")
                if (cleanTitle.isNotEmpty()) append("<h2><b>").append(esc(cleanTitle)).append("</b></h2>")
                val lines = cleanBody.lines()
                for (line in lines) {
                    val t = line.trim()
                    if (t.isEmpty()) append("<br/>")
                    else if (asChecklist) append("<p>&#9744; ").append(esc(t.removePrefix("- ").removePrefix("* "))).append("</p>")
                    else append("<p>").append(esc(line)).append("</p>")
                }
                append("</body></html>")
            }
            val dir = java.io.File(app.filesDir, "queue_files").apply { mkdirs() }
            val f = java.io.File(dir, "${System.currentTimeMillis()}_note.html").apply { writeText(html) }
            val uri = Uri.fromFile(f)
            val pages = runCatching { Documents.open(app, uri, SourceKind.TEXT, "text/html").use { it.pageCount } }.getOrDefault(1)
            val label = cleanTitle.ifEmpty {
                cleanBody.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(36)
                    ?: app.getString(com.printrev.app.R.string.qnote_default_name)
            }
            val item = QueueItem(
                id = UUID.randomUUID().toString(),
                uri = uri.toString(),
                displayName = label,
                mimeType = "text/html",
                kind = SourceKind.TEXT,
                pageCount = pages,
                addedAt = System.currentTimeMillis(),
            )
            c.queue.update { it.copy(items = it.items + item) }
            withContext(Dispatchers.Main) { say("note_added") }
        }
    }

    fun exportBackup(dest: Uri) {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val text = com.printrev.core.backup.SettingsBackup.export(
                    settings = c.settings.value,
                    trayCapacity = c.queue.value.trayCapacity,
                    appVersion = com.printrev.app.BuildConfig.VERSION_NAME,
                )
                app.contentResolver.openOutputStream(dest)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                    ?: throw IllegalStateException("cannot write")
                withContext(Dispatchers.Main) { say("backup_saved") }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { say("err_cannot_open", e.message) }
            }
        }
    }

    fun importBackup(src: Uri) {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val raw = app.contentResolver.openInputStream(src)?.bufferedReader()?.use { it.readText() }
                    ?: throw IllegalArgumentException("empty")
                val payload = com.printrev.core.backup.SettingsBackup.restore(raw)
                c.settings.update { payload.settings }
                c.queue.update { q ->
                    q.copy(
                        trayCapacity = payload.trayCapacity,
                        printerId = q.printerId ?: payload.settings.defaultPrinterId ?: payload.settings.printers.firstOrNull()?.id,
                    )
                }
                withContext(Dispatchers.Main) { say("backup_restored") }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { say("err_backup_invalid") }
            }
        }
    }
}

data class UiMessage(val key: String, val detail: String? = null)
data class PreviewInfo(
    val sides: Int, val sheets: Int, val borderless: Boolean, val format: String,
    /** Rough ink cost of the whole job, when the user has entered ink prices. */
    val ink: com.printrev.core.ink.InkEstimate? = null,
    val currency: String = "",
)
data class RingState(
    val active: Boolean = false,
    val round: Int = 0,
    val current: ColorAdjustments = ColorAdjustments(),
    val finished: Boolean = false,
    val mediaType: String = MediaTypes.PLAIN,
    val quality: com.printrev.core.model.PrintQuality = com.printrev.core.model.PrintQuality.NORMAL,
)
