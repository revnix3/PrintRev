package com.printrev.app.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.printrev.app.R
import com.printrev.app.render.StampPainter
import com.printrev.app.render.TextFont
import com.printrev.core.model.Stamp
import com.printrev.core.model.StampSpot
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** A slider with its name on one side and its current value on the other. */
@Composable
internal fun LabeledSlider(label: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.padding(horizontal = 4.dp)) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(value, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(v.coerceIn(range), onChange, valueRange = range, modifier = Modifier.height(36.dp), colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest))
    }
}

/** A row of colours to pick from. [names] speaks for colours that need a word, such as "as it is". */
@Composable
internal fun ColorDots(colors: List<Int>, selected: Int, asIs: Color = Color(0xFFB8B4AD), onPick: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        colors.forEach { col ->
            val on = selected == col
            Box(Modifier.size(34.dp).clip(CircleShape).background(if (col == 0) asIs else Color(col))
                .border(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape)
                .clickable { onPick(col) }
                .semantics { contentDescription = if (col == 0) "default" else "#%06X".format(col and 0xFFFFFF) })
        }
    }
}

private val stampColors = listOf(0xFF787878.toInt(), 0xFF111114.toInt(), 0xFFC8102E.toInt(), 0xFF1E5AC8.toInt(), 0xFF2E7D4F.toInt(), 0xFFC77700.toInt(), 0xFF6A3FA0.toInt())

/**
 * Everything about a watermark: words or a picture, place, size, angle, strength, colour and font.
 * The file tools and the print settings share it. [forFile] adds what only a saved file can do.
 */
@Composable
internal fun StampControls(vm: AppViewModel, s: Stamp, forFile: Boolean, onChange: (Stamp) -> Unit) {
    val scope = rememberCoroutineScope()
    val now by rememberUpdatedState(s)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { vm.keepTemplateImage(uri, "stamp")?.let { onChange(now.copy(imageUri = it)) } }
    }
    fun choose() = pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        SegmentedButton(s.imageUri == null, { onChange(s.copy(imageUri = null)) }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.wm_words)) }
        SegmentedButton(s.imageUri != null, { if (s.imageUri == null) choose() }, SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.wm_picture)) }
    }
    if (s.imageUri == null) {
        OutlinedTextField(s.text, { onChange(s.copy(text = it.take(160))) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.watermark)) }, maxLines = 3)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(R.string.wm_draft, R.string.wm_copy, R.string.wm_confidential, R.string.wm_sample, R.string.wm_paid).forEach { r ->
                val t = stringResource(r)
                FilterChip(s.text == t, { onChange(s.copy(text = t)) }, { Text(t) })
            }
        }
        ColorDots(stampColors, s.color) { onChange(s.copy(color = it)) }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(s.bold, { onChange(s.copy(bold = !s.bold)) }, { Text(stringResource(R.string.wm_bold)) })
            TextFont.entries.forEach { f -> FilterChip(s.font == f.name, { onChange(s.copy(font = f.name)) }, { Text(fontLabel(f)) }) }
        }
    } else OutlinedButton(onClick = ::choose, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Outlined.AddPhotoAlternate, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.wm_other_picture))
    }

    SectionTitle(stringResource(R.string.wm_place))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        SpotGrid(s.spot) { onChange(s.copy(spot = it, offsetXmm = 0f, offsetYmm = 0f)) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(s.spot == StampSpot.TILED, { onChange(if (s.spot == StampSpot.TILED) s.copy(spot = StampSpot.CENTER, size = 0.6f) else s.copy(spot = StampSpot.TILED, size = minOf(s.size, 0.25f), offsetXmm = 0f, offsetYmm = 0f)) },
                { Text(stringResource(R.string.wm_tiled)) }, leadingIcon = { Icon(Icons.Outlined.GridView, null, Modifier.size(18.dp)) })
            if (s.offsetXmm != 0f || s.offsetYmm != 0f) TextButton({ onChange(s.copy(offsetXmm = 0f, offsetYmm = 0f)) }) { Text(stringResource(R.string.wm_back_to_place)) }
        }
    }
    LabeledSlider(stringResource(R.string.wm_size), "${(s.size * 100).roundToInt()}%", s.size, 0.05f..1.2f) { onChange(s.copy(size = it)) }
    LabeledSlider(stringResource(R.string.wm_angle), "${s.angle.roundToInt()}°", s.angle, -90f..90f) {
        // Snaps to the angles people mean.
        val near = listOf(-90f, -45f, 0f, 45f, 90f).firstOrNull { a -> kotlin.math.abs(a - it) < 2.5f }
        onChange(s.copy(angle = near ?: it))
    }
    LabeledSlider(stringResource(R.string.wm_strength), "${(s.opacity * 100).roundToInt()}%", s.opacity, 0.03f..1f) { onChange(s.copy(opacity = it)) }
    if (s.spot == StampSpot.TILED) LabeledSlider(stringResource(R.string.wm_gap), "${(s.gap * 100).roundToInt()}%", s.gap, 0f..2f) { onChange(s.copy(gap = it)) }
    else if (s.spot != StampSpot.CENTER) LabeledSlider(stringResource(R.string.wm_margin), stringResource(R.string.tpl_mm, s.marginMm.roundToInt().toString()), s.marginMm, 0f..60f) { onChange(s.copy(marginMm = it)) }
    if (forFile) {
        SwitchRow(stringResource(R.string.wm_behind), s.behind, sub = stringResource(R.string.wm_behind_sub)) { onChange(s.copy(behind = it)) }
        OutlinedTextField(s.pages, { onChange(s.copy(pages = it)) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.wm_pages)) }, placeholder = { Text("1, 3-5, 8-") })
    }
}

/** A little page with nine places to tap. Left is left in every language, as on the paper. */
@Composable
private fun SpotGrid(spot: StampSpot, onPick: (StampSpot) -> Unit) {
    val names = mapOf(StampSpot.TOP_LEFT to "↖", StampSpot.TOP to "↑", StampSpot.TOP_RIGHT to "↗", StampSpot.LEFT to "←", StampSpot.CENTER to "•", StampSpot.RIGHT to "→",
        StampSpot.BOTTOM_LEFT to "↙", StampSpot.BOTTOM to "↓", StampSpot.BOTTOM_RIGHT to "↘")
    val scheme = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(Modifier.clip(MaterialTheme.shapes.medium).background(scheme.surfaceContainerHighest).padding(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            names.entries.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { (s, n) ->
                        val on = s == spot
                        Box(Modifier.size(44.dp).clip(MaterialTheme.shapes.small).background(if (on) scheme.primary else scheme.surfaceContainerLow).clickable { onPick(s) }
                            .semantics { contentDescription = s.name.lowercase().replace('_', ' ') }, contentAlignment = Alignment.Center) {
                            Text(n, color = if (on) scheme.onPrimary else scheme.onSurfaceVariant, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }
    }
}

/** A page with the watermark on it exactly as it will be saved; drag it to move it. */
@Composable
internal fun StampPreview(page: Bitmap?, pageWmm: Float, pageHmm: Float, s: Stamp, modifier: Modifier = Modifier, onMove: (Float, Float) -> Unit) {
    val move by rememberUpdatedState(onMove)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(modifier.aspectRatio(pageWmm / pageHmm, matchHeightConstraintsFirst = pageHmm >= pageWmm).shadow(4.dp, MaterialTheme.shapes.extraSmall).background(Color.White).clipToBounds()) {
            page?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
            Canvas(Modifier.fillMaxSize().pointerInput(pageWmm) { detectDragGestures { ch, d -> ch.consume(); val k = pageWmm / size.width; move(d.x * k, d.y * k) } }) {
                drawIntoCanvas { StampPainter.draw(it.nativeCanvas, size.width, size.height, size.width / pageWmm, s) }
            }
        }
    }
}
