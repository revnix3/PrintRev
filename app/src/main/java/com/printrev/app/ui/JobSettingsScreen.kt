package com.printrev.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FileCopy
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.OpenWith
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.printrev.core.model.JobStatus
import kotlin.math.roundToInt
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

/** Who a set of print settings applies to. */
private enum class Scope { ALL, THIS, PICK }

/**
 * Print settings for every file, one file, or a chosen group of files. Options are grouped under
 * folding headers; each header shows a one-line summary so the page reads at a glance.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JobSettingsScreen(vm: AppViewModel, itemId: String?, onClose: () -> Unit) {
    val queue by vm.queue.collectAsStateWithLifecycle()
    val app by vm.settings.collectAsStateWithLifecycle()
    val item = queue.items.firstOrNull { it.id == itemId }
    var s by remember { mutableStateOf(item?.settings ?: queue.batchSettings) }
    var scope by remember { mutableStateOf(if (item != null) Scope.THIS else Scope.ALL) }
    val pending = queue.items.filter { it.status != JobStatus.DONE && it.status != JobStatus.CANCELLED }
    var picked by remember { mutableStateOf(setOfNotNull(item?.id)) }
    val caps = vm.currentCaps()
    val preview by vm.preview.collectAsStateWithLifecycle()
    val info by vm.previewInfo.collectAsStateWithLifecycle()
    var savePreset by remember { mutableStateOf(false) }
    var pickPages by remember { mutableStateOf(false) }
    var placing by remember { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf(setOf<String>()) }
    fun toggle(key: String) { open = if (key in open) open - key else open + key }

    LaunchedEffect(s) { delay(if (placing) 120 else 350); vm.renderPreview(item, s) }

    val sizes = (caps?.allSizes?.takeIf { it.isNotEmpty() } ?: PaperSizes.ALL)
    val borderlessOk = caps?.supportsBorderless(s.media, s.mediaType) ?: PaperSizes.G3410_BORDERLESS.any { it.sameSizeAs(s.media) }
    val borderlessType = if (!borderlessOk) caps?.borderlessMediaType(s.media) else null
    val types = caps?.mediaTypes?.takeIf { it.isNotEmpty() } ?: listOf(MediaTypes.PLAIN, MediaTypes.GLOSSY, MediaTypes.SEMI_GLOSS, MediaTypes.MATTE, MediaTypes.ENVELOPE)
    val pageCount = item?.pageCount ?: 9999
    val rangeOk = s.pageRange.isBlank() || PageRange.isValid(s.pageRange, pageCount)
    val canSave = rangeOk && (scope != Scope.PICK || picked.isNotEmpty())

    fun save() {
        val n = s.normalized()
        when (scope) {
            Scope.ALL -> { vm.setBatchSettings(n); item?.let { vm.setItemSettings(it.id, null) } }
            Scope.THIS -> item?.let { vm.setItemSettings(it.id, n) }
            Scope.PICK -> picked.forEach { vm.setItemSettings(it, n) }
        }
        onClose()
    }

    Box(Modifier.fillMaxSize()) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.print_settings), maxLines = 1) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Button(onClick = { save() }, enabled = canSave,
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp).height(52.dp)) {
                    Text(when (scope) {
                        Scope.ALL -> stringResource(R.string.save_for_all)
                        Scope.THIS -> stringResource(R.string.save_for_this)
                        Scope.PICK -> stringResource(R.string.save_for_n, picked.size)
                    })
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {

            // Preview of the first sheet.
            // Tapping the preview opens hand placement when one page sits on each sheet.
            val canPlace = s.special == SpecialLayout.NONE && s.nUp == 1 && preview != null
            Surface(onClick = { placing = true }, enabled = canPlace, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Box(Modifier.fillMaxWidth().height(220.dp).padding(14.dp), contentAlignment = Alignment.Center) {
                    preview?.let { bmp ->
                        Image(bmp.asImageBitmap(), contentDescription = stringResource(R.string.preview), contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                    } ?: Text(stringResource(R.string.preview_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (canPlace) Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.align(Alignment.BottomEnd)) {
                        Icon(Icons.Outlined.OpenWith, stringResource(R.string.place_title), Modifier.padding(8.dp).size(20.dp))
                    }
                }
            }
            info?.let { Note(stringResource(R.string.preview_info, it.sides, it.sheets)) }
            info?.ink?.let { ink -> Note(stringResource(R.string.ink_cost_line, formatMoney(ink.total), info?.currency.orEmpty(), formatMoney(ink.black), formatMoney(ink.color))) }

            // Who these settings are for.
            Group {
                Text(stringResource(R.string.applies_to), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp, bottom = 6.dp))
                val scopes = buildList { add(Scope.ALL); if (item != null) add(Scope.THIS); if (pending.size > 1) add(Scope.PICK) }
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    scopes.forEachIndexed { i, sc ->
                        SegmentedButton(selected = scope == sc, onClick = { scope = sc }, shape = SegmentedButtonDefaults.itemShape(i, scopes.size),
                            label = { Text(stringResource(when (sc) { Scope.ALL -> R.string.scope_all; Scope.THIS -> R.string.scope_this; Scope.PICK -> R.string.scope_pick }), maxLines = 1) })
                    }
                }
                Text(stringResource(when (scope) { Scope.ALL -> R.string.scope_all_sub; Scope.THIS -> R.string.scope_this_sub; Scope.PICK -> R.string.scope_pick_sub }),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
                if (scope == Scope.PICK) {
                    pending.forEach { q ->
                        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                            .toggleable(q.id in picked, role = Role.Checkbox) { on -> picked = if (on) picked + q.id else picked - q.id }
                            .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = q.id in picked, onCheckedChange = null)
                            Spacer(Modifier.width(8.dp))
                            Text(q.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            if (app.presets.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    app.presets.forEach { p -> FilterChip(selected = s == p.settings, onClick = { s = p.settings }, label = { Text(presetName(p), maxLines = 1) }) }
                    AssistChip(onClick = { savePreset = true }, label = { Text(stringResource(R.string.save_as_preset)) }, leadingIcon = { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)) })
                }
            }

            // ---- Paper
            val paperSum = listOfNotNull(paperLabel(s.media), mediaTypeLabel(s.mediaType),
                if (s.borderless && borderlessOk) stringResource(R.string.borderless) else null).joinToString(" · ")
            Fold("paper", Icons.Outlined.Description, stringResource(R.string.sec_paper), paperSum, "paper" in open, ::toggle) {
                Choice(stringResource(R.string.paper_size), s.media, sizes, { paperLabel(it) }) { m ->
                    s = s.copy(media = m, borderless = s.borderless && (caps?.supportsBorderless(m, s.mediaType) ?: PaperSizes.G3410_BORDERLESS.any { it.sameSizeAs(m) }))
                }
                Choice(stringResource(R.string.paper_type), s.mediaType, types, { mediaTypeLabel(it) }) { t ->
                    // Photo paper and a high quality go together; plain paper keeps what was chosen.
                    s = s.copy(mediaType = t, quality = if (MediaTypes.isPhoto(t) && s.quality == PrintQuality.NORMAL) PrintQuality.HIGH else s.quality,
                        borderless = s.borderless && (caps?.supportsBorderless(s.media, t) ?: true))
                }
                caps?.mediaSources?.takeIf { it.size > 1 }?.let { sources ->
                    Choice(stringResource(R.string.paper_source), s.mediaSource ?: sources.first(), sources, { it }) { s = s.copy(mediaSource = it) }
                }
                SwitchRow(stringResource(R.string.borderless), s.borderless && borderlessOk, enabled = borderlessOk,
                    sub = when {
                        borderlessOk -> stringResource(R.string.borderless_sub)
                        borderlessType != null -> stringResource(R.string.borderless_needs_type, mediaTypeLabel(borderlessType))
                        else -> stringResource(R.string.borderless_unavailable)
                    }) { s = s.copy(borderless = it, scaleMode = if (it) ScaleMode.FILL else s.scaleMode) }
                if (s.borderless && borderlessOk) {
                    Text(stringResource(R.string.extension_label, "%.1f".format(s.borderlessExtensionPercent)), style = MaterialTheme.typography.bodyMedium)
                    Slider(value = s.borderlessExtensionPercent.toFloat(), onValueChange = { s = s.copy(borderlessExtensionPercent = (it * 2).toInt() / 2.0) }, valueRange = 0f..3f, steps = 5)
                    Text(stringResource(R.string.extension_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (MediaTypes.isPlain(s.mediaType) && !app.plainPaperBorderlessWarningDismissed) {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.padding(vertical = 6.dp)) {
                            Column(Modifier.padding(12.dp)) {
                                Text(stringResource(R.string.plain_borderless_warning))
                                TextButton(onClick = { vm.updateAppSettings { it.copy(plainPaperBorderlessWarningDismissed = true) } }) { Text(stringResource(R.string.dont_show_again)) }
                            }
                        }
                    }
                }
            }

            // ---- Quality and colour
            val qLabel = stringResource(when (s.quality) { PrintQuality.DRAFT -> R.string.q_draft; PrintQuality.NORMAL -> R.string.q_normal; PrintQuality.HIGH -> R.string.q_high })
            val cLabel = stringResource(if (s.colorMode == ColorMode.COLOR) R.string.color else R.string.grayscale)
            val profiles = app.colorProfiles
            val profName = profiles.firstOrNull { it.id == s.colorProfileId }?.name
            Fold("quality", Icons.Outlined.Palette, stringResource(R.string.sec_quality), listOfNotNull(qLabel, cLabel, profName).joinToString(" · "), "quality" in open, ::toggle) {
                Choice(stringResource(R.string.quality), s.quality, PrintQuality.entries, { stringResource(when (it) { PrintQuality.DRAFT -> R.string.q_draft; PrintQuality.NORMAL -> R.string.q_normal; PrintQuality.HIGH -> R.string.q_high }) }) { s = s.copy(quality = it) }
                Choice(stringResource(R.string.color_mode), s.colorMode, ColorMode.entries, { stringResource(if (it == ColorMode.COLOR) R.string.color else R.string.grayscale) }) { s = s.copy(colorMode = it) }
                if (profiles.isNotEmpty()) {
                    val none = stringResource(R.string.profile_auto)
                    Choice(stringResource(R.string.color_profile), s.colorProfileId, listOf<String?>(null) + profiles.map { it.id },
                        { id -> profiles.firstOrNull { p -> p.id == id }?.name ?: none }) { s = s.copy(colorProfileId = it) }
                }
            }

            // ---- Pages and copies
            val pagesSum = listOfNotNull(
                stringResource(R.string.copies_n, s.copies),
                s.pageRange.ifBlank { null },
                when (s.pageSubset) { PageSubset.ALL -> null; PageSubset.ODD -> stringResource(R.string.subset_odd); PageSubset.EVEN -> stringResource(R.string.subset_even) },
                if (s.reverseOrder) stringResource(R.string.reverse_order) else null,
            ).joinToString(" · ")
            Fold("pages", Icons.Outlined.FileCopy, stringResource(R.string.sec_pages), pagesSum, "pages" in open, ::toggle) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.copies_n, s.copies), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    FilledTonalIconButton(onClick = { s = s.copy(copies = (s.copies - 1).coerceAtLeast(1)) }, enabled = s.copies > 1) { Icon(Icons.Filled.Remove, null) }
                    FilledTonalIconButton(onClick = { s = s.copy(copies = (s.copies + 1).coerceAtMost(99)) }, enabled = s.copies < 99) { Icon(Icons.Filled.Add, null) }
                }
                if (s.copies > 1) SwitchRow(stringResource(R.string.collate), s.collate) { s = s.copy(collate = it) }
                OutlinedTextField(s.pageRange, { s = s.copy(pageRange = it) }, label = { Text(stringResource(R.string.page_range)) },
                    placeholder = { Text("1-3, 5, 8-") }, isError = !rangeOk, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text(stringResource(if (rangeOk) R.string.page_range_help else R.string.page_range_bad)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text))
                val pickable = item?.pageCount
                if (pickable != null && pickable in 2..PAGE_PICKER_MAX) {
                    OutlinedButton(onClick = { pickPages = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.pick_pages_button, pickable)) }
                }
                Choice(stringResource(R.string.page_subset), s.pageSubset, PageSubset.entries, { stringResource(when (it) { PageSubset.ALL -> R.string.subset_all; PageSubset.ODD -> R.string.subset_odd; PageSubset.EVEN -> R.string.subset_even }) }) { s = s.copy(pageSubset = it) }
                SwitchRow(stringResource(R.string.reverse_order), s.reverseOrder) { s = s.copy(reverseOrder = it) }
            }

            // ---- Layout and placement
            val scaleLabel = stringResource(when (s.scaleMode) { ScaleMode.FIT -> R.string.sc_fit; ScaleMode.FILL -> R.string.sc_fill; ScaleMode.ACTUAL_SIZE -> R.string.sc_actual; ScaleMode.CUSTOM_PERCENT -> R.string.sc_custom })
            val singleLayout = s.special == SpecialLayout.NONE && s.nUp == 1
            val layoutSum = listOfNotNull(
                if (s.special != SpecialLayout.NONE) stringResource(layoutLabel(s.special)) else scaleLabel,
                if (s.special == SpecialLayout.NONE && s.nUp > 1) stringResource(R.string.n_per_sheet, s.nUp) else null,
                if (singleLayout && s.hasHandPlacement) stringResource(R.string.place_moved) else null,
            ).joinToString(" · ")
            Fold("layout", Icons.Outlined.Dashboard, stringResource(R.string.sec_layout), layoutSum, "layout" in open, ::toggle) {
                Choice(stringResource(R.string.layout), s.special, SpecialLayout.entries, { stringResource(layoutLabel(it)) }) { s = s.copy(special = it, nUp = if (it != SpecialLayout.NONE) 1 else s.nUp) }
                Choice(stringResource(R.string.orientation), s.orientation, Orientation.entries, { stringResource(when (it) { Orientation.AUTO -> R.string.or_auto; Orientation.PORTRAIT -> R.string.or_portrait; Orientation.LANDSCAPE -> R.string.or_landscape }) }) { s = s.copy(orientation = it) }
                when (s.special) {
                    SpecialLayout.NONE -> {
                        Choice(stringResource(R.string.scaling), s.scaleMode, ScaleMode.entries, { stringResource(when (it) { ScaleMode.FIT -> R.string.sc_fit; ScaleMode.FILL -> R.string.sc_fill; ScaleMode.ACTUAL_SIZE -> R.string.sc_actual; ScaleMode.CUSTOM_PERCENT -> R.string.sc_custom }) }) { s = s.copy(scaleMode = it) }
                        if (s.scaleMode == ScaleMode.CUSTOM_PERCENT) {
                            Text(stringResource(R.string.percent_n, s.customScalePercent))
                            Slider(value = s.customScalePercent.toFloat(), onValueChange = { s = s.copy(customScalePercent = it.toInt()) }, valueRange = 25f..400f)
                        }
                        Choice(stringResource(R.string.pages_per_sheet), s.nUp, listOf(1, 2, 4, 6, 9, 16), { it.toString() }) { s = s.copy(nUp = it) }
                        if (s.nUp > 1) {
                            Choice(stringResource(R.string.nup_order), s.nUpOrder, NUpOrder.entries, { stringResource(if (it == NUpOrder.ROWS_FIRST) R.string.rows_first else R.string.columns_first) }) { s = s.copy(nUpOrder = it) }
                            SwitchRow(stringResource(R.string.nup_borders), s.nUpBorders) { s = s.copy(nUpBorders = it) }
                        }
                        if (s.nUp == 1) {
                            // Hand placement: move and resize the page on the sheet.
                            Surface(onClick = { placing = true }, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.OpenWith, null)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(stringResource(R.string.place_title), style = MaterialTheme.typography.titleSmall)
                                        Text(if (s.hasHandPlacement) stringResource(R.string.place_state, (s.placeZoom * 100).roundToInt(), s.placeOffsetXmm.roundToInt(), s.placeOffsetYmm.roundToInt())
                                            else stringResource(R.string.place_sub), style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (s.hasHandPlacement) TextButton(onClick = { s = s.copy(placeZoom = 1.0, placeOffsetXmm = 0.0, placeOffsetYmm = 0.0) }) { Text(stringResource(R.string.place_reset)) }
                                }
                            }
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
                if (!s.borderless) {
                    SwitchRow(stringResource(R.string.custom_margins), s.customMarginMm != null) { s = s.copy(customMarginMm = if (it) 10.0 else null) }
                    s.customMarginMm?.let { m ->
                        Text(stringResource(R.string.margin_mm, m.toInt()))
                        Slider(value = m.toFloat(), onValueChange = { s = s.copy(customMarginMm = it.toInt().toDouble()) }, valueRange = 3f..30f)
                    }
                }
            }

            // ---- Extras
            val extrasSum = listOfNotNull(
                s.stamp?.let { if (it.imageUri != null) stringResource(R.string.wm_picture) else "“${it.text}”" },
                if (s.pageNumbers) stringResource(R.string.sum_numbers) else null,
                if (s.mirror) stringResource(R.string.sum_mirror) else null,
            ).joinToString(" · ").ifEmpty { stringResource(R.string.sum_none) }
            Fold("extras", Icons.Outlined.AutoFixHigh, stringResource(R.string.sec_extras), extrasSum, "extras" in open, ::toggle) {
val mark = s.watermark ?: s.watermarkText?.let { com.printrev.core.model.Stamp(text = it) }
                val draft = stringResource(R.string.wm_draft)
                SwitchRow(stringResource(R.string.wm_title), mark != null) { on ->
                    s = s.copy(watermarkText = null, watermark = if (on) vm.settings.value.lastStamp?.copy(pages = "") ?: com.printrev.core.model.Stamp(text = draft) else null)
                }
                if (mark != null) StampControls(vm, mark, forFile = false) { s = s.copy(watermarkText = null, watermark = it) }
                SwitchRow(stringResource(R.string.page_numbers), s.pageNumbers) { s = s.copy(pageNumbers = it) }
                SwitchRow(stringResource(R.string.mirror), s.mirror, sub = stringResource(R.string.mirror_sub)) { s = s.copy(mirror = it) }
            }

            // ---- Two-sided (always by hand on this printer)
            val dxLabel = stringResource(when (s.duplex) { DuplexMode.OFF -> R.string.dx_off; DuplexMode.MANUAL_LONG_EDGE -> R.string.sum_dx_long; DuplexMode.MANUAL_SHORT_EDGE -> R.string.sum_dx_short })
            Fold("duplex", Icons.Outlined.Flip, stringResource(R.string.sec_duplex), dxLabel, "duplex" in open, ::toggle) {
                Choice(stringResource(R.string.two_sided), s.duplex, DuplexMode.entries, { stringResource(when (it) { DuplexMode.OFF -> R.string.dx_off; DuplexMode.MANUAL_LONG_EDGE -> R.string.dx_long; DuplexMode.MANUAL_SHORT_EDGE -> R.string.dx_short }) }) { s = s.copy(duplex = it) }
                if (s.duplex != DuplexMode.OFF) {
                    SwitchRow(stringResource(R.string.start_each_file_new_sheet), s.startEachFileOnNewSheet) { s = s.copy(startEachFileOnNewSheet = it) }
                    Text(stringResource(R.string.duplex_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    if (placing) PlacementEditor(s, preview, onChange = { s = it }, onDone = { placing = false })
    }

    val pickerPages = item?.pageCount
    if (pickPages && pickerPages != null) {
        PagePickerDialog(s.pageRange, pickerPages, onDone = { r -> s = s.copy(pageRange = r); pickPages = false }, onDismiss = { pickPages = false })
    }
    if (savePreset) {
        var name by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { savePreset = false }, title = { Text(stringResource(R.string.save_as_preset)) },
            text = { OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.name)) }, singleLine = true) },
            confirmButton = { TextButton(onClick = { if (name.isNotBlank()) vm.savePreset(name, s.normalized()); savePreset = false }) { Text(stringResource(R.string.save)) } },
            dismissButton = { TextButton(onClick = { savePreset = false }) { Text(stringResource(R.string.cancel)) } })
    }
}

/** A folding group: icon, title and a light one-line summary of what is set inside. */
@Composable
internal fun Fold(key: String, icon: ImageVector, title: String, summary: String, expanded: Boolean, onToggle: (String) -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val turn by animateFloatAsState(if (expanded) 180f else 0f, label = "fold")
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.fillMaxWidth().clickable { onToggle(key) }.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.Filled.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.graphicsLayer { rotationZ = turn })
            }
            AnimatedVisibility(expanded, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), content = content)
            }
        }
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

/** Whole numbers for large amounts (dinars), two decimals for small ones (dollars). */
internal fun formatMoney(v: Double): String =
    if (v >= 100) "%,d".format(java.util.Locale.ROOT, Math.round(v)) else "%.2f".format(java.util.Locale.ROOT, v)
