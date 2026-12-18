package com.printpro.core.layout

import com.printpro.core.duplex.PageRef

/** Order in which single-sided sides are sent. Duplex order comes from DuplexPlanner. */
object PrintOrder {
    /**
     * [sideCount] sides of one file, [copies] times. Collated: 1 2 3 1 2 3. Uncollated: 1 1 2 2 3 3.
     * [file] is the index used in the returned refs.
     */
    fun simplex(file: Int, sideCount: Int, copies: Int, collate: Boolean): List<PageRef> {
        val c = copies.coerceIn(1, 999)
        return if (collate) (0 until c).flatMap { (0 until sideCount).map { s -> PageRef(file, s) } }
        else (0 until sideCount).flatMap { s -> List(c) { PageRef(file, s) } }
    }

    /** For duplex with copies, each copy is planned as its own file so copies never share a sheet. */
    fun duplexFileCounts(sideCount: Int, copies: Int): List<Int> = List(copies.coerceIn(1, 999)) { sideCount }
}
