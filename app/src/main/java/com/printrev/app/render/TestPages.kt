package com.printrev.app.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import com.printrev.core.color.ColorAdjustments
import com.printrev.core.color.RingAround
import kotlin.math.max

/**
 * Pages the app draws itself. They are addressed as printrev://test/<name>?args so they can sit in
 * the queue like files.
 */
object TestPages {
    const val RULER = "ruler"
    const val DUPLEX_CAL = "duplexcal"
    const val COLOR_CHECK = "colorcheck"
    const val RING = "ring"
    const val CAL_CHART = "calchart"
    const val CAM_CAL = "camcal"
    const val NOZZLE = "nozzle"

    /** Pages that test colour: printed without any saved colour profile on top. */
    fun isCalibration(uri: String): Boolean =
        uri.startsWith("printrev://test/$RING") || uri.startsWith("printrev://test/$CAL_CHART") || uri.startsWith("printrev://test/$CAM_CAL")

    private fun adjArgs(a: ColorAdjustments) =
        "b=${a.brightness}&c=${a.contrast}&s=${a.saturation}&gm=${a.gamma}&r=${a.redGain}&g=${a.greenGain}&bl=${a.blueGain}&bp=${a.blackPoint}"

    private fun adjFrom(uri: Uri) = ColorAdjustments(
        brightness = uri.getQueryParameter("b")?.toDoubleOrNull() ?: 0.0,
        contrast = uri.getQueryParameter("c")?.toDoubleOrNull() ?: 0.0,
        saturation = uri.getQueryParameter("s")?.toDoubleOrNull() ?: 0.0,
        gamma = uri.getQueryParameter("gm")?.toDoubleOrNull() ?: 1.0,
        redGain = uri.getQueryParameter("r")?.toDoubleOrNull() ?: 1.0,
        greenGain = uri.getQueryParameter("g")?.toDoubleOrNull() ?: 1.0,
        blueGain = uri.getQueryParameter("bl")?.toDoubleOrNull() ?: 1.0,
        blackPoint = uri.getQueryParameter("bp")?.toDoubleOrNull() ?: 0.0,
    )

    fun calChartUri(a: ColorAdjustments, photo: String?): String =
        uri(CAL_CHART, adjArgs(a) + (photo?.let { "&img=" + Uri.encode(it) } ?: ""))

    fun uri(name: String, args: String = ""): String = "printrev://test/$name" + if (args.isEmpty()) "" else "?$args"

    fun ringUri(base: ColorAdjustments, round: Int): String = uri(RING,
        "round=$round&b=${base.brightness}&c=${base.contrast}&s=${base.saturation}&gm=${base.gamma}&r=${base.redGain}&g=${base.greenGain}&bl=${base.blueGain}")

    fun open(context: Context, uri: Uri): PrintableDocument {
        val name = uri.lastPathSegment ?: RULER
        return when (name) {
            DUPLEX_CAL -> Drawn(4, 210.0, 297.0) { c, i, w, h -> duplexPage(c, i, w, h) }
            COLOR_CHECK -> Drawn(1, 210.0, 297.0) { c, _, w, h -> colorCheck(c, w, h) }
            RING -> {
                val round = uri.getQueryParameter("round")?.toIntOrNull() ?: 0
                val base = ColorAdjustments(
                    brightness = uri.getQueryParameter("b")?.toDoubleOrNull() ?: 0.0,
                    contrast = uri.getQueryParameter("c")?.toDoubleOrNull() ?: 0.0,
                    saturation = uri.getQueryParameter("s")?.toDoubleOrNull() ?: 0.0,
                    gamma = uri.getQueryParameter("gm")?.toDoubleOrNull() ?: 1.0,
                    redGain = uri.getQueryParameter("r")?.toDoubleOrNull() ?: 1.0,
                    greenGain = uri.getQueryParameter("g")?.toDoubleOrNull() ?: 1.0,
                    blueGain = uri.getQueryParameter("bl")?.toDoubleOrNull() ?: 1.0,
                )
                Drawn(1, 210.0, 297.0) { c, _, w, h -> ringAround(c, w, h, base, round) }
            }
            CAL_CHART -> {
                val a = adjFrom(uri)
                val img = uri.getQueryParameter("img")
                Drawn(1, 210.0, 297.0) { c, _, w, h ->
                    val raw = img?.let { CalChart.loadPhoto(context, Uri.parse(it), (w * 0.86f).toInt()) }
                    val photo = raw?.let { CalChart.adjust(it, a).also { _ -> it.recycle() } }
                    CalChart.drawPage(c, w, h, a, photo)
                    photo?.recycle()
                }
            }
            in Templates.all -> {
                val wMm = uri.getQueryParameter("w")?.toDoubleOrNull() ?: 210.0
                val hMm = uri.getQueryParameter("h")?.toDoubleOrNull() ?: 297.0
                val sp = uri.getQueryParameter("sp")?.toDoubleOrNull() ?: Templates.spacings(name).firstOrNull() ?: 5.0
                val n = (uri.getQueryParameter("n")?.toIntOrNull() ?: 1).coerceIn(1, 200)
                val rtl = uri.getQueryParameter("rtl") == "1"
                val style = com.printrev.core.model.TemplateStyle.fromQuery { uri.getQueryParameter(it) }
                // Logo and signature are loaded once per page size and kept for every copy.
                var cache: Triple<Int, Bitmap?, Bitmap?>? = null
                Drawn(n, wMm, hMm) { c, i, w, h ->
                    val cached = cache?.takeIf { it.first == w } ?: Triple(w,
                        style.logoUri?.let { StampPainter.loadPicture(Uri.parse(it).path, (w * 0.4f).toInt()) },
                        style.signatureUri?.let { StampPainter.loadPicture(Uri.parse(it).path, (w * 0.4f).toInt()) }?.let { StampPainter.cutOut(it, style.signInk, style.signCutOut) }).also { cache = it }
                    Templates.draw(c, name, w, h, wMm, hMm, sp, rtl, style, i, cached.second, cached.third)
                }
            }
            NOZZLE -> Drawn(1, 210.0, 297.0) { c, _, w, h -> nozzleCheck(c, w, h) }
            CAM_CAL -> Drawn(1, 210.0, 297.0) { c, _, w, h -> CalChart.drawCameraTarget(c, w, h) }
            else -> Drawn(1, 210.0, 297.0) { c, _, w, h -> ruler(c, w, h) }
        }
    }

    /**
     * Nozzle check in the style of a printer's own: for each ink a fan of fine lines (a gap or a broken
     * line means a blocked nozzle) and a small patch. Kept to the top of the page and to thin lines so the
     * regular print that keeps the head from drying uses little ink.
     */
    private fun nozzleCheck(c: Canvas, w: Int, h: Int) {
        val mm = w / 210f
        val inks = listOf(
            "C" to Color.rgb(0, 255, 255), "M" to Color.rgb(255, 0, 255),
            "Y" to Color.rgb(255, 255, 0), "K" to Color.BLACK,
        )
        val title = paint(size = 6 * mm).apply { isFakeBoldText = true }
        val text = paint(size = 3.4f * mm)
        c.drawText("PrintRev nozzle check / فحص الفوهات", 20 * mm, 22 * mm, title)
        val top = 32 * mm
        val boxW = 38 * mm; val boxH = 16 * mm
        inks.forEachIndexed { i, (name, color) ->
            val x0 = 20 * mm + i * (boxW + 4 * mm)
            val thin = paint(color, stroke = max(1f, 0.12f * mm))
            // Staircase of short lines, one step per nozzle group: easy to see a missing step.
            val steps = 24
            for (k in 0 until steps) {
                val x = x0 + k * (boxW / steps)
                val y = top + (k % 6) * (boxH / 8)
                c.drawLine(x, y, x + boxW / steps * 0.85f, y, thin)
            }
            // Grid of fine vertical lines.
            for (k in 0..30) {
                val x = x0 + k * (boxW / 30)
                c.drawLine(x, top + boxH * 0.85f, x, top + boxH * 1.6f, thin)
            }
            // Small patch for the colour itself.
            c.drawRect(x0, top + boxH * 1.8f, x0 + 10 * mm, top + boxH * 1.8f + 6 * mm, paint(color))
            c.drawText(name, x0 + 12 * mm, top + boxH * 1.8f + 5 * mm, text)
        }
        val y = top + boxH * 2.6f + 10 * mm
        c.drawText("Lines should be complete and patches even. Gaps or streaks: run the printer's own cleaning,", 20 * mm, y, text)
        c.drawText("then print this page again. Printing something every few days keeps the ink from drying.", 20 * mm, y + 5 * mm, text)
        c.drawText("يجب أن تكون الخطوط كاملة والمربعات متساوية. إن ظهرت فجوات فشغّل تنظيف الرأس من الطابعة ثم أعد الطباعة.", 20 * mm, y + 13 * mm, text)
        c.drawText("الطباعة كل بضعة أيام تمنع الحبر من الجفاف في الرأس.", 20 * mm, y + 18 * mm, text)
    }

    private class Drawn(
        override val pageCount: Int, val wMm: Double, val hMm: Double,
        val draw: (Canvas, Int, Int, Int) -> Unit,
    ) : PrintableDocument {
        override fun pageSizeMm(i: Int) = wMm to hMm
        override fun render(i: Int, w: Int, h: Int): Bitmap {
            val b = Bitmap.createBitmap(max(1, w), max(1, h), Bitmap.Config.ARGB_8888)
            val c = Canvas(b); c.drawColor(Color.WHITE); draw(c, i, w, h); return b
        }
        override fun close() {}
    }

    private fun paint(color: Int = Color.BLACK, size: Float = 0f, stroke: Float = 0f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        if (size > 0) textSize = size
        if (stroke > 0) { style = Paint.Style.STROKE; strokeWidth = stroke }
    }

    /** 100 mm rulers in both directions: print at "Actual size" and measure to check scaling. */
    private fun ruler(c: Canvas, w: Int, h: Int) {
        val pxPerMm = w / 210f
        val line = paint(stroke = max(1f, pxPerMm * 0.2f))
        val text = paint(size = pxPerMm * 4f)
        val x0 = 30 * pxPerMm; val y0 = 60 * pxPerMm
        c.drawLine(x0, y0, x0 + 100 * pxPerMm, y0, line)
        c.drawLine(x0, y0, x0, y0 + 100 * pxPerMm, line)
        for (mm in 0..100) {
            val len = when { mm % 10 == 0 -> 5f; mm % 5 == 0 -> 3.5f; else -> 2f } * pxPerMm
            c.drawLine(x0 + mm * pxPerMm, y0, x0 + mm * pxPerMm, y0 - len, line)
            c.drawLine(x0, y0 + mm * pxPerMm, x0 - len, y0 + mm * pxPerMm, line)
            if (mm % 10 == 0) {
                c.drawText(mm.toString(), x0 + mm * pxPerMm - 2 * pxPerMm, y0 - 7 * pxPerMm, text)
                c.drawText(mm.toString(), x0 - 15 * pxPerMm, y0 + mm * pxPerMm + 1.5f * pxPerMm, text)
            }
        }
        c.drawText("PrintRev  100 mm", x0, y0 + 120 * pxPerMm, paint(size = pxPerMm * 6f))
        c.drawText("Each line must measure exactly 100 mm / يجب أن يكون طول كل خط 100 مم", x0, y0 + 130 * pxPerMm, text)
        // Corner marks 5 mm from every edge to show the real unprintable margin.
        for ((cx, cy) in listOf(5f to 5f, 205f to 5f, 5f to 292f, 205f to 292f)) {
            c.drawCircle(cx * pxPerMm, cy * pxPerMm, 1.5f * pxPerMm, paint())
        }
    }

    /**
     * Calibration for manual two-sided printing: a big page number and an arrow pointing to the top of
     * the page. The front of sheet 1 is "1", its back is "2", sheet 2 has "3" and "4".
     */
    private fun duplexPage(c: Canvas, i: Int, w: Int, h: Int) {
        val pxPerMm = w / 210f
        val big = paint(size = 120 * pxPerMm).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true }
        c.drawText((i + 1).toString(), w / 2f, h * 0.62f, big)
        val arrow = Path().apply {
            moveTo(w / 2f, 20 * pxPerMm)
            lineTo(w / 2f - 25 * pxPerMm, 55 * pxPerMm)
            lineTo(w / 2f - 9 * pxPerMm, 55 * pxPerMm)
            lineTo(w / 2f - 9 * pxPerMm, 90 * pxPerMm)
            lineTo(w / 2f + 9 * pxPerMm, 90 * pxPerMm)
            lineTo(w / 2f + 9 * pxPerMm, 55 * pxPerMm)
            lineTo(w / 2f + 25 * pxPerMm, 55 * pxPerMm)
            close()
        }
        c.drawPath(arrow, paint())
        val t = paint(size = 7 * pxPerMm).apply { textAlign = Paint.Align.CENTER }
        c.drawText("UP / الأعلى", w / 2f, 100 * pxPerMm, t)
        val side = if (i % 2 == 0) "FRONT / الوجه" else "BACK / الظهر"
        c.drawText("Sheet ${i / 2 + 1} - $side", w / 2f, h - 25 * pxPerMm, t)
    }

    /** Colour bars, a grey ramp and skin tones, to compare against the screen. */
    private fun colorCheck(c: Canvas, w: Int, h: Int) {
        val pxPerMm = w / 210f
        val colors = intArrayOf(Color.CYAN, Color.MAGENTA, Color.YELLOW, Color.BLACK, Color.RED, Color.GREEN, Color.BLUE)
        val bw = 170f / colors.size
        colors.forEachIndexed { i, col ->
            c.drawRect((20 + i * bw) * pxPerMm, 30 * pxPerMm, (20 + (i + 1) * bw) * pxPerMm, 70 * pxPerMm, paint(col))
        }
        for (i in 0 until 21) {
            val v = 255 - i * 255 / 20
            c.drawRect((20 + i * 170f / 21) * pxPerMm, 80 * pxPerMm, (20 + (i + 1) * 170f / 21) * pxPerMm, 100 * pxPerMm, paint(Color.rgb(v, v, v)))
        }
        val skins = intArrayOf(Color.rgb(255, 224, 189), Color.rgb(234, 192, 134), Color.rgb(198, 134, 66), Color.rgb(141, 85, 36), Color.rgb(87, 52, 28))
        skins.forEachIndexed { i, col -> c.drawRect((20 + i * 34) * pxPerMm, 110 * pxPerMm, (20 + (i + 1) * 34) * pxPerMm, 140 * pxPerMm, paint(col)) }
        // Smooth hue sweep.
        for (x in 0 until 170) {
            val hsv = floatArrayOf(x * 360f / 170f, 1f, 1f)
            c.drawRect((20 + x) * pxPerMm, 150 * pxPerMm, (21 + x) * pxPerMm, 180 * pxPerMm, paint(Color.HSVToColor(hsv)))
        }
        c.drawText("PrintRev colour check", 20 * pxPerMm, 200 * pxPerMm, paint(size = 6 * pxPerMm))
    }

    /** 3x3 ring-around: the same test image with nine colour variations, numbered 1-9. */
    private fun ringAround(c: Canvas, w: Int, h: Int, base: ColorAdjustments, round: Int) {
        val pxPerMm = w / 210f
        val variants = RingAround.variants(round)
        val cellW = 60f; val cellH = 80f
        val label = paint(size = 5 * pxPerMm)
        variants.forEachIndexed { i, v ->
            val col = i % 3; val row = i / 3
            val left = (15 + col * (cellW + 5)) * pxPerMm
            val top = (20 + row * (cellH + 10)) * pxPerMm
            val adj = (base + v.delta).clamped()
            drawPatch(c, left, top, cellW * pxPerMm, (cellH - 10) * pxPerMm, adj)
            c.drawText("${i + 1}  ${v.label}", left, top + (cellH - 3) * pxPerMm, label)
        }
    }

    private fun drawPatch(c: Canvas, l: Float, t: Float, w: Float, h: Float, a: ColorAdjustments) {
        val swatches = listOf(
            intArrayOf(230, 190, 160), intArrayOf(200, 150, 110), intArrayOf(120, 170, 220), intArrayOf(90, 160, 90),
            intArrayOf(200, 60, 60), intArrayOf(240, 220, 90), intArrayOf(128, 128, 128), intArrayOf(40, 40, 40),
        )
        val cols = 4; val rows = 2
        swatches.forEachIndexed { i, rgb ->
            val out = a.apply(doubleArrayOf(rgb[0] / 255.0, rgb[1] / 255.0, rgb[2] / 255.0))
            val p = paint(Color.rgb((out[0] * 255).toInt().coerceIn(0, 255), (out[1] * 255).toInt().coerceIn(0, 255), (out[2] * 255).toInt().coerceIn(0, 255)))
            val cx = i % cols; val cy = i / cols
            c.drawRect(l + cx * w / cols, t + cy * h / rows, l + (cx + 1) * w / cols, t + (cy + 1) * h / rows, p)
        }
    }
}
