package com.printrev.translate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextKitTest {
    @Test fun detectsLanguages() {
        assertEquals("ar", LangDetect.detect("هذه طابعة جديدة تعمل عبر الشبكة"))
        assertEquals("en", LangDetect.detect("The printer is on the network and it works."))
        assertEquals("fr", LangDetect.detect("Le document est dans la file pour vous."))
        assertEquals("de", LangDetect.detect("Die Datei ist nicht auf dem Drucker und das ist gut."))
    }

    @Test fun mathIsKept() {
        assertTrue(TextKit.isMath("E = mc²"))
        assertTrue(TextKit.isMath("f(x) = 2x + 1"))
        assertTrue(TextKit.isMath("12.5 34.0 7"))
        assertFalse(TextKit.isMath("The total is the sum of all pages printed this month."))
        assertFalse(TextKit.isMath("Print the file now"))
    }

    @Test fun splitsSentences() {
        val s = TextKit.sentences("Dr. Smith printed 3.5 pages. Then he left! Did it work? هل نجح؟ نعم.")
        assertEquals(listOf("Dr. Smith printed 3.5 pages.", "Then he left!", "Did it work?", "هل نجح؟", "نعم."), s)
    }

    @Test fun groupsParagraphs() {
        val l = listOf(
            TextLine("A long first line of the opening para-", 0, 0f, 0f, 100f, 10f),
            TextLine("graph goes on here.", 0, 0f, 12f, 40f, 22f),
            TextLine("Second paragraph after a gap.", 0, 0f, 40f, 100f, 50f),
            TextLine("x = y + 2", 0, 0f, 52f, 30f, 62f),
        )
        val b = TextKit.paragraphs(l)
        assertEquals(3, b.size)
        assertEquals("A long first line of the opening paragraph goes on here.", b[0].text)
        assertTrue(b[2].keep)
    }

    @Test fun rtlFix() {
        // A recogniser that reads left to right sees "2023 ماع" on the page for "عام 2023".
        assertEquals("عام 2023", Ctc.fixRtl("2023 ماع"))
    }

    @Test fun findsLines() {
        val w = 200; val h = 100
        val px = ByteArray(w * h) { 255.toByte() }
        fun bar(y0: Int, y1: Int) { for (y in y0 until y1) for (x in 20 until 180) if (x % 7 != 0) px[y * w + x] = 0 }
        bar(10, 22); bar(40, 52); bar(70, 82)
        val lines = LineFinder.lines(Gray(w, h, px))
        assertEquals(3, lines.size)
        assertTrue(lines[1].top in 35..40 && lines[1].bottom in 52..57)
    }

    @Test fun sharesTranslationOverLines() {
        val l = listOf(TextLine("a", 0, 0f, 0f, 100f, 10f), TextLine("b", 0, 0f, 12f, 100f, 22f), TextLine("c", 0, 0f, 24f, 50f, 34f))
        val m = TextKit.share("one two three four five six seven eight nine ten", l)
        assertEquals(3, m.size)
        assertEquals("one two three four five six seven eight nine ten", m.values.joinToString(" "))
        assertTrue(m.getValue(l[2]).split(" ").size <= 3)
    }

    @Test fun routes() {
        assertEquals(listOf("ar-en"), Catalog.route("ar", "en")!!.map { it.id })
        assertEquals(listOf("fr-en", "en-ar"), Catalog.route("fr", "ar")!!.map { it.id })
    }
}
