package com.printrev.core

import com.printrev.core.model.PageSubset
import com.printrev.core.pages.PageRange
import com.printrev.core.pages.PageRangeException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PageRangeTest {
    @Test fun basic() = assertEquals(listOf(0, 1, 2, 3, 4, 7, 10, 11), PageRange.parse("1-5,8,11-", 12))
    @Test fun empty() = assertEquals(listOf(0, 1, 2), PageRange.parse("  ", 3))
    @Test fun arabicDigitsAndComma() = assertEquals(listOf(0, 1, 4), PageRange.parse("١-٢، ٥", 6))
    @Test fun openStart() = assertEquals(listOf(0, 1, 2), PageRange.parse("-3", 9))
    @Test(expected = PageRangeException::class) fun outOfRange() { PageRange.parse("1-20", 10) }
    @Test(expected = PageRangeException::class) fun reversedRange() { PageRange.parse("5-2", 10) }
    @Test fun invalid() = assertFalse(PageRange.isValid("a-b", 10))
    @Test fun oddEvenReverse() {
        assertEquals(listOf(0, 2, 4), PageRange.select("", 6, PageSubset.ODD, false))
        assertEquals(listOf(5, 3, 1), PageRange.select("", 6, PageSubset.EVEN, true))
        assertEquals(listOf(2, 4), PageRange.select("2-5", 6, PageSubset.ODD, false))
    }
    @Test fun formatRuns() {
        assertEquals("1-3,7,9-10", PageRange.format(listOf(0, 1, 2, 6, 8, 9), 12))
        assertEquals("", PageRange.format(listOf(0, 1, 2), 3))
        assertEquals("2", PageRange.format(listOf(1, 1), 3))
    }
    @Test fun formatRoundTrip() {
        val pages = listOf(0, 3, 4, 5, 9)
        assertEquals(pages, PageRange.parse(PageRange.format(pages, 10), 10))
    }
}
