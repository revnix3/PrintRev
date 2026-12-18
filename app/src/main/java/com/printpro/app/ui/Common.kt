package com.printpro.app.ui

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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Typography
import com.printpro.app.R
import com.printpro.core.model.MediaSize
import com.printpro.core.model.MediaTypes
import com.printpro.core.model.PaperSizes
import com.printpro.core.model.PrinterIssue

// Brand palette: ink blue with a warm "MegaTank yellow" accent. Used when dynamic colour is unavailable.
private val LightColors = lightColorScheme(
    primary = Color(0xFF1E5AA8), onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E3FF), onPrimaryContainer = Color(0xFF001B3E),
    secondary = Color(0xFF8A6100), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDEA6), onSecondaryContainer = Color(0xFF2B1D00),
    tertiary = Color(0xFF00696E), tertiaryContainer = Color(0xFFB2F0F3), onTertiaryContainer = Color(0xFF002022),
    background = Color(0xFFF8F9FF), onBackground = Color(0xFF191C20),
    surface = Color(0xFFF8F9FF), onSurface = Color(0xFF191C20),
    surfaceVariant = Color(0xFFE0E2EC), onSurfaceVariant = Color(0xFF44474F),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF2F3FA),
    surfaceContainer = Color(0xFFECEEF4), surfaceContainerHigh = Color(0xFFE6E8EE), surfaceContainerHighest = Color(0xFFE1E2E8),
    outline = Color(0xFF74777F), outlineVariant = Color(0xFFC4C6D0),
    error = Color(0xFFBA1A1A), errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
)
private val DarkColors = darkColorScheme(
    primary = Color(0xFFA9C7FF), onPrimary = Color(0xFF003063),
    primaryContainer = Color(0xFF0E4689), onPrimaryContainer = Color(0xFFD6E3FF),
    secondary = Color(0xFFF2BE48), onSecondary = Color(0xFF462F00),
    secondaryContainer = Color(0xFF654600), onSecondaryContainer = Color(0xFFFFDEA6),
    tertiary = Color(0xFF80D4D9), tertiaryContainer = Color(0xFF004F53), onTertiaryContainer = Color(0xFFB2F0F3),
    background = Color(0xFF111318), onBackground = Color(0xFFE1E2E8),
    surface = Color(0xFF111318), onSurface = Color(0xFFE1E2E8),
    surfaceVariant = Color(0xFF44474F), onSurfaceVariant = Color(0xFFC4C6D0),
    surfaceContainerLowest = Color(0xFF0C0E13), surfaceContainerLow = Color(0xFF191C20),
    surfaceContainer = Color(0xFF1D2024), surfaceContainerHigh = Color(0xFF282A2F), surfaceContainerHighest = Color(0xFF33353A),
    outline = Color(0xFF8E9099), outlineVariant = Color(0xFF44474F),
    error = Color(0xFFFFB4AB), errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(28.dp),
)

/** IBM Plex Sans Arabic (SIL Open Font License, see assets/licenses): one face for Arabic and Latin text. */
val Plex = FontFamily(
    Font(R.font.plex_arabic_regular, FontWeight.Normal),
    Font(R.font.plex_arabic_medium, FontWeight.Medium),
    Font(R.font.plex_arabic_bold, FontWeight.Bold),
)

private val AppType = Typography().let { t ->
    fun TextStyle.plex(weight: FontWeight, size: Int? = null, line: Int? = null) = copy(
        fontFamily = Plex, fontWeight = weight,
        fontSize = size?.sp ?: fontSize, lineHeight = line?.sp ?: lineHeight, letterSpacing = 0.sp,
    )
    Typography(
        displayLarge = t.displayLarge.plex(FontWeight.Bold), displayMedium = t.displayMedium.plex(FontWeight.Bold), displaySmall = t.displaySmall.plex(FontWeight.Bold),
        headlineLarge = t.headlineLarge.plex(FontWeight.Bold, 30, 40), headlineMedium = t.headlineMedium.plex(FontWeight.Bold, 26, 36), headlineSmall = t.headlineSmall.plex(FontWeight.Bold, 22, 32),
        titleLarge = t.titleLarge.plex(FontWeight.Bold, 20, 30), titleMedium = t.titleMedium.plex(FontWeight.Medium, 16, 24), titleSmall = t.titleSmall.plex(FontWeight.Medium, 14, 22),
        bodyLarge = t.bodyLarge.plex(FontWeight.Normal, 16, 26), bodyMedium = t.bodyMedium.plex(FontWeight.Normal, 14, 22), bodySmall = t.bodySmall.plex(FontWeight.Normal, 12, 19),
        labelLarge = t.labelLarge.plex(FontWeight.Medium, 14, 20), labelMedium = t.labelMedium.plex(FontWeight.Medium, 12, 18), labelSmall = t.labelSmall.plex(FontWeight.Medium, 11, 16),
    )
}

@Composable
fun PrintProTheme(content: @Composable () -> Unit) {
    // The brand palette is used on every Android version so the app looks the same everywhere.
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors, shapes = AppShapes, typography = AppType, content = content)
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
fun presetName(p: com.printpro.core.model.Preset): String = when (p.id) {
    "p_photo_10x15" -> LocalContext.current.getString(R.string.preset_photo)
    "p_gray_draft" -> LocalContext.current.getString(R.string.preset_gray)
    "p_lecture_duplex" -> LocalContext.current.getString(R.string.preset_lecture)
    else -> p.name
}

@Composable
fun qualityLabel(q: com.printpro.core.model.PrintQuality): String = LocalContext.current.getString(
    when (q) {
        com.printpro.core.model.PrintQuality.DRAFT -> R.string.q_draft
        com.printpro.core.model.PrintQuality.NORMAL -> R.string.q_normal
        com.printpro.core.model.PrintQuality.HIGH -> R.string.q_high
    },
)
