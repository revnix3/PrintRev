package com.printrev.app.render

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.printrev.core.model.LineStyle
import com.printrev.core.model.SignDate
import com.printrev.core.model.TemplateStyle
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * Writing and drawing paper the app prints itself: lined, graph, dots, isometric, music, Cornell notes
 * and a page framed by millimetre rulers. Lines are light grey so they cost little ink.
 */
object Templates {
    const val LINED = "tpl_lined"
    const val GRAPH = "tpl_graph"
    const val DOTS = "tpl_dots"
    const val ISOMETRIC = "tpl_iso"
    const val RULER_FRAME = "tpl_ruler"
    const val MUSIC = "tpl_music"
    const val CORNELL = "tpl_cornell"
    const val CHECKLIST = "tpl_checklist"
    const val WEEKLY = "tpl_weekly"
    const val HANDWRITING = "tpl_handwriting"

    val all = listOf(LINED, CHECKLIST, WEEKLY, CORNELL, GRAPH, DOTS, ISOMETRIC, HANDWRITING, MUSIC, RULER_FRAME)

    /** Spacing in mm offered for each template (first = default); empty means fixed layout. */
    fun spacings(kind: String): List<Double> = when (kind) {
        LINED, CORNELL, CHECKLIST -> listOf(8.0, 7.0, 6.0, 10.0)
        GRAPH -> listOf(5.0, 10.0, 2.0)
        DOTS -> listOf(5.0, 4.0, 10.0)
        ISOMETRIC -> listOf(5.0, 10.0)
        HANDWRITING -> listOf(12.0, 10.0, 15.0)
        MUSIC -> listOf(2.0, 2.5, 1.75)
        else -> emptyList()
    }

    fun isTemplate(kind: String) = kind in all

    private const val GREY = 0xFFB8B4AD.toInt()
    private const val GREY_LIGHT = 0xFFDAD6CF.toInt()
    private const val RED = 0xFFD9435A.toInt()

    private fun line(color: Int, px: Float, ls: LineStyle = LineStyle.SOLID) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; style = Paint.Style.STROKE; strokeWidth = px
        when (ls) {
            LineStyle.SOLID -> Unit
            LineStyle.DASHED -> pathEffect = DashPathEffect(floatArrayOf(px * 4, px * 4), 0f)
            LineStyle.DOTTED -> { strokeCap = Paint.Cap.ROUND; pathEffect = DashPathEffect(floatArrayOf(0.01f, px * 3.2f), 0f) }
        }
    }

    /** Draws template [kind] on a page of [wMm] x [hMm] rendered at [w] x [h] pixels. */
    fun draw(
        c: Canvas, kind: String, w: Int, h: Int, wMm: Double, hMm: Double, spacingMm: Double, rtl: Boolean,
        style: TemplateStyle = TemplateStyle(), page: Int = 0, logo: Bitmap? = null, signature: Bitmap? = null,
    ) {
        val k = w / wMm.toFloat() // pixels per mm
        val hair = maxOf(1f, 0.15f * k * style.weight)
        val thin = maxOf(1f, 0.25f * k * style.weight)
        val main = if (style.color == 0) GREY else style.color
        val light = if (style.color == 0) GREY_LIGHT else mix(style.color, 0.5f)
        val dark = if (style.color == 0) 0xFF8C8881.toInt() else style.color
        fun ln(color: Int, px: Float, dashed: Boolean = false) = line(color, px, if (dashed) LineStyle.DASHED else style.line)
        val W = wMm.toFloat(); val H = hMm.toFloat(); val sp = spacingMm.toFloat()
        fun hLine(yMm: Float, x0: Float, x1: Float, p: Paint) = c.drawLine(x0 * k, yMm * k, x1 * k, yMm * k, p)
        fun vLine(xMm: Float, y0: Float, y1: Float, p: Paint) = c.drawLine(xMm * k, y0 * k, xMm * k, y1 * k, p)
        when (kind) {
            LINED -> {
                val p = ln(main, thin)
                var y = 30f
                while (y <= H - 12f) { hLine(y, 10f, W - 10f, p); y += sp }
                // Red margin line on the side writing starts from.
                val mx = if (rtl) W - 28f else 28f
                vLine(mx, 0f, H, ln(RED, thin))
                hLine(20f, 10f, W - 10f, ln(main, thin * 1.6f))
            }
            CORNELL -> {
                val p = ln(main, thin)
                val cue = if (rtl) W - 62f else 62f
                val bottom = H - 55f
                var y = 30f
                while (y <= bottom) { hLine(y, 10f, W - 10f, p); y += sp }
                vLine(cue, 22f, bottom, ln(main, thin * 1.6f))
                hLine(22f, 10f, W - 10f, ln(main, thin * 1.6f))
                hLine(bottom + 3f, 10f, W - 10f, ln(main, thin * 1.6f))
            }
            GRAPH -> {
                // 5 mm: engineering paper (1 mm light, 5 mm medium, 1 cm bold). 2 mm: fine grid. 10 mm: centimetre squares.
                val m = 10f
                val step = when { sp >= 10f -> 5f; sp <= 2f -> sp; else -> 1f }
                val nx = ((W - 2 * m) / 10f).toInt() * 10; val ny = ((H - 2 * m) / 10f).toInt() * 10
                val gx = (W - nx) / 2; val gy = (H - ny) / 2
                val pLight = ln(light, hair); val pMid = ln(main, hair); val pMajor = ln(main, thin * 1.4f)
                fun pen(mm: Float) = when { isMultiple(mm, 10f) -> pMajor; isMultiple(mm, 5f) && sp < 10f && sp > 2f -> pMid; else -> pLight }
                var mm = 0f
                while (mm <= nx + 1e-3f) { vLine(gx + mm, gy, gy + ny, pen(mm)); mm += step }
                mm = 0f
                while (mm <= ny + 1e-3f) { hLine(gy + mm, gx, gx + nx, pen(mm)); mm += step }
            }
            DOTS -> {
                val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = main }
                val r = maxOf(1f, 0.3f * k)
                val m = 10f
                val nx = ((W - 2 * m) / sp).toInt(); val ny = ((H - 2 * m) / sp).toInt()
                val gx = (W - nx * sp) / 2; val gy = (H - ny * sp) / 2
                for (i in 0..nx) for (j in 0..ny) c.drawCircle((gx + i * sp) * k, (gy + j * sp) * k, r, dot)
            }
            ISOMETRIC -> {
                val p = ln(light, hair)
                val m = 10f
                c.save(); c.clipRect(m * k, m * k, (W - m) * k, (H - m) * k)
                val rowH = sp * sqrt(3f) / 2f
                // Vertical lines every half step keep the triangles equilateral.
                var x = m; while (x <= W - m) { vLine(x, m, H - m, p); x += rowH }
                // Two families of 30° lines.
                val t = (1f / sqrt(3f))
                val span = W + H
                var b = -span; while (b <= span) {
                    c.drawLine(0f, b * k, W * k, (b + W * t) * k, p)
                    c.drawLine(0f, b * k, W * k, (b - W * t) * k, p)
                    b += sp
                }
                c.restore()
            }
            MUSIC -> {
                val p = ln(main, thin)
                val staff = sp * 4f
                val gap = staff * 1.6f
                var top = 22f
                while (top + staff <= H - 12f) {
                    for (l in 0..4) hLine(top + l * sp, 14f, W - 14f, p)
                    vLine(14f, top, top + staff, p); vLine(W - 14f, top, top + staff, p)
                    top += staff + gap
                }
            }
            CHECKLIST -> {
                val p = ln(main, thin)
                val boxPaint = ln(dark, thin * 1.15f)
                hLine(20f, 12f, W - 12f, ln(main, thin * 1.6f))
                val boxSize = (sp * 0.48f).coerceIn(3.0f, 4.8f)
                var y = 30f
                while (y <= H - 12f) {
                    val bx = if (rtl) W - 13f - boxSize else 13f
                    val by = y - boxSize - 0.6f
                    c.drawRoundRect(bx * k, by * k, (bx + boxSize) * k, (by + boxSize) * k, 0.7f * k, 0.7f * k, boxPaint)
                    val lx0 = if (rtl) 12f else 13f + boxSize + 3f
                    val lx1 = if (rtl) W - 13f - boxSize - 3f else W - 12f
                    hLine(y, lx0, lx1, p)
                    y += sp
                }
            }
            WEEKLY -> {
                val frame = ln(main, thin * 1.3f)
                val rule = ln(light, hair)
                val m = 12f
                val headerY = 21f
                hLine(headerY, m, W - m, ln(main, thin * 1.6f))
                val gap = 4f
                val colW = (W - 2 * m - gap) / 2f
                val topY = headerY + 4f
                val rowH = (H - topY - m - 3 * gap) / 4f
                for (r in 0..3) {
                    for (col in 0..1) {
                        val realCol = if (rtl) 1 - col else col
                        val x0 = m + realCol * (colW + gap)
                        val y0 = topY + r * (rowH + gap)
                        c.drawRoundRect(x0 * k, y0 * k, (x0 + colW) * k, (y0 + rowH) * k, 1.5f * k, 1.5f * k, frame)
                        hLine(y0 + 7f, x0, x0 + colW, frame)
                        var ly = y0 + 14f
                        while (ly <= y0 + rowH - 4f) {
                            hLine(ly, x0 + 3f, x0 + colW - 3f, rule)
                            ly += 7f
                        }
                    }
                }
            }
            HANDWRITING -> {
                val topBottom = ln(light, hair)
                val mid = ln(main, hair, dashed = true)
                val base = ln(dark, thin * 1.2f)
                val band = sp.coerceAtLeast(8f)
                val gap = band * 0.55f
                var y = 22f
                while (y + band <= H - 12f) {
                    hLine(y, 12f, W - 12f, topBottom)
                    hLine(y + band * 0.35f, 12f, W - 12f, mid)
                    hLine(y + band * 0.72f, 12f, W - 12f, base)
                    hLine(y + band, 12f, W - 12f, topBottom)
                    y += band + gap
                }
            }
            RULER_FRAME -> rulerFrame(c, k, W, H, thin, hair)
        }
        decorate(c, k, W, H, rtl, style, page, logo, signature)
    }

    /** Header and footer text, page number, logo (top corner) and signature (bottom corner). */
    private fun decorate(c: Canvas, k: Float, W: Float, H: Float, rtl: Boolean, style: TemplateStyle, page: Int, logo: Bitmap?, signature: Bitmap?) {
        val ink = 0xFF3A3833.toInt()
        val startX = if (rtl) W - 12f else 12f
        val align = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
        if (style.header.isNotBlank()) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 4.2f * k; textAlign = align; typeface = Typeface.DEFAULT_BOLD }
            c.drawText(style.header, startX * k, 15f * k, p)
        }
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF6E6A64.toInt(); textSize = 3f * k; textAlign = align }
        if (style.footer.isNotBlank()) c.drawText(style.footer, startX * k, (H - 5f) * k, small)
        if (style.pageNumbers) {
            small.textAlign = Paint.Align.CENTER
            c.drawText((page + 1).toString(), W / 2 * k, (H - 5f) * k, small)
        }
        fun place(b: Bitmap, boxW: Float, boxH: Float, top: Float, endSide: Boolean) {
            val s = minOf(boxW / b.width, boxH / b.height)
            val dw = b.width * s; val dh = b.height * s
            // Logo sits on the end side (away from the header), signature at the end of the last line.
            val atRight = if (endSide) !rtl else rtl
            val x = if (atRight) W - 10f - dw else 10f
            c.drawBitmap(b, null, RectF(x * k, top * k, (x + dw) * k, (top + dh) * k), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        logo?.let { place(it, style.logoMm, style.logoMm * 0.5f, 4f, endSide = true) }
        if (style.hasSignature) signatureBlock(c, k, W, H, rtl, style, signature)
    }

    /** The signature with, as asked for, a line, a name, a role and a date under it, built up from the bottom. */
    private fun signatureBlock(c: Canvas, k: Float, W: Float, H: Float, rtl: Boolean, st: TemplateStyle, sign: Bitmap?) {
        val w = st.signMm.coerceAtMost(W - 20f)
        val fromLeft = if (rtl) 1f - st.signX else st.signX
        val left = 10f + (W - 20f - w) * fromLeft
        val mid = (left + w / 2) * k
        val textMm = (w * 0.075f).coerceIn(2.6f, 5f)
        var y = H - st.signBottomMm
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = textMm * k; color = 0xFF3A3833.toInt() }
        fun words(s: String, bold: Boolean) {
            text.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            // A long name shrinks to the width of the block instead of running past the edge.
            text.textSize = textMm * k * minOf(1f, w * k / text.apply { textSize = textMm * k }.measureText(s).coerceAtLeast(1f))
            c.drawText(s, mid, (y - textMm * 0.25f) * k, text); y -= textMm * 1.45f
        }
        when (st.signDate) {
            SignDate.TODAY -> words(java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date()), false)
            SignDate.BLANK -> { words("        /        /        ", false) }
            SignDate.NONE -> Unit
        }
        if (st.signRole.isNotBlank()) words(st.signRole, false)
        if (st.signName.isNotBlank()) words(st.signName, true)
        if (st.signLine) {
            c.drawLine(left * k, y * k, (left + w) * k, y * k, line(0xFF3A3833.toInt(), maxOf(1f, 0.3f * k)))
            y -= 1f
        }
        if (sign != null) {
            val s = minOf(w / sign.width, w * 0.6f / sign.height)
            val dw = sign.width * s; val dh = sign.height * s
            val x = left + (w - dw) / 2
            c.drawBitmap(sign, null, RectF(x * k, (y - dh) * k, (x + dw) * k, y * k), Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (st.signOpacity * 255).toInt() })
        }
    }

    /** [color] moved [amount] of the way to white. */
    private fun mix(color: Int, amount: Float): Int {
        fun ch(v: Int) = (v + (255 - v) * amount).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch((color shr 16) and 255) shl 16) or (ch((color shr 8) and 255) shl 8) or ch(color and 255)
    }

    private fun isMultiple(v: Float, step: Float): Boolean {
        val r = v / step
        return kotlin.math.abs(r - Math.round(r)) < 1e-3
    }

    /** A frame 8 mm inside the edges with millimetre ticks and centimetre numbers on all four sides. */
    private fun rulerFrame(c: Canvas, k: Float, W: Float, H: Float, thin: Float, hair: Float) {
        val m = 8f
        val p = line(0xFF6E6A64.toInt(), thin); val ph = line(0xFF6E6A64.toInt(), hair)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF6E6A64.toInt(); textSize = 2.6f * k; textAlign = Paint.Align.CENTER }
        c.drawRect(m * k, m * k, (W - m) * k, (H - m) * k, p)
        val lenX = (W - 2 * m).toInt(); val lenY = (H - 2 * m).toInt()
        for (mm in 0..lenX) {
            val tick = when { mm % 10 == 0 -> 4f; mm % 5 == 0 -> 2.8f; else -> 1.6f }
            val x = (m + mm) * k
            val paint = if (mm % 5 == 0) p else ph
            c.drawLine(x, m * k, x, (m + tick) * k, paint)
            c.drawLine(x, (H - m) * k, x, (H - m - tick) * k, paint)
            if (mm % 10 == 0 && mm in 1 until lenX) {
                c.drawText((mm / 10).toString(), x, (m + 7.2f) * k, text)
                c.drawText((mm / 10).toString(), x, (H - m - 5f) * k, text)
            }
        }
        for (mm in 0..lenY) {
            val tick = when { mm % 10 == 0 -> 4f; mm % 5 == 0 -> 2.8f; else -> 1.6f }
            val y = (m + mm) * k
            val paint = if (mm % 5 == 0) p else ph
            c.drawLine(m * k, y, (m + tick) * k, y, paint)
            c.drawLine((W - m) * k, y, (W - m - tick) * k, y, paint)
            if (mm % 10 == 0 && mm in 1 until lenY) {
                c.drawText((mm / 10).toString(), (m + 6.5f) * k, y + 0.9f * k, text)
                c.drawText((mm / 10).toString(), (W - m - 6.5f) * k, y + 0.9f * k, text)
            }
        }
    }

    /** Pixels needed to keep [mm] lines crisp when previewing at a small size. */
    fun previewHeight(widthPx: Int, wMm: Double, hMm: Double) = ceil(widthPx * hMm / wMm).toInt()

}
