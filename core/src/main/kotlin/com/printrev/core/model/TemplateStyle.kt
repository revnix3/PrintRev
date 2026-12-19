package com.printrev.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class LineStyle { SOLID, DASHED, DOTTED }

@Serializable
enum class TemplateText { HEADER, FOOTER }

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
) {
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
        )
    }
}
