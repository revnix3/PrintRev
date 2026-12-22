package com.printrev.app.print

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.printrev.app.PrintRevApp
import com.printrev.app.R
import com.printrev.app.container
import com.printrev.app.data.DuplexSession
import com.printrev.app.render.DocumentException
import com.printrev.app.ui.MainActivity
import com.printrev.core.layout.PrintOrder
import com.printrev.core.model.DuplexMode
import com.printrev.core.model.HistoryEntry
import com.printrev.core.model.JobStatus
import com.printrev.core.model.QueueItem
import com.printrev.core.model.SourceKind
import com.printrev.core.model.SpecialLayout
import com.printrev.ipp.IppException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Prints the queue in the background as a foreground job (WorkManager), so it continues with the
 * screen off. Progress is checkpointed per tray-load, so a restart never prints a finished part twice.
 * Mode "duplex" prints one pass of the current two-sided chunk.
 */
class PrintWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    private val c = ctx.container

    override suspend fun doWork(): Result {
        setForegroundSafely(notification(applicationContext.getString(R.string.notif_preparing), 0, 0))
        return try {
            // One at a time: a worker started right after a cancelled one waits for it to finish tidying up.
            turn.withLock { if (inputData.getString(KEY_MODE) == MODE_DUPLEX) runDuplexPass() else runQueue() }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } finally {
            _progress.value = null
        }
    }

    private suspend fun setForegroundSafely(info: ForegroundInfo) {
        try { setForeground(info) } catch (_: Exception) { /* not allowed from background on some versions; keep running */ }
    }

    private fun setStatus(id: String, f: (QueueItem) -> QueueItem) {
        c.queue.update { q -> q.copy(items = q.items.map { if (it.id == id) f(it) else it }) }
    }

    private suspend fun runQueue() {
        // Anything left "printing" by a crash or reboot needs the user to decide (it may be half printed).
        c.queue.update { q -> q.copy(items = q.items.map {
            if (it.status == JobStatus.PRINTING || it.status == JobStatus.PREPARING) it.copy(status = JobStatus.NEEDS_USER, error = "interrupted") else it
        }) }
        while (true) {
            val q = c.queue.value
            if (q.paused) return
            // A test page sent on its own prints alone; the user's other waiting files stay waiting.
            val only = inputData.getString(KEY_ONLY)
            val item = q.items.firstOrNull { it.status == JobStatus.WAITING && (only == null || it.id == only) } ?: return
            val settings = c.engine.effectiveSettings(item)
            if (settings.duplex != DuplexMode.OFF) {
                setStatus(item.id) { it.copy(status = JobStatus.NEEDS_USER, error = "use_duplex_wizard") }
                continue
            }
            val group = if (settings.special == SpecialLayout.AUTO_PACK) {
                val rest = q.items.dropWhile { it.id != item.id }.filter {
                    it.status == JobStatus.WAITING && it.kind == SourceKind.IMAGE && c.engine.effectiveSettings(it).special == SpecialLayout.AUTO_PACK
                }
                if (item.kind == SourceKind.IMAGE) rest else listOf(item)
            } else listOf(item)
            val printer = c.engine.printer(q.printerId)
            if (printer == null) { group.forEach { g -> setStatus(g.id) { it.copy(status = JobStatus.FAILED, error = "no_printer") } }; return }
            try {
                group.forEach { g -> setStatus(g.id) { it.copy(status = JobStatus.PREPARING, error = null) } }
                val caps = printer.capabilities ?: c.engine.refreshCapabilities(printer)
                c.engine.prepare(group, settings, caps).use { job ->
                    group.forEach { g -> setStatus(g.id) { it.copy(status = JobStatus.PRINTING) } }
                    val order = job.sidesByFile.indices.flatMap { f -> PrintOrder.simplex(f, job.sidesByFile[f].size, settings.copies, settings.collate) }
                    val already = item.sidesDone.coerceIn(0, order.size)
                    val remaining = order.drop(already)
                    var done = already
                    var sent = already   // counts sides inside the tray load being sent, for the ink of a job that stops halfway
                    fun record(ok: Boolean) {
                        val sides = (if (ok) done else sent) - already
                        if (sides <= 0) return
                        val share = sides / group.size.coerceAtLeast(1)
                        val ink = measureInk(job, share.coerceAtLeast(1))
                        group.forEach { g ->
                            c.history.add(HistoryEntry(g.id + "_" + System.currentTimeMillis(), g.displayName, g.uri, printer.name, sides, sides, settings,
                                System.currentTimeMillis(), ok, ink, inkByPaper = true))
                        }
                    }
                    try {
                    // One printer job per tray load: the checkpoint after each is what makes resuming safe.
                    // With a pause between sheets, every sheet is its own job and the app waits between them
                    // (lets wet ink settle on photo paper, and gives the feeder time on thick paper).
                    val pauseMs = c.settings.value.sheetPauseSeconds.coerceIn(0, 600) * 1000L
                    val chunkSize = if (pauseMs > 0) 1 else q.trayCapacity.coerceAtLeast(1)
                    for ((ci, chunk) in remaining.chunked(chunkSize).withIndex()) {
                        if (c.queue.value.items.firstOrNull { it.id == item.id }?.status == JobStatus.CANCELLED) { record(false); return@use }
                        if (pauseMs > 0 && ci > 0) {
                            notifyText(applicationContext.getString(R.string.notif_sheet_pause, (pauseMs / 1000).toInt()), done, order.size)
                            kotlinx.coroutines.delay(pauseMs)
                        }
                        c.engine.sendSides(printer, job, item.displayName, chunk.map { it to false }) { p ->
                            sent = maxOf(sent, done + p.sidesSent)
                            _progress.value = p.copy(sidesSent = done + p.sidesSent, sidesTotal = order.size)
                            notify(p.itemName, done + p.sidesSent, order.size)
                        }
                        done += chunk.size
                        sent = done
                        group.forEach { g -> setStatus(g.id) { it.copy(sidesDone = done) } }
                        if (done < order.size && pauseMs == 0L) notifyAction(applicationContext.getString(R.string.notif_refill, done, order.size))
                    }
                    } catch (e: Throwable) { record(false); throw e }
                    group.forEach { g -> setStatus(g.id) { it.copy(status = JobStatus.DONE, sidesDone = done, error = null) } }
                    record(true)
                }
            } catch (e: CancellationException) {
                group.forEach { g -> setStatus(g.id) { if (it.status == JobStatus.PRINTING || it.status == JobStatus.PREPARING) it.copy(status = JobStatus.PAUSED) else it } }
                throw e
            } catch (e: IppException) {
                com.printrev.core.Diag.error("print", "'${item.displayName}' failed (${e.userKey})", e)
                group.forEach { g -> setStatus(g.id) { it.copy(status = JobStatus.FAILED, error = e.userKey) } }
            } catch (e: DocumentException) {
                com.printrev.core.Diag.error("print", "'${item.displayName}' could not be opened (${e.key})", e)
                group.forEach { g -> setStatus(g.id) { it.copy(status = JobStatus.FAILED, error = e.key) } }
            } catch (e: OutOfMemoryError) {
                com.printrev.core.Diag.log("print", "'${item.displayName}' out of memory")
                group.forEach { g -> setStatus(g.id) { it.copy(status = JobStatus.FAILED, error = "out_of_memory") } }
            } catch (e: Exception) {
                com.printrev.core.Diag.error("print", "'${item.displayName}' unexpected", e)
                group.forEach { g -> setStatus(g.id) { it.copy(status = JobStatus.FAILED, error = "unexpected:" + (e.message ?: e.javaClass.simpleName).take(120)) } }
            }
        }
    }

    private suspend fun runDuplexPass() {
        val s = c.duplex.value
        if (!s.active) return
        val printer = c.engine.printer(s.printerId) ?: run { c.duplex.update { it.copy(error = "no_printer") }; return }
        val knownPath = com.printrev.app.data.AssetPrinterDb.match(c.printerDb, printer)?.paperPath(printer.id)
        val profile = c.settings.value.paperPathFor(printer.id, knownPath)
        // Started for another pass than the one that is due now (a double tap): never print a pass twice.
        val due = inputData.getInt(KEY_PHASE, s.phase)
        if (due != s.phase || (s.phase != DuplexSession.PHASE_READY && s.phase != DuplexSession.PHASE_FLIP)) return
        val front = s.phase == DuplexSession.PHASE_READY
        c.duplex.update { it.copy(phase = if (front) DuplexSession.PHASE_FRONTS else DuplexSession.PHASE_BACKS, error = null) }
        try {
            val caps = printer.capabilities ?: c.engine.refreshCapabilities(printer)
            c.engine.prepare(s.items, s.settings, caps).use { job ->
                val counts = job.sidesByFile.map { it.size }
                val session = c.duplex.update { it.copy(fileSideCounts = counts) }
                val plan = DuplexPlans.plan(session, profile, c.settings.value.duplexChunkSheets)
                val chunk = plan.chunks.getOrNull(session.chunkIndex) ?: run { c.duplex.update { it.copy(active = false) }; return@use }
                val steps = DuplexPlans.mapSteps(session, if (front) chunk.pass1 else chunk.pass2)
                val name = s.items.firstOrNull()?.displayName ?: "PrintRev"
                c.engine.sendDuplexPass(printer, job, name, steps) { p -> _progress.value = p; notify(p.itemName, p.sidesSent, p.sidesTotal) }
                if (front) {
                    c.duplex.update { it.copy(phase = DuplexSession.PHASE_FLIP, frontsDoneAt = System.currentTimeMillis()) }
                    notifyAction(applicationContext.getString(R.string.notif_flip))
                } else {
                    val last = session.chunkIndex >= plan.chunks.size - 1
                    c.duplex.update { it.copy(phase = DuplexSession.PHASE_CHUNK_DONE) }
                    if (last && !session.calibration) {
                        val ink = measureInk(job, plan.sheetCount * 2 / s.items.size.coerceAtLeast(1))
                        s.items.forEach { item ->
                            setStatus(item.id) { it.copy(status = JobStatus.DONE, error = null) }
                            c.history.add(HistoryEntry(item.id + "_" + System.currentTimeMillis(), item.displayName, item.uri, printer.name, plan.sheetCount, plan.sheetCount * 2, s.settings, System.currentTimeMillis(), true, ink, inkByPaper = true))
                        }
                    }
                    notifyAction(applicationContext.getString(if (last) R.string.notif_duplex_done else R.string.notif_next_chunk))
                }
            }
        } catch (e: CancellationException) {
            c.duplex.update { it.copy(phase = if (front) DuplexSession.PHASE_READY else DuplexSession.PHASE_FLIP, error = "cancelled") }
            throw e
        } catch (e: IppException) {
            com.printrev.core.Diag.error("duplex", "pass failed (${e.userKey})", e)
            c.duplex.update { it.copy(phase = if (front) DuplexSession.PHASE_READY else DuplexSession.PHASE_FLIP, error = e.userKey) }
        } catch (e: DocumentException) {
            c.duplex.update { it.copy(phase = if (front) DuplexSession.PHASE_READY else DuplexSession.PHASE_FLIP, error = e.key) }
        } catch (e: OutOfMemoryError) {
            com.printrev.core.Diag.log("duplex", "out of memory")
            c.duplex.update { it.copy(phase = if (front) DuplexSession.PHASE_READY else DuplexSession.PHASE_FLIP, error = "out_of_memory") }
        } catch (e: Exception) {
            com.printrev.core.Diag.error("duplex", "pass failed", e)
            c.duplex.update { it.copy(phase = if (front) DuplexSession.PHASE_READY else DuplexSession.PHASE_FLIP, error = "unexpected:" + (e.message ?: "").take(120)) }
        }
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        applicationContext, 0, Intent(applicationContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun notification(text: String, done: Int, total: Int) = run {
        val n = NotificationCompat.Builder(applicationContext, PrintRevApp.CHANNEL_PRINT)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(applicationContext.getString(R.string.notif_printing))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent())
            .setProgress(total, done, total == 0)
            .build()
        if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(NOTIF_ID, n)
    }

    private fun notifyText(text: String, done: Int, total: Int) {
        try { NotificationManagerCompat.from(applicationContext).notify(NOTIF_ID, notification(text, done, total).notification) }
        catch (_: SecurityException) {}
    }

    private fun notify(name: String, done: Int, total: Int) {
        try { NotificationManagerCompat.from(applicationContext).notify(NOTIF_ID, notification(applicationContext.getString(R.string.notif_progress, name, done, total), done, total).notification) }
        catch (_: SecurityException) {}
    }

    private fun notifyAction(text: String) {
        val n = NotificationCompat.Builder(applicationContext, PrintRevApp.CHANNEL_ACTION)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(applicationContext.getString(R.string.app_name))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .build()
        try { NotificationManagerCompat.from(applicationContext).notify(ACTION_ID, n) } catch (_: SecurityException) {}
    }

    /**
     * How much of each ink [sides] sides of this job used, from up to three of its pages drawn small.
     * Feeds the tank estimate, so a page of photos counts for more than a page of text.
     */
    private fun measureInk(job: com.printrev.app.print.PreparedJob, sides: Int): com.printrev.core.model.InkUse? = try {
        val all = job.sidesByFile.flatten()
        val picks = listOf(0, all.size / 2, all.size - 1).filter { it in all.indices }.distinct()
        var c0 = 0.0; var m0 = 0.0; var y0 = 0.0; var k0 = 0.0
        for (i in picks) {
            val raster = com.printrev.app.render.SideRaster(all[i], job.fmt, { job.docs[it] }, false, job.settings.mirror, job.lut, job.settings.watermarkText, maxSourcePx = 400)
            val bmp = raster.toBitmap(minOf(1f, 160f / maxOf(job.fmt.widthPx, job.fmt.heightPx)))
            raster.close()
            val px = IntArray(bmp.width * bmp.height).also { bmp.getPixels(it, 0, bmp.width, 0, 0, bmp.width, bmp.height) }
            bmp.recycle()
            val cov = com.printrev.core.ink.InkCost.coverage(px)
            c0 += cov.c; m0 += cov.m; y0 += cov.y; k0 += cov.k
        }
        val n = picks.size.coerceAtLeast(1)
        com.printrev.core.ink.InkEstimator.use(com.printrev.core.ink.Coverage(c0 / n, m0 / n, y0 / n, k0 / n), sides, job.settings)
    } catch (e: Throwable) {
        null
    }

    companion object {
        const val KEY_MODE = "mode"
        const val KEY_ONLY = "only"
        const val KEY_PHASE = "phase"
        const val MODE_QUEUE = "queue"
        const val MODE_DUPLEX = "duplex"
        const val WORK_NAME = "printrev_print"
        private const val NOTIF_ID = 1001
        private const val ACTION_ID = 1002

        private val _progress = MutableStateFlow<Progress?>(null)
        val progress: StateFlow<Progress?> get() = _progress

        private val turn = Mutex()

        // New work lines up behind whatever is printing. Dropping it instead (KEEP) lost the rest of the queue
        // when it was started during a single test page, or right after cancelling a file.
        fun startQueue(context: Context) = enqueue(context, MODE_QUEUE)
        /** Prints one queue item and stops; if the queue is already running, the item simply joins it. */
        fun startOne(context: Context, itemId: String) = enqueue(context, MODE_QUEUE, itemId)
        fun startDuplexPass(context: Context) = enqueue(context, MODE_DUPLEX)
        fun cancel(context: Context) { WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME) }

        private fun enqueue(context: Context, mode: String, only: String? = null) {
            val req = OneTimeWorkRequestBuilder<PrintWorker>().setInputData(workDataOf(KEY_MODE to mode, KEY_ONLY to only, KEY_PHASE to context.container.duplex.value.phase)).build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, req)
        }
        fun workInfo(context: Context) = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(WORK_NAME)
    }
}
