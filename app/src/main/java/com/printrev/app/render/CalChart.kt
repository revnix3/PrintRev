package com.printrev.app.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import com.printrev.core.color.ColorAdjustments
import com.printrev.core.color.Lut3D
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Colour calibration chart: an optional photo of the user's, ramps of each primary from paper white
 * to full strength, a 21-step brightness ramp and skin tones. Everything is drawn through the
 * adjustments being tested, so the print shows what the profile will do.
 */
object CalChart {
    /** Full-strength colour of each ramp, with its short label. */
    private val ramps = listOf(
        "C" to intArrayOf(0, 255, 255), "M" to intArrayOf(255, 0, 255), "Y" to intArrayOf(255, 255, 0),
        "R" to intArrayOf(255, 0, 0), "G" to intArrayOf(0, 255, 0), "B" to intArrayOf(0, 0, 255), "K" to intArrayOf(0, 0, 0),
    )
    private val skins = listOf(
        intArrayOf(255, 224, 196), intArrayOf(241, 194, 160), intArrayOf(224, 172, 132),
        intArrayOf(198, 134, 94), intArrayOf(141, 85, 54), intArrayOf(92, 56, 38),
    )

    private fun lutOf(a: ColorAdjustments) = if (a.isNeutral) null else Lut3D.fromAdjustments(a, 17).toByteLut()

    private fun mapped(a: ColorAdjustments, rgb: IntArray): Int {
        if (a.isNeutral) return Color.rgb(rgb[0], rgb[1], rgb[2])
        val o = a.apply(doubleArrayOf(rgb[0] / 255.0, rgb[1] / 255.0, rgb[2] / 255.0))
        return Color.rgb((o[0] * 255).roundToInt().coerceIn(0, 255), (o[1] * 255).roundToInt().coerceIn(0, 255), (o[2] * 255).roundToInt().coerceIn(0, 255))
    }

    /** Applies [a] to every pixel of [src] and returns a new bitmap. */
    fun adjust(src: Bitmap, a: ColorAdjustments): Bitmap {
        val lut = lutOf(a) ?: return src.copy(Bitmap.Config.ARGB_8888, false)
        val w = src.width; val h = src.height
        val px = IntArray(w); val rgb = ByteArray(w * 3)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        for (y in 0 until h) {
            src.getPixels(px, 0, w, 0, y, w, 1)
            for (x in 0 until w) { val c = px[x]; rgb[x * 3] = (c shr 16).toByte(); rgb[x * 3 + 1] = (c shr 8).toByte(); rgb[x * 3 + 2] = c.toByte() }
            lut.applyRgb(rgb, 0, w)
            for (x in 0 until w) px[x] = (0xFF shl 24) or ((rgb[x * 3].toInt() and 0xFF) shl 16) or ((rgb[x * 3 + 1].toInt() and 0xFF) shl 8) or (rgb[x * 3 + 2].toInt() and 0xFF)
            out.setPixels(px, 0, w, 0, y, w, 1)
        }
        return out
    }

    /** Loads a picture so its long side is at most [maxLong] pixels. */
    fun loadPhoto(context: Context, uri: Uri, maxLong: Int): Bitmap? = try {
        val doc = ImageDoc(context, uri)
        val (w, h) = doc.pageSizeMm(0)
        val k = maxLong / max(w, h)
        doc.render(0, max(1, (w * k).roundToInt()), max(1, (h * k).roundToInt()))
    } catch (_: Exception) {
        try { context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } } catch (_: Exception) { null }
    }

    private fun paint(color: Int = Color.BLACK, size: Float = 0f) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; if (size > 0) textSize = size }

    /** Seven primary ramps (11 steps each) and the brightness ramp, inside [box]. Returns the bottom edge. */
    private fun drawRamps(c: Canvas, box: RectF, a: ColorAdjustments, labelSize: Float): Float {
        val label = paint(Color.rgb(90, 90, 90), labelSize)
        val labelW = labelSize * 1.6f
        val rowH = box.height() / 10.5f
        val cellW = (box.width() - labelW) / 11f
        ramps.forEachIndexed { r, (name, full) ->
            val top = box.top + r * rowH
            c.drawText(name, box.left, top + rowH * 0.62f, label)
            for (i in 0..10) {
                val k = i / 10.0
                val rgb = IntArray(3) { ch -> (255 + (full[ch] - 255) * k).roundToInt() }
                c.drawRect(box.left + labelW + i * cellW, top, box.left + labelW + (i + 1) * cellW - 1, top + rowH * 0.86f, paint(mapped(a, rgb)))
            }
        }
        // Brightness ramp: 21 steps from black to paper white, numbered every 10 %.
        val top = box.top + 7.4f * rowH
        val stepW = (box.width() - labelW) / 21f
        c.drawText("L", box.left, top + rowH * 0.9f, label)
        for (i in 0..20) {
            val v = (i * 255 / 20.0).roundToInt()
            c.drawRect(box.left + labelW + i * stepW, top, box.left + labelW + (i + 1) * stepW, top + rowH * 1.6f, paint(mapped(a, intArrayOf(v, v, v))))
            if (i % 2 == 0) c.drawText("${i * 5}", box.left + labelW + i * stepW, top + rowH * 2.3f, paint(Color.rgb(90, 90, 90), labelSize * 0.8f))
        }
        // Skin tones.
        val sTop = top + rowH * 2.6f
        val sW = (box.width() - labelW) / skins.size
        skins.forEachIndexed { i, rgb -> c.drawRect(box.left + labelW + i * sW, sTop, box.left + labelW + (i + 1) * sW - 1, sTop + rowH * 0.9f, paint(mapped(a, rgb))) }
        return sTop + rowH * 0.9f
    }

    private fun drawPhoto(c: Canvas, photo: Bitmap, box: RectF) {
        val k = min(box.width() / photo.width, box.height() / photo.height)
        val w = photo.width * k; val h = photo.height * k
        val l = box.centerX() - w / 2; val t = box.top
        c.drawBitmap(photo, null, RectF(l, t, l + w, t + h), Paint(Paint.FILTER_BITMAP_FLAG))
    }

    /** The printable A4 chart. [photo] is already adjusted. */
    fun drawPage(c: Canvas, w: Int, h: Int, a: ColorAdjustments, photo: Bitmap?) {
        val mm = w / 210f
        c.drawText("PrintRev · colour calibration", 15 * mm, 14 * mm, paint(size = 5 * mm))
        val rampTop = if (photo != null) { drawPhoto(c, photo, RectF(15 * mm, 20 * mm, 195 * mm, 120 * mm)); 128 * mm } else 24 * mm
        drawRamps(c, RectF(15 * mm, rampTop, 195 * mm, rampTop + 130 * mm), a, 4.5f * mm)
        val f = "%.2f"
        val note = "b ${f.format(a.brightness)}  c ${f.format(a.contrast)}  mid ${f.format(a.gamma)}  sat ${f.format(a.saturation)}  " +
            "R ${f.format(a.redGain)}  G ${f.format(a.greenGain)}  B ${f.format(a.blueGain)}  bp ${f.format(a.blackPoint)}"
        c.drawText(note, 15 * mm, 287 * mm, paint(Color.rgb(110, 110, 110), 3 * mm))
    }

    /** A compact screen preview, [w] pixels wide. [photo] is the unadjusted, already small picture. */
    fun preview(w: Int, a: ColorAdjustments, photo: Bitmap?): Bitmap {
        val adj = photo?.let { adjust(it, a) }
        val photoH = adj?.let { min(w * 0.62f, it.height * (w.toFloat() / it.width)) } ?: 0f
        val rampsH = w * 0.62f
        val gap = if (adj != null) w * 0.03f else 0f
        val out = Bitmap.createBitmap(w, (photoH + gap + rampsH).roundToInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        adj?.let { drawPhoto(c, it, RectF(0f, 0f, w.toFloat(), photoH)); it.recycle() }
        drawRamps(c, RectF(w * 0.02f, photoH + gap, w * 0.98f, photoH + gap + rampsH * 0.9f), a, w * 0.032f)
        return out
    }

    /**
     * Printable A4 target sheet for camera-based colour calibration.
     * Patches sit at the exact normalized coordinates sampled by [com.printrev.core.color.CameraCalibration],
     * surrounded by unprinted paper-white gutters so room lighting and shadows cancel out.
     */
    fun drawCameraTarget(c: Canvas, w: Int, h: Int) {
        val cal = com.printrev.core.color.CameraCalibration
        c.drawColor(Color.WHITE)
        val wf = w.toFloat()
        val hf = h.toFloat()
        val mm = wf / 210f

        // Bold corner L-fiducials at 5% inset so DocumentDetector and manual corner dragging lock onto the sheet.
        val fidPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * mm
            strokeCap = Paint.Cap.SQUARE
        }
        val mx = 0.05f * wf
        val my = 0.05f * hf
        val arm = 12f * mm
        c.drawLine(mx, my, mx + arm, my, fidPaint); c.drawLine(mx, my, mx, my + arm, fidPaint)
        c.drawLine(wf - mx, my, wf - mx - arm, my, fidPaint); c.drawLine(wf - mx, my, wf - mx, my + arm, fidPaint)
        c.drawLine(mx, hf - my, mx + arm, hf - my, fidPaint); c.drawLine(mx, hf - my, mx, hf - my - arm, fidPaint)
        c.drawLine(wf - mx, hf - my, wf - mx - arm, hf - my, fidPaint); c.drawLine(wf - mx, hf - my, wf - mx, hf - my - arm, fidPaint)

        c.drawText("PrintRev · Camera Colour Target", 0.11f * wf, 0.105f * hf, paint(Color.BLACK, 5.2f * mm))
        c.drawText("Lay flat in even daylight (no flash) and photograph the whole page.", 0.11f * wf, 0.135f * hf, paint(Color.rgb(95, 95, 95), 3.2f * mm))

        val cellW = ((cal.GRID_RIGHT - cal.GRID_LEFT) / cal.COLS * wf).toFloat()
        val cellH = ((cal.GRID_BOTTOM - cal.GRID_TOP) / cal.ROWS * hf).toFloat()
        val halfW = (cellW * cal.PATCH_FILL / 2.0).toFloat()
        val halfH = (cellH * cal.PATCH_FILL / 2.0).toFloat()
        val guideStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(210, 210, 210)
            style = Paint.Style.STROKE
            strokeWidth = max(1f, 0.25f * mm)
        }

        for (r in 0 until cal.ROWS) {
            for (col in 0 until cal.COLS) {
                val idx = r * cal.COLS + col
                val patch = cal.PATCHES[idx]
                val cx = (cal.GRID_LEFT * wf + (col + 0.5f) * cellW).toFloat()
                val cy = (cal.GRID_TOP * hf + (r + 0.5f) * cellH).toFloat()
                val rect = RectF(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
                if (idx == 0) {
                    // Patch 0 is paper white: only a faint outer outline so the interior stays pure paper.
                    c.drawRect(rect, guideStroke)
                } else {
                    c.drawRect(rect, paint(Color.rgb(patch.r, patch.g, patch.b)))
                }
            }
        }

        c.drawText(
            "24-patch reference · keep white spaces around squares clean and free of glare",
            0.11f * wf, 0.875f * hf, paint(Color.rgb(110, 110, 110), 3.0f * mm),
        )
    }
}
