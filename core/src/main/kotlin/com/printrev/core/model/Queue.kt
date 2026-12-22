package com.printrev.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class JobStatus { WAITING, PREPARING, PRINTING, PAUSED, NEEDS_USER, DONE, FAILED, CANCELLED }

@Serializable
enum class SourceKind { PDF, IMAGE, TEXT, TEST_PAGE }

/** One file in the queue. [uri] is a content:// or file:// string the app can open again. */
@Serializable
data class QueueItem(
    val id: String,
    val uri: String,
    val displayName: String,
    val mimeType: String,
    val kind: SourceKind,
    val pageCount: Int? = null,
    /** null = use the batch settings. */
    val settings: PrintSettings? = null,
    val status: JobStatus = JobStatus.WAITING,
    /** Number of sheet sides already accepted by the printer, so a restart never prints them twice. */
    val sidesDone: Int = 0,
    val ippJobId: Int? = null,
    val error: String? = null,
    val password: String? = null,
    val addedAt: Long = 0,
)

@Serializable
data class QueueState(
    val items: List<QueueItem> = emptyList(),
    val batchSettings: PrintSettings = PrintSettings(),
    val printerId: String? = null,
    val paused: Boolean = false,
    /** Sheets the tray holds (100 plain sheets on a G3410). */
    val trayCapacity: Int = 100,
)

@Serializable
data class HistoryEntry(
    val id: String,
    val displayName: String,
    val uri: String,
    val printerName: String,
    val sheets: Int,
    val sides: Int,
    val settings: PrintSettings,
    val finishedAt: Long,
    val ok: Boolean,
    /** Ink the job used, in pages of the bottle-yield standard (5 % cover) per ink; null for older entries. */
    val ink: InkUse? = null,
    /** True when [ink] already allows for the paper size, paper type and quality (since 0.11). */
    val inkByPaper: Boolean = false,
)

/** Ink used by a job per tank, counted in "standard pages" (one = one side with 5 % of that ink). */
@Serializable
data class InkUse(val k: Double = 0.0, val c: Double = 0.0, val m: Double = 0.0, val y: Double = 0.0) {
    operator fun plus(o: InkUse) = InkUse(k + o.k, c + o.c, m + o.m, y + o.y)
    operator fun times(f: Double) = InkUse(k * f, c * f, m * f, y * f)
    fun of(tank: Tank): Double = when (tank) { Tank.K -> k; Tank.C -> c; Tank.M -> m; Tank.Y -> y }
}

/** The four tanks of a CMYK tank printer. */
@Serializable
enum class Tank { K, C, M, Y }

/** How a tank level became known. */
@Serializable
enum class TankSource { REFILL, PHOTO, MANUAL }

/** A known level of one tank at one moment; the estimate counts printing from there. */
@Serializable
data class TankReading(val tank: Tank, val level: Float, val at: Long, val source: TankSource)

/** Splits [sheetsNeeded] into refills for a tray holding [capacity] sheets. */
object TrayPlanner {
    fun refills(sheetsNeeded: Int, capacity: Int): List<Int> {
        require(capacity > 0)
        if (sheetsNeeded <= 0) return emptyList()
        val out = mutableListOf<Int>()
        var left = sheetsNeeded
        while (left > 0) { val n = minOf(left, capacity); out += n; left -= n }
        return out
    }
}
