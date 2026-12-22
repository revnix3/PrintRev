package com.printrev.translate

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Runs only when -Dprintrev.models points at a folder with en-ar/ and ar-en/ packs. */
class MarianTest {
    private val root = System.getProperty("printrev.models").orEmpty()

    @Test fun translatesBothWays() {
        assumeTrue(root.isNotEmpty() && File(root, "hq-en-ar").isDirectory)
        val t = Translator(File(root), beams = (System.getProperty("beams") ?: "4").toInt())
        val samples = listOf(
            "en" to "The printer is out of paper. Please load more sheets and press OK.",
            "en" to "Scanning a document takes about ten seconds.",
            "en" to "Generate, analyse and plot basic discrete-time signals, namely the unit step function and the unit impulse.",
            "en" to "These basic signals are the building blocks of every digital communication system.",
            "en" to "Use the stem function in MATLAB to draw discrete-time sequences.",
            "en" to "Experiment 2: Unit Step and Impulse Signals",
            "en" to "2. Study time shifting of signals such as u[n + 3] and u[n − 3].",
            "en" to "4. Build the composite signal y[n] = u[n + 3] − u[n − 3] + δ[n − 5].",
            "en" to "Define the time window n = −10:10",
            "en" to "Generate the signals and plot each one with stem",
            "en" to "Plot the impulse response of the low-pass filter to avoid aliasing.",
            "en" to "LAB REPORT: DISCRETE TIME SIGNALS",
            "en" to "The café costs 5 € → cheap ☕.",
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
