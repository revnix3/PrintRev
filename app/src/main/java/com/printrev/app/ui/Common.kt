package com.printrev.app.ui

import android.content.Context
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Typography
import com.printrev.app.R
import android.os.Build
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import com.printrev.core.model.CornerStyle
import com.printrev.core.model.AppFont
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.FontVariation
import com.printrev.core.model.ThemeMode
import com.printrev.core.model.ThemePalette
import com.printrev.core.model.ThemePrefs
import com.printrev.core.model.MediaSize
import com.printrev.core.model.MediaTypes
import com.printrev.core.model.PaperSizes
import com.printrev.core.model.PrinterIssue

// PrintRev palettes: warm paper and ink neutrals, with one accent per palette.
private class Accent(
    val p: Long, val onP: Long, val pc: Long, val onPc: Long,
    val pD: Long, val onPD: Long, val pcD: Long, val onPcD: Long,
)

private fun accentOf(p: ThemePalette) = when (p) {
    ThemePalette.INK_RED -> Accent(0xFFB3122C, 0xFFFFFFFF, 0xFFFFDAD8, 0xFF410007, 0xFFFFB3B0, 0xFF680013, 0xFF8F0720, 0xFFFFDAD8)
    ThemePalette.CROW_BLUE -> Accent(0xFF2F4A8A, 0xFFFFFFFF, 0xFFDAE2FF, 0xFF001849, 0xFFB2C5FF, 0xFF0A2A66, 0xFF223F7D, 0xFFDAE2FF)
    ThemePalette.MOSS -> Accent(0xFF3F6A2E, 0xFFFFFFFF, 0xFFC0F0A6, 0xFF042100, 0xFFA5D48C, 0xFF113904, 0xFF285119, 0xFFC0F0A6)
    ThemePalette.SEPIA -> Accent(0xFF8A5100, 0xFFFFFFFF, 0xFFFFDCBE, 0xFF2C1600, 0xFFFFB871, 0xFF4A2800, 0xFF693C00, 0xFFFFDCBE)
    ThemePalette.GRAPHITE -> Accent(0xFF3A3A3D, 0xFFFFFFFF, 0xFFE3E2E6, 0xFF1A1B1E, 0xFFC7C6CA, 0xFF2F3033, 0xFF46464A, 0xFFE3E2E6)
}

/** Mixes a little of the accent into a neutral, so the whole page takes the palette's colour, faintly. */
private fun tint(neutral: Long, a: Long, amount: Float): Color = lerp(Color(neutral), Color(a), amount)

private fun lightScheme(a: Accent): androidx.compose.material3.ColorScheme {
    val t = { n: Long, k: Float -> tint(n, a.p, k) }
    return lightColorScheme(
        primary = Color(a.p), onPrimary = Color(a.onP), primaryContainer = Color(a.pc), onPrimaryContainer = Color(a.onPc),
        secondary = Color(0xFF4A4640), onSecondary = Color.White, secondaryContainer = t(0xFFE9E3D8, 0.08f), onSecondaryContainer = Color(0xFF1E1B16),
        tertiary = Color(0xFF2F4A6D), onTertiary = Color.White, tertiaryContainer = Color(0xFFD5E3FF), onTertiaryContainer = Color(0xFF001C3A),
        background = t(0xFFF7F4EE, 0.045f), onBackground = Color(0xFF1C1B19),
        surface = t(0xFFF7F4EE, 0.045f), onSurface = Color(0xFF1C1B19),
        surfaceVariant = t(0xFFE8E2D8, 0.06f), onSurfaceVariant = Color(0xFF4B463F),
        surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = t(0xFFF2EEE7, 0.05f),
        surfaceContainer = t(0xFFEDE8E0, 0.06f), surfaceContainerHigh = t(0xFFE7E2DA, 0.07f), surfaceContainerHighest = t(0xFFE1DCD3, 0.08f),
        outline = Color(0xFF7C766D), outlineVariant = t(0xFFCDC6BB, 0.08f),
        error = Color(0xFFBA1A1A), errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    )
}

private fun darkScheme(a: Accent, black: Boolean): androidx.compose.material3.ColorScheme {
    // Pure black stays pure black (it is there to save power); the raised surfaces still carry the hue.
    val t = { n: Long, k: Float -> tint(n, a.pD, k) }
    return darkColorScheme(
        primary = Color(a.pD), onPrimary = Color(a.onPD), primaryContainer = Color(a.pcD), onPrimaryContainer = Color(a.onPcD),
        secondary = Color(0xFFCFC6B9), onSecondary = Color(0xFF353029), secondaryContainer = t(0xFF3B3731, 0.08f), onSecondaryContainer = Color(0xFFE9E3D8),
        tertiary = Color(0xFFA9C8F3), onTertiary = Color(0xFF0F3157), tertiaryContainer = Color(0xFF2B4670), onTertiaryContainer = Color(0xFFD5E3FF),
        background = if (black) Color.Black else t(0xFF141416, 0.05f), onBackground = Color(0xFFE7E2DA),
        surface = if (black) Color.Black else t(0xFF141416, 0.05f), onSurface = Color(0xFFE7E2DA),
        surfaceVariant = t(0xFF4B463F, 0.06f), onSurfaceVariant = Color(0xFFCDC6BB),
        surfaceContainerLowest = if (black) Color.Black else t(0xFF0E0E10, 0.04f), surfaceContainerLow = t(if (black) 0xFF0B0B0C else 0xFF1B1B1D, 0.05f),
        surfaceContainer = t(if (black) 0xFF111112 else 0xFF1F1F22, 0.06f), surfaceContainerHigh = t(if (black) 0xFF1A1A1C else 0xFF29292C, 0.07f),
        surfaceContainerHighest = t(if (black) 0xFF232326 else 0xFF343437, 0.08f),
        outline = Color(0xFF969087), outlineVariant = t(0xFF4B463F, 0.08f),
        error = Color(0xFFFFB4AB), errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
    )
}

private fun shapesFor(c: CornerStyle): Shapes {
    val k = when (c) { CornerStyle.ROUND -> 1f; CornerStyle.SOFT -> 0.6f; CornerStyle.SHARP -> 0.25f }
    return Shapes(
        extraSmall = RoundedCornerShape((6 * k).dp), small = RoundedCornerShape((10 * k).dp),
        medium = RoundedCornerShape((16 * k).dp), large = RoundedCornerShape((22 * k).dp), extraLarge = RoundedCornerShape((28 * k).dp),
    )
}

/** IBM Plex Sans Arabic (SIL Open Font License, see assets/licenses): one face for Arabic and Latin text. */
val Plex = FontFamily(
    Font(R.font.plex_arabic_regular, FontWeight.Normal),
    Font(R.font.plex_arabic_medium, FontWeight.Medium),
    Font(R.font.plex_arabic_bold, FontWeight.Bold),
)

/** One variable font file, pinned to the three weights the app uses. */
@OptIn(ExperimentalTextApi::class)
private fun variable(res: Int) = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.Bold).map { w ->
        Font(res, w, variationSettings = FontVariation.Settings(FontVariation.weight(w.weight)))
    },
)

/** The bundled typefaces (all SIL Open Font License, see assets/licenses), subset to Arabic and Latin. */
private class TypeFace(val family: FontFamily, val scale: Float = 1f, val leading: Float = 1f)

private fun typeFaceOf(f: AppFont) = when (f) {
    AppFont.PLEX -> TypeFace(Plex)
    AppFont.NASKH -> TypeFace(variable(R.font.naskh_var), scale = 1.04f, leading = 1.1f)
    AppFont.TAJAWAL -> TypeFace(FontFamily(
        Font(R.font.tajawal_regular, FontWeight.Normal), Font(R.font.tajawal_medium, FontWeight.Medium), Font(R.font.tajawal_bold, FontWeight.Bold),
    ), scale = 1.12f)
    AppFont.LEMONADA -> TypeFace(variable(R.font.lemonada_var), scale = 0.9f, leading = 1.08f)
    AppFont.MARHEY -> TypeFace(variable(R.font.marhey_var), scale = 0.98f, leading = 1.05f)
}

/** Family for showing a font's own name in the picker. */
fun previewFamily(f: AppFont): FontFamily = typeFaceOf(f).family

private val typeCache = HashMap<AppFont, Typography>()

private fun typographyFor(f: AppFont): Typography = typeCache.getOrPut(f) {
    val face = typeFaceOf(f)
    val t = Typography()
    fun TextStyle.set(weight: FontWeight, size: Int? = null, line: Int? = null) = copy(
        fontFamily = face.family, fontWeight = weight,
        fontSize = ((size?.toFloat() ?: fontSize.value) * face.scale).sp,
        lineHeight = ((line?.toFloat() ?: lineHeight.value) * face.scale * face.leading).sp,
        letterSpacing = 0.sp,
    )
    Typography(
        displayLarge = t.displayLarge.set(FontWeight.Bold), displayMedium = t.displayMedium.set(FontWeight.Bold), displaySmall = t.displaySmall.set(FontWeight.Bold),
        headlineLarge = t.headlineLarge.set(FontWeight.Bold, 30, 40), headlineMedium = t.headlineMedium.set(FontWeight.Bold, 26, 36), headlineSmall = t.headlineSmall.set(FontWeight.Bold, 22, 32),
        titleLarge = t.titleLarge.set(FontWeight.Bold, 20, 30), titleMedium = t.titleMedium.set(FontWeight.Medium, 16, 24), titleSmall = t.titleSmall.set(FontWeight.Medium, 14, 22),
        bodyLarge = t.bodyLarge.set(FontWeight.Normal, 16, 26), bodyMedium = t.bodyMedium.set(FontWeight.Normal, 14, 22), bodySmall = t.bodySmall.set(FontWeight.Normal, 12, 19),
        labelLarge = t.labelLarge.set(FontWeight.Medium, 14, 20), labelMedium = t.labelMedium.set(FontWeight.Medium, 12, 18), labelSmall = t.labelSmall.set(FontWeight.Medium, 11, 16),
    )
}

@Composable
fun PrintRevTheme(prefs: ThemePrefs = ThemePrefs(), content: @Composable () -> Unit) {
    val dark = when (prefs.mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.LIGHT -> false; ThemeMode.DARK -> true }
    val ctx = LocalContext.current
    var scheme = when {
        prefs.dynamicColor && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkScheme(accentOf(prefs.palette), prefs.pureBlack)
        else -> lightScheme(accentOf(prefs.palette))
    }
    if (dark && prefs.pureBlack && prefs.dynamicColor) scheme = scheme.copy(
        background = Color.Black, surface = Color.Black, surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF0B0B0C),
    )
    // Match the system bar icons to the theme the user picked, not only to the phone's setting.
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) androidx.compose.runtime.SideEffect {
        val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
        androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(colorScheme = scheme, shapes = shapesFor(prefs.corners), typography = typographyFor(prefs.font)) {
        // Cards and bars drawn in see-through tints (so the backdrop shows) are not colours the scheme
        // knows, so Material falls back to the inherited content colour. Make that fallback the theme's
        // text colour instead of the platform's black, or text vanishes on dark themes.
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides scheme.onSurface, content = content)
    }
}

/**
 * Looks up a message string by key ("msg_" + key). Keys come from the engine (error codes, printer
 * state); using resource names keeps one place for the Arabic and English wording.
 */
fun Context.messageText(key: String, detail: String? = null): String {
    // "err_unexpected:Some text" and "err_http_503" collapse to their general message.
    var k = key.substringBefore(':').lowercase()
    if (k.startsWith("err_http_")) k = "err_http"
    val name = "msg_" + k.replace(Regex("[^a-z0-9]"), "_").take(60)
    @Suppress("DiscouragedApi")
    val id = resources.getIdentifier(name, "string", packageName)
    return if (id != 0) getString(id) else getString(R.string.msg_unknown_error, detail ?: key)
}

@Composable
fun msg(key: String): String = LocalContext.current.messageText(key)

fun Context.issueText(issue: PrinterIssue): String {
    @Suppress("DiscouragedApi")
    val id = resources.getIdentifier("issue_" + issue.name.lowercase(), "string", packageName)
    return if (id != 0) getString(id) else issue.name
}

@Composable
fun paperLabel(m: MediaSize): String {
    val ctx = LocalContext.current
    val key = when {
        m.sameSizeAs(PaperSizes.A4) -> R.string.paper_a4
        m.sameSizeAs(PaperSizes.A5) -> R.string.paper_a5
        m.sameSizeAs(PaperSizes.LETTER) -> R.string.paper_letter
        m.sameSizeAs(PaperSizes.LEGAL) -> R.string.paper_legal
        m.sameSizeAs(PaperSizes.PHOTO_10x15) -> R.string.paper_10x15
        m.sameSizeAs(PaperSizes.PHOTO_13x18) -> R.string.paper_13x18
        m.sameSizeAs(PaperSizes.PHOTO_20x25) -> R.string.paper_20x25
        m.sameSizeAs(PaperSizes.SQUARE_13) -> R.string.paper_13x13
        else -> 0
    }
    return if (key != 0) ctx.getString(key) else "%.0f × %.0f mm".format(m.widthMm, m.heightMm)
}

@Composable
fun mediaTypeLabel(t: String): String = when (t) {
    MediaTypes.PLAIN -> LocalContext.current.getString(R.string.type_plain)
    MediaTypes.GLOSSY -> LocalContext.current.getString(R.string.type_glossy)
    MediaTypes.SEMI_GLOSS -> LocalContext.current.getString(R.string.type_semigloss)
    MediaTypes.MATTE -> LocalContext.current.getString(R.string.type_matte)
    MediaTypes.HIGH_GLOSS -> LocalContext.current.getString(R.string.type_highgloss)
    MediaTypes.PHOTO -> LocalContext.current.getString(R.string.type_photo)
    MediaTypes.ENVELOPE -> LocalContext.current.getString(R.string.type_envelope)
    else -> t
}

/** A labelled dropdown that avoids the experimental exposed-dropdown API. */
@Composable
fun <T> Choice(label: String, value: T, options: List<T>, text: @Composable (T) -> String, enabled: Boolean = true, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
        Box {
            Surface(
                onClick = { open = true }, enabled = enabled, shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(text(value), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f),
                        color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
                    Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { o ->
                    DropdownMenuItem(text = { Text(text(o)) }, onClick = { open = false; onPick(o) })
                }
            }
        }
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, enabled: Boolean = true, sub: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 20.dp, bottom = 6.dp))
}

/** A rounded group of related rows (settings, printer details). */
@Composable
fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), content = content)
    }
}

/** Icon inside a soft tinted circle, used to lead list rows. */
@Composable
fun IconBadge(icon: ImageVector, container: Color = MaterialTheme.colorScheme.primaryContainer, tint: Color = MaterialTheme.colorScheme.onPrimaryContainer, size: Dp = 40.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(container), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.55f))
    }
}

/** Centered illustration-like message for empty lists. */
@Composable
fun EmptyState(icon: ImageVector, title: String, hint: String? = null, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        IconBadge(icon, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer, size = 88.dp)
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        if (hint != null) Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/** Small one-line note under a group. */
@Composable
fun Note(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier.padding(horizontal = 4.dp, vertical = 4.dp))
}

/** Built-in presets show a translated name; presets the user saved keep their own name. */
@Composable
fun presetName(p: com.printrev.core.model.Preset): String = when (p.id) {
    "p_photo_10x15" -> LocalContext.current.getString(R.string.preset_photo)
    "p_gray_draft" -> LocalContext.current.getString(R.string.preset_gray)
    "p_lecture_duplex" -> LocalContext.current.getString(R.string.preset_lecture)
    else -> p.name
}

@Composable
fun qualityLabel(q: com.printrev.core.model.PrintQuality): String = LocalContext.current.getString(
    when (q) {
        com.printrev.core.model.PrintQuality.DRAFT -> R.string.q_draft
        com.printrev.core.model.PrintQuality.NORMAL -> R.string.q_normal
        com.printrev.core.model.PrintQuality.HIGH -> R.string.q_high
    },
)

/**
 * The app's small quill mark: a crow feather whose tip ends in a drop of red ink. Used as a bullet
 * and as a quiet signature on a few pages, in the palette's colour with the ink drop always red.
 */
@Composable
fun Quill(modifier: Modifier = Modifier, tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary) {
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width; val h = size.height
        val vane = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.18f, h * 0.86f)
            cubicTo(w * 0.22f, h * 0.45f, w * 0.55f, h * 0.12f, w * 0.95f, h * 0.04f)
            cubicTo(w * 0.86f, h * 0.42f, w * 0.56f, h * 0.74f, w * 0.18f, h * 0.86f)
            close()
        }
        drawPath(vane, tint)
        drawLine(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.55f), androidx.compose.ui.geometry.Offset(w * 0.2f, h * 0.84f),
            androidx.compose.ui.geometry.Offset(w * 0.86f, h * 0.14f), strokeWidth = w * 0.05f)
        drawCircle(androidx.compose.ui.graphics.Color(0xFFC8102E), radius = w * 0.11f, center = androidx.compose.ui.geometry.Offset(w * 0.12f, h * 0.9f))
    }
}
