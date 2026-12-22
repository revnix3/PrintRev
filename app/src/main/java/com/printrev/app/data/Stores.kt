package com.printrev.app.data

import android.content.Context
import com.printrev.core.Diag
import com.printrev.core.model.HistoryEntry
import com.printrev.core.model.PrintSettings
import com.printrev.core.model.QueueItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

val AppJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }

/**
 * A small persistent value: kept in memory as a StateFlow and written atomically to a JSON file in the
 * app's private storage after every change. Used instead of Room/DataStore to keep the project simple;
 * the queue is short and rewrites are cheap.
 */
class JsonStore<T>(context: Context, name: String, private val serializer: KSerializer<T>, default: T) {
    private val file = File(context.filesDir, name)
    private val lock = Any()
    private val state = MutableStateFlow(load() ?: default)
    private val writeWaiting = AtomicBoolean(false)
    val flow: StateFlow<T> get() = state
    val value: T get() = state.value

    private fun load(): T? = try {
        if (file.exists()) AppJson.decodeFromString(serializer, file.readText()) else null
    } catch (e: Exception) {
        // Keep the unreadable file beside the new one instead of losing it silently.
        runCatching { file.copyTo(File(file.parentFile, file.name + ".bad"), overwrite = true) }
        Diag.log("store", "${file.name} could not be read (${e.javaClass.simpleName}); starting fresh")
        null
    }

    fun update(transform: (T) -> T): T = synchronized(lock) {
        val next = transform(state.value)
        state.value = next
        // The file is written off the caller's thread; changes in quick succession share one write.
        if (writeWaiting.compareAndSet(false, true)) disk.execute { writeWaiting.set(false); write(state.value) }
        next
    }

    private fun write(value: T) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(AppJson.encodeToString(serializer, value))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    private companion object { val disk: ExecutorService = Executors.newSingleThreadExecutor() }
}

class HistoryStore(context: Context) {
    private val store = JsonStore(context, "history.json", ListSerializer(HistoryEntry.serializer()), emptyList())
    val flow get() = store.flow
    fun add(e: HistoryEntry) { store.update { (listOf(e) + it).take(MAX) } }
    fun clear() { store.update { emptyList() } }
    companion object { const val MAX = 300 }
}

/** State of a manual two-sided job, saved so the wizard can continue after the app is closed. */
@Serializable
data class DuplexSession(
    val active: Boolean = false,
    /** Files in this job, in order (one "file" each in the plan). Copies of queue items, or a test page. */
    val items: List<QueueItem> = emptyList(),
    val copies: Int = 1,
    val settings: PrintSettings = PrintSettings(),
    val printerId: String? = null,
    /** Side counts per planned file (after layout). */
    val fileSideCounts: List<Int> = emptyList(),
    val chunkIndex: Int = 0,
    /** 0 = about to print fronts, 1 = fronts printing, 2 = waiting for user to flip, 3 = backs printing, 4 = chunk done */
    val phase: Int = 0,
    val error: String? = null,
    /** Set during a calibration run. */
    val calibration: Boolean = false,
    val startedAt: Long = 0,
    val frontsDoneAt: Long = 0,
) {
    companion object {
        const val PHASE_READY = 0
        const val PHASE_FRONTS = 1
        const val PHASE_FLIP = 2
        const val PHASE_BACKS = 3
        const val PHASE_CHUNK_DONE = 4
    }
}
