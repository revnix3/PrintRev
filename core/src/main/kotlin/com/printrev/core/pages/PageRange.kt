package com.printrev.core.pages

import com.printrev.core.model.PageSubset

/**
 * Parses page ranges such as "1-5, 8, 11-" (open end means "to the last page").
 * Accepts Arabic-Indic digits and the Arabic comma. Pages are 1-based in the text and
 * 0-based in the result. Invalid parts throw [PageRangeException].
 */
object PageRange {
    fun normalizeDigits(text: String): String = buildString {
        for (c in text) append(
            when (c) {
                in '\u0660'..'\u0669' -> '0' + (c - '\u0660')
                in '\u06F0'..'\u06F9' -> '0' + (c - '\u06F0')
                '\u060C', ';' -> ','
                '\u2013', '\u2014', '\u2212' -> '-'
                else -> c
            }
        )
    }

    fun parse(text: String, pageCount: Int): List<Int> {
        require(pageCount >= 0)
        val clean = normalizeDigits(text).replace(" ", "")
        if (clean.isEmpty()) return (0 until pageCount).toList()
        val result = mutableListOf<Int>()
        for (part in clean.split(',')) {
            if (part.isEmpty()) continue
            val dash = part.indexOf('-')
            if (dash < 0) {
                val p = part.toIntOrNull() ?: throw PageRangeException(part)
                if (p < 1 || p > pageCount) throw PageRangeException(part)
                result += p - 1
            } else {
                val a = part.substring(0, dash).ifEmpty { "1" }.toIntOrNull() ?: throw PageRangeException(part)
                val b = part.substring(dash + 1).ifEmpty { pageCount.toString() }.toIntOrNull() ?: throw PageRangeException(part)
                if (a < 1 || b > pageCount || a > b) throw PageRangeException(part)
                for (p in a..b) result += p - 1
            }
        }
        return result
    }

    /**
     * The reverse of [parse]: 0-based pages to the shortest text, "1-3,7,9-". Empty text when every page
     * is chosen, so the job prints "all pages" exactly as before. Duplicates are dropped and order sorted.
     */
    fun format(pages: Collection<Int>, pageCount: Int): String {
        val sorted = pages.filter { it in 0 until pageCount }.toSortedSet().toList()
        if (sorted.size == pageCount) return ""
        if (sorted.isEmpty()) return ""
        val parts = mutableListOf<String>()
        var start = sorted[0]
        var prev = start
        fun flush() {
            parts += when {
                start == prev -> "${start + 1}"
                else -> "${start + 1}-${prev + 1}"
            }
        }
        for (i in 1 until sorted.size) {
            val p = sorted[i]
            if (p == prev + 1) { prev = p; continue }
            flush(); start = p; prev = p
        }
        flush()
        return parts.joinToString(",")
    }

    fun isValid(text: String, pageCount: Int): Boolean = try { parse(text, pageCount); true } catch (e: PageRangeException) { false }

    /** Range, then odd/even subset (by printed position, 1-based), then optional reverse. */
    fun select(text: String, pageCount: Int, subset: PageSubset, reverse: Boolean): List<Int> {
        var pages = parse(text, pageCount)
        pages = when (subset) {
            PageSubset.ALL -> pages
            PageSubset.ODD -> pages.filter { (it + 1) % 2 == 1 }
            PageSubset.EVEN -> pages.filter { (it + 1) % 2 == 0 }
        }
        return if (reverse) pages.reversed() else pages
    }
}

class PageRangeException(val part: String) : IllegalArgumentException("Invalid page range part: $part")
