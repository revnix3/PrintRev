package com.printrev.app.ui

import android.os.Build
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.printrev.app.R
import com.printrev.core.model.CornerStyle
import com.printrev.core.model.ThemeMode
import com.printrev.core.model.ThemePalette
import com.printrev.core.model.ThemePrefs

/** Swatch colours shown in the picker (the palette's light primary and its container). */
private fun swatch(p: ThemePalette): Pair<Color, Color> = when (p) {
    ThemePalette.INK_RED -> Color(0xFFB3122C) to Color(0xFF111114)
    ThemePalette.CROW_BLUE -> Color(0xFF2F4A8A) to Color(0xFF16171C)
    ThemePalette.MOSS -> Color(0xFF3F6A2E) to Color(0xFF1C1B19)
    ThemePalette.SEPIA -> Color(0xFF8A5100) to Color(0xFF2C1600)
    ThemePalette.GRAPHITE -> Color(0xFF3A3A3D) to Color(0xFFC7C6CA)
}

@Composable
private fun paletteName(p: ThemePalette) = stringResource(when (p) {
    ThemePalette.INK_RED -> R.string.palette_ink_red
    ThemePalette.CROW_BLUE -> R.string.palette_crow_blue
    ThemePalette.MOSS -> R.string.palette_moss
    ThemePalette.SEPIA -> R.string.palette_sepia
    ThemePalette.GRAPHITE -> R.string.palette_graphite
})

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppearanceGroup(prefs: ThemePrefs, onChange: (ThemePrefs) -> Unit) {
    Group {
        Text(stringResource(R.string.set_theme_mode), style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp, bottom = 6.dp))
        val modes = listOf(ThemeMode.SYSTEM to R.string.theme_system, ThemeMode.LIGHT to R.string.theme_light, ThemeMode.DARK to R.string.theme_dark)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            modes.forEachIndexed { i, (m, label) ->
                SegmentedButton(
                    selected = prefs.mode == m, onClick = { onChange(prefs.copy(mode = m)) },
                    shape = SegmentedButtonDefaults.itemShape(i, modes.size), label = { Text(stringResource(label), maxLines = 1) },
                )
            }
        }

        val dynamicOn = prefs.dynamicColor && Build.VERSION.SDK_INT >= 31
        Text(stringResource(R.string.set_palette), style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            ThemePalette.entries.forEach { p ->
                val (accent, ink) = swatch(p)
                val selected = prefs.palette == p && !dynamicOn
                val name = paletteName(p)
                val ring by animateDpAsState(if (selected) 3.dp else 0.dp, label = "ring")
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier
                    .clip(MaterialTheme.shapes.small)
                    .clickable(role = Role.RadioButton) { onChange(prefs.copy(palette = p, dynamicColor = false)) }
                    .semantics { this.selected = selected; contentDescription = name }
                    .padding(4.dp)) {
                    Box(Modifier.size(48.dp).border(BorderStroke(ring, MaterialTheme.colorScheme.onSurface), CircleShape).padding(5.dp)
                        .clip(CircleShape).background(ink), contentAlignment = Alignment.Center) {
                        // Half accent, half ink: shows how the accent sits on the page.
                        Box(Modifier.size(38.dp).padding(start = 19.dp).background(accent))
                        if (selected) Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                    Text(name, style = MaterialTheme.typography.labelSmall, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }

        if (Build.VERSION.SDK_INT >= 31) {
            SwitchRow(stringResource(R.string.set_dynamic_color), prefs.dynamicColor, sub = stringResource(R.string.set_dynamic_color_sub)) {
                onChange(prefs.copy(dynamicColor = it))
            }
        }
        SwitchRow(stringResource(R.string.set_pure_black), prefs.pureBlack, sub = stringResource(R.string.set_pure_black_sub)) {
            onChange(prefs.copy(pureBlack = it))
        }
        Choice(stringResource(R.string.set_corners), prefs.corners, CornerStyle.entries, {
            stringResource(when (it) { CornerStyle.ROUND -> R.string.corners_round; CornerStyle.SOFT -> R.string.corners_soft; CornerStyle.SHARP -> R.string.corners_sharp })
        }) { onChange(prefs.copy(corners = it)) }
    }
}
