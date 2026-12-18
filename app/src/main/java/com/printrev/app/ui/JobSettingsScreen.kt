package com.printrev.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.printrev.app.R
import com.printrev.core.model.ColorMode
import com.printrev.core.model.DuplexMode
import com.printrev.core.model.MediaTypes
import com.printrev.core.model.NUpOrder
import com.printrev.core.model.Orientation
import com.printrev.core.model.PageSubset
import com.printrev.core.model.PaperSizes
import com.printrev.core.model.PrintQuality
import com.printrev.core.model.PrintSettings
import com.printrev.core.model.ScaleMode
import com.printrev.core.model.SpecialLayout
import com.printrev.core.pages.PageRange
import kotlinx.coroutines.delay

/** Settings for one file ([itemId]) or for the whole batch (null). Changes apply when saved. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JobSettingsScreen(vm: AppViewModel, itemId: String?, onClose: () -> Unit) {
    val queue by vm.queue.collectAsStateWithLifecycle()
    val app by vm.settings.collectAsStateWithLifecycle()
    val item = queue.items.firstOrNull { it.id == itemId }
    var s by remember { mutableStateOf(item?.settings ?: queue.batchSettings) }
    val caps = vm.currentCaps()
    val preview by vm.preview.collectAsStateWithLifecycle()
    val info by vm.previewInfo.collectAsStateWithLifecycle()
    var savePreset by remember { mutableStateOf(false) }

    LaunchedEffect(s) { delay(350); vm.renderPreview(item, s) }

    val sizes = (caps?.allSizes?.takeIf { it.isNotEmpty() } ?: PaperSizes.ALL)
    val borderlessOk = caps?.supportsBorderless(s.media, s.mediaType) ?: PaperSizes.G3410_BORDERLESS.any { it.sameSizeAs(s.media) }
    val borderlessType = if (!borderlessOk) caps?.borderlessMediaType(s.media) else null
    val types = caps?.mediaTypes?.takeIf { it.isNotEmpty() } ?: listOf(MediaTypes.PLAIN, MediaTypes.GLOSSY, MediaTypes.SEMI_GLOSS, MediaTypes.MATTE, MediaTypes.ENVELOPE)
    val pageCount = item?.pageCount ?: 9999
    val rangeOk = s.pageRange.isBlank() || PageRange.isValid(s.pageRange, pageCount)

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(if (item != null) item.displayName else stringResource(R.string.batch_settings), maxLines = 1) },
            navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            actions = {
                TextButton(enabled = rangeOk, onClick = {
                    if (item != null) vm.setItemSettings(item.id, s.normalized()) else vm.setBatchSettings(s)
                    onClose()
                }) { Text(stringResource(R.string.save)) }
            },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            // Preview of the first sheet, with the paper edge drawn so margins are visible.
            androidx.compose.material3.Surface(
                shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) {
                Box(Modifier.fillMaxWidth().height(280.dp).padding(16.dp), contentAlignment = Alignment.Center) {
                    preview?.let { bmp ->
                        // The sheet itself, white with a hairline edge, so margins and bleed are visible.
                        Image(bmp.asImageBitmap(), contentDescription = stringResource(R.string.preview),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize())
                    } ?: Text(stringResource(R.string.preview_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            info?.let { Note(stringResource(R.string.preview_info, it.sides, it.sheets), Modifier.padding(top = 4.dp)) }

            if (app.presets.isNotEmpty()) {
                SectionTitle(stringResource(R.string.presets))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    app.presets.forEach { p -> FilterChip(selected = s == p.settings, onClick = { s = p.settings }, label = { Text(presetName(p), maxLines = 1) }) }
                }
                TextButton(onClick = { savePreset = true }) { Text(stringResource(R.string.save_as_preset)) }
            }

            SectionTitle(stringResource(R.string.sec_paper))
            Choice(stringResource(R.string.paper_size), s.media, sizes, { paperLabel(it) }) { m ->
                s = s.copy(media = m, borderless = s.borderless && (caps?.supportsBorderless(m, s.mediaType) ?: PaperSizes.G3410_BORDERLESS.any { it.sameSizeAs(m) }))
            }
            Choice(stringResource(R.string.paper_type), s.mediaType, types, { mediaTypeLabel(it) }) { t ->
                // Photo paper and a high quality go together; plain paper defaults back to normal.
                s = s.copy(mediaType = t, quality = if (MediaTypes.isPhoto(t) && s.quality == PrintQuality.NORMAL) PrintQuality.HIGH else s.quality,
                    borderless = s.borderless && (caps?.supportsBorderless(s.media, t) ?: true))
            }
            caps?.mediaSources?.takeIf { it.size > 1 }?.let { sources ->
                Choice(stringResource(R.string.paper_source), s.mediaSource ?: sources.first(), sources, { it }) { s = s.copy(mediaSource = it) }
            }

            SectionTitle(stringResource(R.string.sec_borderless))
            SwitchRow(stringResource(R.string.borderless), s.borderless && borderlessOk, enabled = borderlessOk,
                sub = when {
                    borderlessOk -> stringResource(R.string.borderless_sub)
                    borderlessType != null -> stringResource(R.string.borderless_needs_type, mediaTypeLabel(borderlessType))
                    else -> stringResource(R.string.borderless_unavailable)
                }) {
                s = s.copy(borderless = it, scaleMode = if (it) ScaleMode.FILL else s.scaleMode)
            }
            if (s.borderless && borderlessOk) {
                Text(stringResource(R.string.extension_label, "%.1f".format(s.borderlessExtensionPercent)))
                Slider(value = s.borderlessExtensionPercent.toFloat(), onValueChange = { s = s.copy(borderlessExtensionPercent = (it * 2).toInt() / 2.0) }, valueRange = 0f..3f, steps = 5)
                Text(stringResource(R.string.extension_help), style = MaterialTheme.typography.bodySmall)
                if (MediaTypes.isPlain(s.mediaType) && !app.plainPaperBorderlessWarningDismissed) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.padding(vertical = 6.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(stringResource(R.string.plain_borderless_warning))
                            TextButton(onClick = { vm.updateAppSettings { it.copy(plainPaperBorderlessWarningDismissed = true) } }) { Text(stringResource(R.string.dont_show_again)) }
                        }
                    }
                }
            }

            SectionTitle(stringResource(R.string.sec_quality))
            Choice(stringResource(R.string.quality), s.quality, PrintQuality.entries, { stringResource(when (it) { PrintQuality.DRAFT -> R.string.q_draft; PrintQuality.NORMAL -> R.string.q_normal; PrintQuality.HIGH -> R.string.q_high }) }) { s = s.copy(quality = it) }
            Choice(stringResource(R.string.color_mode), s.colorMode, ColorMode.entries, { stringResource(if (it == ColorMode.COLOR) R.string.color else R.string.grayscale) }) { s = s.copy(colorMode = it) }
            val profiles = app.colorProfiles
            if (profiles.isNotEmpty()) {
                val none = stringResource(R.string.profile_auto)
                Choice(stringResource(R.string.color_profile), s.colorProfileId, listOf<String?>(null) + profiles.map { it.id },
                    { id -> profiles.firstOrNull { p -> p.id == id }?.name ?: none }) { s = s.copy(colorProfileId = it) }
            }

            SectionTitle(stringResource(R.string.sec_pages))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { s = s.copy(copies = (s.copies - 1).coerceAtLeast(1)) }) { Text("−") }
                Text(stringResource(R.string.copies_n, s.copies))
                OutlinedButton(onClick = { s = s.copy(copies = (s.copies + 1).coerceAtMost(99)) }) { Text("+") }
            }
            SwitchRow(stringResource(R.string.collate), s.collate) { s = s.copy(collate = it) }
            OutlinedTextField(s.pageRange, { s = s.copy(pageRange = it) }, label = { Text(stringResource(R.string.page_range)) },
                placeholder = { Text("1-3, 5, 8-") }, isError = !rangeOk, singleLine = true, modifier = Modifier.fillMaxWidth(),
                supportingText = { Text(stringResource(if (rangeOk) R.string.page_range_help else R.string.page_range_bad)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text))
            Choice(stringResource(R.string.page_subset), s.pageSubset, PageSubset.entries, { stringResource(when (it) { PageSubset.ALL -> R.string.subset_all; PageSubset.ODD -> R.string.subset_odd; PageSubset.EVEN -> R.string.subset_even }) }) { s = s.copy(pageSubset = it) }
            SwitchRow(stringResource(R.string.reverse_order), s.reverseOrder) { s = s.copy(reverseOrder = it) }

            SectionTitle(stringResource(R.string.sec_layout))
            Choice(stringResource(R.string.orientation), s.orientation, Orientation.entries, { stringResource(when (it) { Orientation.AUTO -> R.string.or_auto; Orientation.PORTRAIT -> R.string.or_portrait; Orientation.LANDSCAPE -> R.string.or_landscape }) }) { s = s.copy(orientation = it) }
            Choice(stringResource(R.string.scaling), s.scaleMode, ScaleMode.entries, { stringResource(when (it) { ScaleMode.FIT -> R.string.sc_fit; ScaleMode.FILL -> R.string.sc_fill; ScaleMode.ACTUAL_SIZE -> R.string.sc_actual; ScaleMode.CUSTOM_PERCENT -> R.string.sc_custom }) }) { s = s.copy(scaleMode = it) }
            if (s.scaleMode == ScaleMode.CUSTOM_PERCENT) {
                Text(stringResource(R.string.percent_n, s.customScalePercent))
                Slider(value = s.customScalePercent.toFloat(), onValueChange = { s = s.copy(customScalePercent = it.toInt()) }, valueRange = 25f..400f)
            }
            if (!s.borderless) {
                SwitchRow(stringResource(R.string.custom_margins), s.customMarginMm != null) { s = s.copy(customMarginMm = if (it) 10.0 else null) }
                s.customMarginMm?.let { m ->
                    Text(stringResource(R.string.margin_mm, m.toInt()))
                    Slider(value = m.toFloat(), onValueChange = { s = s.copy(customMarginMm = it.toInt().toDouble()) }, valueRange = 3f..30f)
                }
            }
            Choice(stringResource(R.string.layout), s.special, SpecialLayout.entries, { stringResource(layoutLabel(it)) }) { s = s.copy(special = it, nUp = if (it != SpecialLayout.NONE) 1 else s.nUp) }
            when (s.special) {
                SpecialLayout.NONE -> {
                    Choice(stringResource(R.string.pages_per_sheet), s.nUp, listOf(1, 2, 4, 6, 9, 16), { it.toString() }) { s = s.copy(nUp = it) }
                    if (s.nUp > 1) {
                        Choice(stringResource(R.string.nup_order), s.nUpOrder, NUpOrder.entries, { stringResource(if (it == NUpOrder.ROWS_FIRST) R.string.rows_first else R.string.columns_first) }) { s = s.copy(nUpOrder = it) }
                        SwitchRow(stringResource(R.string.nup_borders), s.nUpBorders) { s = s.copy(nUpBorders = it) }
                    }
                }
                SpecialLayout.PHOTO_GRID -> {
                    Choice(stringResource(R.string.photo_size), s.photoCellWidthMm to s.photoCellHeightMm,
                        listOf(35.0 to 45.0, 40.0 to 60.0, 50.0 to 50.0, 30.0 to 40.0, 20.0 to 25.0, 63.5 to 89.0),
                        { "%.0f × %.0f mm".format(it.first, it.second) }) { s = s.copy(photoCellWidthMm = it.first, photoCellHeightMm = it.second) }
                }
                SpecialLayout.POSTER -> {
                    Choice(stringResource(R.string.poster_columns), s.posterColumns, listOf(2, 3, 4), { stringResource(R.string.sheets_wide, it) }) { s = s.copy(posterColumns = it) }
                    Text(stringResource(R.string.overlap_mm, s.posterOverlapMm.toInt()))
                    Slider(value = s.posterOverlapMm.toFloat(), onValueChange = { s = s.copy(posterOverlapMm = it.toInt().toDouble()) }, valueRange = 0f..20f)
                }
                else -> {}
            }
            OutlinedTextField(s.watermarkText ?: "", { s = s.copy(watermarkText = it.ifBlank { null }) }, label = { Text(stringResource(R.string.watermark)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            SwitchRow(stringResource(R.string.page_numbers), s.pageNumbers) { s = s.copy(pageNumbers = it) }
            SwitchRow(stringResource(R.string.mirror), s.mirror, sub = stringResource(R.string.mirror_sub)) { s = s.copy(mirror = it) }

            SectionTitle(stringResource(R.string.sec_duplex))
            Choice(stringResource(R.string.two_sided), s.duplex, DuplexMode.entries, { stringResource(when (it) { DuplexMode.OFF -> R.string.dx_off; DuplexMode.MANUAL_LONG_EDGE -> R.string.dx_long; DuplexMode.MANUAL_SHORT_EDGE -> R.string.dx_short }) }) { s = s.copy(duplex = it) }
            if (s.duplex != DuplexMode.OFF) {
                SwitchRow(stringResource(R.string.start_each_file_new_sheet), s.startEachFileOnNewSheet) { s = s.copy(startEachFileOnNewSheet = it) }
                Text(stringResource(R.string.duplex_note), style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = {
                if (item != null) vm.setItemSettings(item.id, s.normalized()) else vm.setBatchSettings(s)
                onClose()
            }, enabled = rangeOk, modifier = Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 8.dp).height(52.dp)) { Text(stringResource(R.string.save)) }
            if (item != null && item.settings != null) {
                TextButton(onClick = { vm.setItemSettings(item.id, null); onClose() }) { Text(stringResource(R.string.use_batch_settings)) }
            }
        }
    }

    if (savePreset) {
        var name by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { savePreset = false }, title = { Text(stringResource(R.string.save_as_preset)) },
            text = { OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.name)) }, singleLine = true) },
            confirmButton = { TextButton(onClick = { if (name.isNotBlank()) vm.savePreset(name, s.normalized()); savePreset = false }) { Text(stringResource(R.string.save)) } },
            dismissButton = { TextButton(onClick = { savePreset = false }) { Text(stringResource(R.string.cancel)) } })
    }
}

fun layoutLabel(l: SpecialLayout): Int = when (l) {
    SpecialLayout.NONE -> R.string.ly_normal
    SpecialLayout.BOOKLET -> R.string.ly_booklet
    SpecialLayout.POSTER -> R.string.ly_poster
    SpecialLayout.ID_CARD -> R.string.ly_idcard
    SpecialLayout.PHOTO_GRID -> R.string.ly_photogrid
    SpecialLayout.AUTO_PACK -> R.string.ly_autopack
}
