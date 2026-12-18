package com.printrev.app.print

import com.printrev.app.data.DuplexSession
import com.printrev.core.duplex.BindingEdge
import com.printrev.core.duplex.DuplexPlan
import com.printrev.core.duplex.DuplexPlanner
import com.printrev.core.duplex.PageRef
import com.printrev.core.duplex.PaperPathProfile
import com.printrev.core.duplex.PrintStep
import com.printrev.core.model.DuplexMode

/** Turns a saved duplex session into the planner's plan, and maps planned files back to prepared files. */
object DuplexPlans {
    fun binding(s: DuplexSession) = if (s.settings.duplex == DuplexMode.MANUAL_SHORT_EDGE) BindingEdge.SHORT else BindingEdge.LONG

    /** Each copy is planned as its own run of files so two copies never share a sheet. */
    fun plannedCounts(s: DuplexSession): List<Int> = (0 until s.copies.coerceAtLeast(1)).flatMap { s.fileSideCounts }

    fun plan(s: DuplexSession, profile: PaperPathProfile, chunkSheets: Int): DuplexPlan =
        DuplexPlanner.plan(plannedCounts(s), s.settings.startEachFileOnNewSheet, binding(s), profile, chunkSheets)

    /** Planned file index -> prepared file index. */
    fun mapSteps(s: DuplexSession, steps: List<PrintStep>): List<PrintStep> {
        val n = s.fileSideCounts.size.coerceAtLeast(1)
        return steps.map { st -> st.copy(page = st.page?.let { PageRef(it.file % n, it.page) }) }
    }
}
