package com.printrev.translate

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/** Runs only when -Dprintrev.models has ocr-ar/, ocr-latin/ and the test pictures. */
class OcrTest {
    private val root = System.getProperty("printrev.models").orEmpty()

    private fun gray(f: File): Gray {
        val img = ImageIO.read(f)
        val px = ByteArray(img.width * img.height)
        for (y in 0 until img.height) for (x in 0 until img.width) px[y * img.width + x] = (img.getRGB(x, y) and 0xFF).toByte()
        return Gray(img.width, img.height, px)
    }

    @Test fun readsArabicAndLatin() {
        assumeTrue(root.isNotEmpty() && File(root, "ocr-ar").isDirectory)
        for ((pic, pack, rtl) in listOf(Triple("test-ar.png", "ocr-ar", true), Triple("test-en.png", "ocr-latin", false))) {
            val g = gray(File(root, pic))
            val boxes = LineFinder.lines(g)
            LineReader(File(root, pack), 2, rtl).use { r ->
                val t0 = System.nanoTime()
                val text = LineReader(File(root, "ocr-latin"), 2, false).use { lat -> boxes.map { r.readMixed(g, it, if (rtl) lat else null) } }
                println("$pic ${boxes.size} lines, ${(System.nanoTime() - t0) / 1_000_000} ms")
                text.forEach { println("  $it") }
            }
        }
    }
}
