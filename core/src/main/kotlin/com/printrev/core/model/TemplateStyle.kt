package com.printrev.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class LineStyle { SOLID, DASHED, DOTTED }

@Serializable
enum class TemplateText { HEADER, FOOTER }

/** The date under a signature: none, the day it is printed, or a line to write it on. */
@Serializable
enum class SignDate { NONE, TODAY, BLANK }

/**
 * How one kind of ready-made page looks: line colour, weight and pattern, plus optional text at the
 * top and bottom, a logo in the top corner and a signature in the bottom corner. Each kind keeps its own.
 */
@Serializable
data class TemplateStyle(
    /** ARGB; 0 = the default soft grey. */
    val color: Int = 0,
    /** Line weight multiplier, 0.6..2. */
    val weight: Float = 1f,
    val line: LineStyle = LineStyle.SOLID,
    /** Spacing in mm; 0 = the kind's default. */
    val spacingMm: Double = 0.0,
    val header: String = "",
    val footer: String = "",
    /** file:// copies kept by the app, so they survive the picker's permission running out. */
    val logoUri: String? = null,
    val signatureUri: String? = null,
    /** Show a page number at the bottom. */
    val pageNumbers: Boolean = false,
    /** Largest width of the logo and of the signature, in mm. */
    val logoMm: Float = 36f,
    val signMm: Float = 48f,
    /** Where the signature stands: 0 = the side a line starts from, 1 = the side it ends on. */
    val signX: Float = 1f,
    /** Distance of the signature block from the bottom edge, in mm. */
    val signBottomMm: Float = 8f,
    val signOpacity: Float = 1f,
    /** Colour the strokes take, or 0 to keep the picture's own. */
    val signInk: Int = 0,
    /** Turns the paper of a photographed signature clear. */
    val signCutOut: Boolean = true,
    val signLine: Boolean = false,
    val signName: String = "",
    val signRole: String = "",
    val signDate: SignDate = SignDate.NONE,
) {
    val hasSignature: Boolean get() = signatureUri != null || signLine || signName.isNotBlank() || signRole.isNotBlank() || signDate != SignDate.NONE

    /** Query string for the page renderer. */
    fun toQuery(enc: (String) -> String): String = buildString {
        if (color != 0) append("&col=").append(color)
        if (weight != 1f) append("&wt=").append(weight)
        if (line != LineStyle.SOLID) append("&ls=").append(line.name)
        if (header.isNotBlank()) append("&hd=").append(enc(header))
        if (footer.isNotBlank()) append("&ft=").append(enc(footer))
        logoUri?.let { append("&logo=").append(enc(it)) }
        signatureUri?.let { append("&sig=").append(enc(it)) }
        if (pageNumbers) append("&pn=1")
        val plain = TemplateStyle()
        if (logoMm != plain.logoMm) append("&lw=").append(logoMm)
        if (signMm != plain.signMm) append("&sw=").append(signMm)
        if (signX != plain.signX) append("&sx=").append(signX)
        if (signBottomMm != plain.signBottomMm) append("&sb=").append(signBottomMm)
        if (signOpacity != plain.signOpacity) append("&so=").append(signOpacity)
        if (signInk != 0) append("&si=").append(signInk)
        if (!signCutOut) append("&sc=0")
        if (signLine) append("&sl=1")
        if (signName.isNotBlank()) append("&sn=").append(enc(signName))
        if (signRole.isNotBlank()) append("&sr=").append(enc(signRole))
        if (signDate != SignDate.NONE) append("&sd=").append(signDate.name)
    }

    companion object {
        fun fromQuery(get: (String) -> String?): TemplateStyle = TemplateStyle(
            color = get("col")?.toIntOrNull() ?: 0,
            weight = (get("wt")?.toFloatOrNull() ?: 1f).coerceIn(0.4f, 3f),
            line = get("ls")?.let { v -> LineStyle.entries.firstOrNull { it.name == v } } ?: LineStyle.SOLID,
            header = get("hd").orEmpty(),
            footer = get("ft").orEmpty(),
            logoUri = get("logo"),
            signatureUri = get("sig"),
            pageNumbers = get("pn") == "1",
            logoMm = (get("lw")?.toFloatOrNull() ?: 36f).coerceIn(8f, 120f),
            signMm = (get("sw")?.toFloatOrNull() ?: 48f).coerceIn(12f, 150f),
            signX = (get("sx")?.toFloatOrNull() ?: 1f).coerceIn(0f, 1f),
            signBottomMm = (get("sb")?.toFloatOrNull() ?: 8f).coerceIn(0f, 260f),
            signOpacity = (get("so")?.toFloatOrNull() ?: 1f).coerceIn(0.05f, 1f),
            signInk = get("si")?.toIntOrNull() ?: 0,
            signCutOut = get("sc") != "0",
            signLine = get("sl") == "1",
            signName = get("sn").orEmpty(),
            signRole = get("sr").orEmpty(),
            signDate = get("sd")?.let { v -> SignDate.entries.firstOrNull { it.name == v } } ?: SignDate.NONE,
        )
    }
}
