package com.printrev.translate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test fun fillsEachLineWithItsShare() {
        val wide = FloatArray(10) { 1f }
        val fit = TextKit.fit(wide, 0.25f, floatArrayOf(100f, 100f, 50f), max = 10f, min = 5f)!!
        assertEquals(10f, fit.size, 0.01f)
        assertEquals(10, fit.counts.sum())
        assertTrue(fit.counts.all { it > 0 })
        // Too much text for the lines at any allowed size.
        assertNull(TextKit.fit(FloatArray(60) { 1f }, 0.25f, floatArrayOf(100f, 100f), 10f, 5f))
        // It shrinks the letters only as far as needed.
        assertTrue(TextKit.fit(FloatArray(14) { 1f }, 0.25f, floatArrayOf(100f, 50f), 10f, 5f)!!.size in 6f..9.5f)
    }

    @Test fun codeStaysAsTyped() {
        for (c in listOf("grid on;", "clc; clear all; close all;", "n = -10:10;", "stem(n, x);", "end", "hold on", "for k = 1:10", "x = zeros(1, 21);",
            "xlabel('n'), ylabel('x[n]')", "if (a > b) {", "int main() {", "printf(\"Hello %d\", x);", "import numpy as np;", "def area(r):", "}"))
            assertTrue(c, Code.isCode(c))
        for (t in listOf("The signal ends here.", "For example, the filter removes noise.", "If the switch is on, the lamp lights.", "Figure 3 shows the output (see below).",
            "Objective: Generate and plot basic signals", "Return the form before Monday.", "Press OK; then wait.", "Results and Discussion"))
            assertFalse(t, Code.isCode(t))
        assertEquals("the gain", "x = 2; % the gain".let { it.substring(Code.commentAt(it)) })
        assertEquals("Plot the signal", "% Plot the signal".let { it.substring(Code.commentAt(it)) })
        assertEquals(-1, Code.commentAt("printf(\"100% sure\");"))
        assertEquals(-1, Code.commentAt("About 20 % of the pages"))
        assertEquals(-1, Code.commentAt("See https://example.org/page for more"))
        val b = TextKit.paragraphs(listOf(TextLine("n = -10:10; % time axis", 0, 0f, 0f, 230f, 10f), TextLine("grid on;", 0, 0f, 12f, 80f, 22f)))
        assertEquals("time axis", b[0].text); assertTrue(b[0].lines[0].left > 100f); assertTrue(b[1].keep)
    }

    @Test fun formulasTravelAsMarks() {
        val m = Masks.hide("Study signals such as u[n + 3] and u[n − 3] in lab_2.pdf.")
        assertEquals("Study signals such as {1} and {2} in {3}.", m.text)
        assertEquals("u[n − 3]", m.parts[1])
        assertNull(Masks.show("ادرس {1} و {1}", m))
        assertEquals("Build the signal {1}.", Masks.hide("Build the signal y[n] = u[n + 3] − u[n − 3] + δ[n − 5].").text)
        assertEquals("Define the time window {1}", Masks.hide("Define the time window n = −10:10").text)
        assertEquals("The printer (HP) is ready and it has 3 trays.", Masks.hide("The printer (HP) is ready and it has 3 trays.").text)
    }

    @Test fun arabicTerms() {
        assertEquals("النتائج والمناقشة", ArabicPolish.title("Results and Discussion"))
        assertEquals("الهدف:", ArabicPolish.title("Objective:"))
        assertTrue("دالة خطوة الوحدة" in ArabicPolish.fix("the unit step function", "وظيفة وحدة الخطوة"))
        assertEquals("الجهد، والتيار", ArabicPolish.tidy("الجهد ، و التيار"))
    }

    @Test fun twoColumnsAreReadOneAfterTheOther() {
        val l = (0 until 8).flatMap { i -> listOf(
            TextLine("left words number $i go here", 0, 0f, i * 12f, 95f, i * 12f + 10f),
            TextLine("right words number $i go here", 0, 105f, i * 12f + 1f, 200f, i * 12f + 11f)) }
        val o = Lines.readingOrder(l)
        assertTrue(o.take(8).all { it.text.startsWith("left") })
    }

    @Test fun arabicWordsReadFromTheRight() {
        val w = listOf(PdfWord("2023", 0f, 0f, 20f, 10f), PdfWord("عام", 25f, 0f, 40f, 10f), PdfWord("في", 45f, 0f, 55f, 10f), PdfWord("cell", 200f, 0f, 220f, 10f))
        assertEquals(listOf("في عام 2023", "cell"), Lines.build(w, 0).map { it.text })
    }

    @Test fun routes() {
        assertEquals(listOf("hq-ar-en"), Catalog.route("ar", "en")!!.map { it.id })
        assertEquals(listOf("hq-fr-en", "hq-en-ar"), Catalog.route("fr", "ar")!!.map { it.id })
        // A phone that only has the light pack keeps working with it.
        assertEquals(listOf("en-ar"), Catalog.route("en", "ar") { it.id == "en-ar" }!!.map { it.id })
    }
}
