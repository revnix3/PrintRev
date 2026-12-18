package com.printrev.core.duplex

import kotlinx.serialization.Serializable

@Serializable
enum class ReloadOrder { FORWARD, REVERSE }

@Serializable
enum class BindingEdge { LONG, SHORT }

/**
 * How paper behaves when the user turns the printed stack over and puts it back.
 * Learned once per printer with the two-sheet test (see [DuplexPlanner.interpretCalibration]).
 * [backRotation] is measured for long-edge binding.
 */
@Serializable
data class PaperPathProfile(
    val printerId: String,
    val reloadOrder: ReloadOrder = ReloadOrder.FORWARD,
    val backRotation: Int = 0,
    val flipInstructionId: String = FLIP_BOOK_PAGE_REAR_TRAY,
    val verified: Boolean = false,
) {
    companion object {
        /** "Take the stack as it came out, turn it over like a book page, put it back in the rear tray, blank side up." */
        const val FLIP_BOOK_PAGE_REAR_TRAY = "book_page_rear_tray"

        /** Unverified starting guess for a Canon PIXMA G3410. */
        fun g3410Default(printerId: String) = PaperPathProfile(printerId, ReloadOrder.FORWARD, 0, FLIP_BOOK_PAGE_REAR_TRAY, verified = false)
    }
}

/** Page [page] (0-based) of input file [file] (0-based). */
@Serializable
data class PageRef(val file: Int, val page: Int)

/** A physical sheet. A null side is blank. [index] is 0-based (S1 has index 0). */
data class Sheet(val index: Int, val front: PageRef?, val back: PageRef?)

/** One page sent to the printer. [page] == null means "send a blank page so the sheet feeds through". */
data class PrintStep(val sheetIndex: Int, val page: PageRef?, val rotation: Int)

data class DuplexChunk(
    val number: Int,
    val sheets: List<Sheet>,
    val pass1: List<PrintStep>,
    val pass2: List<PrintStep>,
    /** Sheets whose back is blank and would be fed first in pass 2: the user takes these out before reloading. */
    val removeBeforeReload: List<Sheet>,
    /** Sheets whose back is blank and would be fed last: nothing is sent for them, they just stay in the tray. */
    val leftInTray: List<Sheet>,
)

data class DuplexPlan(
    val sheets: List<Sheet>,
    val chunks: List<DuplexChunk>,
    val blankPagesAdded: Int,
) {
    val sheetCount: Int get() = sheets.size
}

/** What to do after a jam. */
data class JamRecovery(
    /** Steps to print on a fresh sheet first (front, then the user flips that one sheet, then back). */
    val redoFront: PrintStep?,
    val redoBack: PrintStep?,
    /** Steps that remain in the interrupted pass, in order. */
    val continueWith: List<PrintStep>,
)

object DuplexPlanner {

    /**
     * Steps 1-3 of the algorithm: pad files and pair pages into sheets.
     * front(Si) = page 2i-1, back(Si) = page 2i (1-based), per file when [startEachFileOnNewSheet].
     */
    fun buildSheets(pageCounts: List<Int>, startEachFileOnNewSheet: Boolean): Pair<List<Sheet>, Int> {
        val sides = mutableListOf<PageRef?>()
        var blanks = 0
        pageCounts.forEachIndexed { f, count ->
            require(count >= 0) { "negative page count" }
            for (p in 0 until count) sides += PageRef(f, p)
            if (startEachFileOnNewSheet && count % 2 == 1) { sides += null; blanks++ }
        }
        if (sides.size % 2 == 1) { sides += null; blanks++ }
        val sheets = (0 until sides.size / 2).map { i -> Sheet(i, sides[2 * i], sides[2 * i + 1]) }
        return sheets to blanks
    }

    fun backRotation(profile: PaperPathProfile, binding: BindingEdge): Int =
        ((profile.backRotation + if (binding == BindingEdge.SHORT) 180 else 0) % 360 + 360) % 360

    fun plan(
        pageCounts: List<Int>,
        startEachFileOnNewSheet: Boolean,
        binding: BindingEdge,
        profile: PaperPathProfile,
        chunkSheets: Int = 50,
    ): DuplexPlan {
        require(chunkSheets >= 1)
        val (sheets, blanks) = buildSheets(pageCounts, startEachFileOnNewSheet)
        val rot = backRotation(profile, binding)
        val chunks = sheets.chunked(chunkSheets).mapIndexed { n, chunkSheetsList ->
            buildChunk(n + 1, chunkSheetsList, profile.reloadOrder, rot)
        }
        return DuplexPlan(sheets, chunks, blanks)
    }

    private fun buildChunk(number: Int, sheets: List<Sheet>, order: ReloadOrder, rot: Int): DuplexChunk {
        val pass1 = sheets.map { PrintStep(it.index, it.front, 0) }
        val ordered = if (order == ReloadOrder.FORWARD) sheets else sheets.reversed()
        // Trailing blank backs first (those sheets simply stay in the tray), then leading ones (taken out).
        var end = ordered.size
        while (end > 0 && ordered[end - 1].back == null) end--
        var start = 0
        while (start < end && ordered[start].back == null) start++
        val pass2 = ordered.subList(start, end).map { PrintStep(it.index, it.back, rot) }
        return DuplexChunk(
            number = number,
            sheets = sheets,
            pass1 = pass1,
            pass2 = pass2,
            removeBeforeReload = ordered.subList(0, start).toList(),
            leftInTray = ordered.subList(end, ordered.size).toList(),
        )
    }

    /**
     * Jam handling. [pass] is 1 or 2; [failedSheetIndex] is the sheet that jammed.
     * Pass 1: simply continue from the failed sheet (its front was not printed).
     * Pass 2: the sheet is spoiled (front done, back failed), so reprint it on a fresh sheet as a
     * one-sheet duplex job, then continue pass 2 after it.
     */
    fun jamRecovery(chunk: DuplexChunk, pass: Int, failedSheetIndex: Int): JamRecovery {
        require(pass == 1 || pass == 2)
        val steps = if (pass == 1) chunk.pass1 else chunk.pass2
        val pos = steps.indexOfFirst { it.sheetIndex == failedSheetIndex }
        require(pos >= 0) { "sheet $failedSheetIndex is not in pass $pass of chunk ${chunk.number}" }
        return if (pass == 1) {
            JamRecovery(null, null, steps.subList(pos, steps.size).toList())
        } else {
            val sheet = chunk.sheets.first { it.index == failedSheetIndex }
            JamRecovery(
                redoFront = PrintStep(sheet.index, sheet.front, 0),
                redoBack = steps[pos],
                continueWith = steps.subList(pos + 1, steps.size).toList(),
            )
        }
    }

    /** Two test sheets: fronts carry 1 and 2 with an UP arrow; backs repeat the number and the arrow. */
    fun calibrationPlan(profile: PaperPathProfile): DuplexPlan =
        plan(listOf(4), startEachFileOnNewSheet = true, binding = BindingEdge.LONG, profile = profile, chunkSheets = 2)

    /**
     * Updates the profile from the user's answers after the test sheets.
     * numbersMatch == false -> the stack is fed in the opposite order; arrowsSameDirection == false -> backs need 180°.
     */
    fun interpretCalibration(current: PaperPathProfile, numbersMatch: Boolean, arrowsSameDirection: Boolean): PaperPathProfile {
        val order = if (numbersMatch) current.reloadOrder else when (current.reloadOrder) {
            ReloadOrder.FORWARD -> ReloadOrder.REVERSE
            ReloadOrder.REVERSE -> ReloadOrder.FORWARD
        }
        val rotation = if (arrowsSameDirection) current.backRotation else (current.backRotation + 180) % 360
        return current.copy(reloadOrder = order, backRotation = rotation, verified = true)
    }

    /** Logical pages after N-up. */
    fun pagesAfterNUp(pages: Int, nUp: Int): Int = if (pages == 0) 0 else (pages + nUp - 1) / nUp

    fun estimateSheets(pageCounts: List<Int>, startEachFileOnNewSheet: Boolean): Int =
        buildSheets(pageCounts, startEachFileOnNewSheet).first.size
}
