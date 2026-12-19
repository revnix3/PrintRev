package com.printrev.translate

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Runs only when -Dprintrev.models points at a folder with en-ar/ and ar-en/ packs. */
class MarianTest {
    private val root = System.getProperty("printrev.models").orEmpty()

    @Test fun translatesBothWays() {
        assumeTrue(root.isNotEmpty() && File(root, "en-ar").isDirectory)
        val t = Translator(File(root), beams = (System.getProperty("beams") ?: "3").toInt())
        val samples = listOf(
            "en" to "The printer is out of paper. Please load more sheets and press OK.",
            "en" to "Scanning a document takes about ten seconds.",
            "en" to "Generate, analyse and plot basic discrete-time signals, namely the unit step function and the unit impulse.",
            "en" to "These basic signals are the building blocks of every digital communication system.",
            "en" to "Use the stem function in MATLAB to draw discrete-time sequences.",
            "ar" to "الطابعة متصلة بالشبكة اللاسلكية في المكتب.",
            "ar" to "أرسل لي الملف قبل الاجتماع غدا من فضلك.",
        )
        for ((lang, s) in samples) {
            val to = if (lang == "en") "ar" else "en"
            val t0 = System.nanoTime()
            val out = t.translateParagraph(s, lang, to)
            println("$lang→$to  ${(System.nanoTime() - t0) / 1_000_000} ms\n  $s\n  $out")
        }
        t.close()
    }
}
