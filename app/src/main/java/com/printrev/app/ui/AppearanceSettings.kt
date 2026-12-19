package com.printrev.app.ui

import android.os.Build
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.printrev.app.R
import com.printrev.core.model.CornerStyle
import com.printrev.core.model.AppFont
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.printrev.core.model.ThemeMode
import com.printrev.core.model.ThemePalette
import com.printrev.core.model.ThemePrefs

/** Swatch colours: the palette's accent and its soft container tone (both read on light and dark pages). */
private fun swatch(p: ThemePalette): Pair<Color, Color> = when (p) {
    ThemePalette.INK_RED -> Color(0xFFB3122C) to Color(0xFFFFDAD8)
    ThemePalette.CROW_BLUE -> Color(0xFF2F4A8A) to Color(0xFFDAE2FF)
    ThemePalette.MOSS -> Color(0xFF3F6A2E) to Color(0xFFC0F0A6)
    ThemePalette.SEPIA -> Color(0xFF8A5100) to Color(0xFFFFDCBE)
    ThemePalette.GRAPHITE -> Color(0xFF3A3A3D) to Color(0xFFE3E2E6)
}

/** One palette dot: accent on the upper half, its light tone below, a hairline edge and a ring when chosen. */
@Composable
private fun PaletteDot(accent: Color, soft: Color, selected: Boolean) {
    val ring by animateDpAsState(if (selected) 2.5.dp else 0.dp, label = "ring")
    val edge = MaterialTheme.colorScheme.outlineVariant
    val ringColor = MaterialTheme.colorScheme.onSurface
    Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(52.dp)) {
            val r = 19.dp.toPx()
            drawCircle(soft, r)
            // Diagonal split, the same in both reading directions.
            drawArc(accent, startAngle = 135f, sweepAngle = 180f, useCenter = true,
                topLeft = center - Offset(r, r), size = Size(r * 2, r * 2))
            drawCircle(edge, r, style = Stroke(1.dp.toPx()))
            if (ring.toPx() > 0f) drawCircle(ringColor, r + 4.dp.toPx(), style = Stroke(ring.toPx()))
        }
        if (selected) Box(Modifier.size(22.dp).clip(CircleShape).background(accent), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
        }
    }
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
        Row(Modifier.fillMaxWidth()) {
            ThemePalette.entries.forEach { p ->
                val (accent, soft) = swatch(p)
                val selected = prefs.palette == p && !dynamicOn
                val name = paletteName(p)
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier
                    .weight(1f)
                    .clip(MaterialTheme.shapes.small)
                    .selectable(selected = selected, role = Role.RadioButton) { onChange(prefs.copy(palette = p, dynamicColor = false)) }
                    .semantics { contentDescription = name }
                    .padding(vertical = 4.dp)) {
                    PaletteDot(accent, soft, selected)
                    Text(name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp))
                }
            }
        }

        Text(stringResource(R.string.set_font), style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
        FontPicker(prefs.font) { onChange(prefs.copy(font = it)) }

        if (Build.VERSION.SDK_INT >= 31) {
            SwitchRow(stringResource(R.string.set_dynamic_color), prefs.dynamicColor, sub = stringResource(R.string.set_dynamic_color_sub)) {
                onChange(prefs.copy(dynamicColor = it))
            }
        }
        SwitchRow(stringResource(R.string.set_leaves), prefs.leaves, sub = stringResource(R.string.set_leaves_sub)) {
            onChange(prefs.copy(leaves = it))
        }
        if (prefs.leaves) Choice(stringResource(R.string.set_motif), prefs.motif, com.printrev.core.model.BackdropMotif.entries, {
            stringResource(when (it) {
                com.printrev.core.model.BackdropMotif.AUTO -> R.string.motif_auto
                com.printrev.core.model.BackdropMotif.FEATHERS -> R.string.motif_feathers
                com.printrev.core.model.BackdropMotif.DANDELION -> R.string.motif_dandelion
                com.printrev.core.model.BackdropMotif.LEAVES -> R.string.motif_leaves
            })
        }) { onChange(prefs.copy(motif = it)) }
        SwitchRow(stringResource(R.string.set_pure_black), prefs.pureBlack, sub = stringResource(R.string.set_pure_black_sub)) {
            onChange(prefs.copy(pureBlack = it))
        }
        Choice(stringResource(R.string.set_corners), prefs.corners, CornerStyle.entries, {
            stringResource(when (it) { CornerStyle.ROUND -> R.string.corners_round; CornerStyle.SOFT -> R.string.corners_soft; CornerStyle.SHARP -> R.string.corners_sharp })
        }) { onChange(prefs.copy(corners = it)) }
    }
}

@Composable
private fun fontName(f: AppFont) = stringResource(when (f) {
    AppFont.PLEX -> R.string.font_plex
    AppFont.NASKH -> R.string.font_naskh
    AppFont.TAJAWAL -> R.string.font_tajawal
    AppFont.LEMONADA -> R.string.font_lemonada
    AppFont.MARHEY -> R.string.font_marhey
})

/** Five cards, each written in its own typeface, grouped as formal and casual. */
@Composable
private fun FontPicker(current: AppFont, onPick: (AppFont) -> Unit) {
    val groups = listOf(
        R.string.font_group_formal to listOf(AppFont.PLEX, AppFont.NASKH, AppFont.TAJAWAL),
        R.string.font_group_casual to listOf(AppFont.LEMONADA, AppFont.MARHEY),
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        groups.forEach { (label, fonts) ->
            Text(stringResource(label), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                fonts.forEach { f ->
                    val selected = f == current
                    val shape = MaterialTheme.shapes.medium
                    Column(
                        Modifier.weight(1f).fillMaxHeight().clip(shape)
                            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                            .border(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape)
                            .selectable(selected = selected, role = Role.RadioButton) { onPick(f) }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        val family = previewFamily(f)
                        Text(stringResource(R.string.font_sample), fontFamily = family, fontWeight = FontWeight.Bold, fontSize = 20.sp,
                            maxLines = 1, color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
                        Text(fontName(f), fontFamily = family, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
