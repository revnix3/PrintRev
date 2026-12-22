package com.printrev.app.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.printrev.app.R
import com.printrev.app.translate.TrMark
import com.printrev.app.translate.TrMode
import com.printrev.app.translate.TrStage
import com.printrev.app.translate.TranslateViewModel
import com.printrev.translate.Catalog
import com.printrev.translate.Pack
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Offline translation of a PDF, a picture or typed text. The text detector finds the lines, the
 * translator turns each paragraph into the other language, and the result prints in place of the
 * original or under each paragraph on a highlight. Language packs come from the project's GitHub page.
 */
@Composable
fun TranslateScreen(vm: AppViewModel, initial: Uri? = null, onClose: () -> Unit, openReader: (Uri) -> Unit) {
    val tv: TranslateViewModel = viewModel()
    LaunchedEffect(initial) { if (initial != null && tv.sourceUri != initial) tv.choose(initial) }
    var storeOpen by remember { mutableStateOf(false) }
    BackHandler { if (storeOpen) storeOpen = false else onClose() }
    tv.message?.let { key ->
        val ctx = LocalContext.current
        LaunchedEffect(key) {
            val id = ctx.resources.getIdentifier(key, "string", ctx.packageName)
            vm.notify(UiMessage(if (id != 0) key else "tr_failed", null))
            tv.message = null
        }
    }
    if (storeOpen) LanguageStore(tv) { storeOpen = false } else TranslateMain(vm, tv, onClose, openReader) { storeOpen = true }
}

@Composable
private fun langName(code: String): String {
    val loc = LocalConfiguration.current.locales[0]
    return if (code == "und") "—" else Locale(code).getDisplayLanguage(loc).replaceFirstChar { it.titlecase(loc) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TranslateMain(vm: AppViewModel, tv: TranslateViewModel, onClose: () -> Unit, openReader: (Uri) -> Unit, openStore: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) tv.choose(u) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { out ->
        if (out != null) vm.runFileTool({ ctx.contentResolver.openOutputStream(out)?.use { tv.writePdf(it) }; "tr_saved" })
    }
    var typing by remember { mutableStateOf(false) }
    val stage = tv.stage
    val busy = stage is TrStage.Reading || stage is TrStage.Translating || stage is TrStage.Writing
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    fun copy(text: String) { clipboard.setText(androidx.compose.ui.text.AnnotatedString(text)); vm.notify(UiMessage("tr_copied", null)) }
    val hasSource = tv.sourceUri != null || tv.pasted.isNotBlank()

    SubPage(stringResource(R.string.tr_title), onClose, bottomBar = {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (stage) {
                    is TrStage.Reading -> ProgressLine(stringResource(R.string.tr_reading, stage.page + 1, stage.pages), -1f)
                    is TrStage.Translating -> ProgressLine(stringResource(R.string.tr_translating, stage.done, stage.total), stage.done.toFloat() / stage.total.coerceAtLeast(1))
                    is TrStage.Writing -> ProgressLine(stringResource(R.string.tr_making), -1f)
                    else -> {}
                }
                if (stage is TrStage.Done) {
                    // Nothing goes to the print queue by itself: printing is its own button.
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { tv.output?.let(openReader) }, enabled = tv.output != null, modifier = Modifier.weight(1f).height(52.dp)) { Text(stringResource(R.string.tr_open)) }
                        OutlinedButton(onClick = { save.launch(tv.outputName()) }, modifier = Modifier.weight(1f).height(52.dp)) { Text(stringResource(R.string.tr_save_pdf)) }
                        OutlinedButton(onClick = { tv.output?.let { vm.addUris(listOf(it), copy = true); vm.notify(UiMessage("tr_queued", null)) } },
                            enabled = tv.output != null, modifier = Modifier.weight(1f).height(52.dp)) { Text(stringResource(R.string.tr_print)) }
                    }
                } else if (busy) {
                    OutlinedButton(onClick = { tv.cancel() }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(stringResource(R.string.cancel)) }
                } else {
                    Button(onClick = { tv.remember(); tv.start() }, enabled = hasSource, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Text(stringResource(R.string.tr_go))
                    }
                }
            }
        }
    }) {
        // Source
        SectionTitle(stringResource(R.string.tr_source))
        if (tv.sourceUri != null) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Description, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(tv.sourceName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        tv.detected?.let { Text(stringResource(R.string.tr_detected, langName(it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    IconButton(onClick = { tv.clearSource() }) { Icon(Icons.Outlined.Close, stringResource(R.string.remove)) }
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pick.launch(arrayOf("application/pdf", "image/*")) }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.DocumentScanner, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.tr_pick))
                }
                OutlinedButton(onClick = { typing = !typing }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.tr_type)) }
            }
            if (typing || tv.pasted.isNotEmpty()) {
                OutlinedTextField(tv.pasted, { tv.pasted = it }, Modifier.fillMaxWidth().height(160.dp), placeholder = { Text(stringResource(R.string.tr_type_hint)) })
            }
        }

        // Languages
        SectionTitle(stringResource(R.string.tr_languages))
        val langs = Catalog.languages
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.tr_from), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LangPicker(listOf<String?>(null) + langs, tv.from, { if (it == null) stringResource(R.string.tr_auto) else langName(it) }) { tv.from = it }
            }
            IconButton(onClick = { val f = tv.sourceLang; if (f != null) { tv.from = tv.to; tv.to = f } }) { Icon(Icons.Outlined.SwapHoriz, stringResource(R.string.tr_swap)) }
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.tr_to), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LangPicker(langs, tv.to, { langName(it!!) }) { tv.to = it!! }
            }
        }
        if (!tv.routeExists()) Note(stringResource(R.string.tr_no_route))
        val missing = tv.missing()
        if (missing.isNotEmpty()) NeedPacks(tv, missing, openStore)
        TextButton(onClick = openStore) { Icon(Icons.Outlined.Language, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.tr_store)) }

        // Layout
        SectionTitle(stringResource(R.string.tr_layout))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            TrMode.entries.forEachIndexed { i, m ->
                SegmentedButton(selected = tv.mode == m, onClick = { if (tv.mode != m) { tv.mode = m; tv.remember(); tv.rewrite() } }, shape = SegmentedButtonDefaults.itemShape(i, TrMode.entries.size)) {
                    Text(stringResource(if (m == TrMode.UNDER) R.string.tr_mode_under_small else R.string.tr_mode_inplace))
                }
            }
        }
        if (tv.mode == TrMode.UNDER) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                Text(stringResource(R.string.tr_highlight), Modifier.weight(1f))
                TrMark.entries.forEach { m ->
                    val sel = tv.mark == m
                    val none = m == TrMark.NONE
                    Box(Modifier.size(34.dp).clip(CircleShape).background(if (none) Color.White else Color(m.fill))
                        .border(if (sel) 3.dp else 1.dp, Color(m.edge), CircleShape).clickable { if (tv.mark != m) { tv.mark = m; tv.remember(); tv.rewrite() } },
                        contentAlignment = Alignment.Center) {
                        if (none) Text("A", color = Color(m.edge), style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
        Note(stringResource(R.string.tr_math_note))

        // Result preview
        if (tv.blocks.isNotEmpty() && tv.results.isNotEmpty()) {
            SectionTitle(stringResource(R.string.tr_preview))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { copy(tv.originalText()) }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.tr_copy_orig)) }
                OutlinedButton(onClick = { copy(tv.translatedText()) }, enabled = stage is TrStage.Done, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.tr_copy_tr)) }
            }
            androidx.compose.foundation.text.selection.SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    tv.blocks.take(40).forEachIndexed { i, b -> PreviewBlock(b.text, tv.results.getOrNull(i), b.keep, tv) }
                }
            }
            if (tv.blocks.size > 40) Note(stringResource(R.string.tr_more, tv.blocks.size - 40))
        } else if (!hasSource) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.Top) {
                Quill(Modifier.padding(top = 6.dp, start = 4.dp).size(18.dp))
                Note(stringResource(R.string.tr_intro), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ProgressLine(label: String, value: Float) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        if (value < 0) LinearProgressIndicator(Modifier.fillMaxWidth()) else LinearProgressIndicator({ value }, Modifier.fillMaxWidth())
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LangPicker(options: List<String?>, value: String?, label: @Composable (String?) -> String, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = !open }, modifier = Modifier.fillMaxWidth()) { Text(label(value), maxLines = 1, overflow = TextOverflow.Ellipsis) }
    if (open) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { o -> FilterChip(selected = o == value, onClick = { onPick(o); open = false }, label = { Text(label(o)) }) }
        }
    }
}

@Composable
private fun NeedPacks(tv: TranslateViewModel, missing: List<Pack>, openStore: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.tr_need_title), style = MaterialTheme.typography.titleSmall)
            missing.forEach { p -> PackRow(tv, p, compact = true) }
        }
    }
}

@Composable
private fun PreviewBlock(orig: String, tr: String?, keep: Boolean, tv: TranslateViewModel) {
    val rtl = tv.to in setOf("ar", "fa", "ur")
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(orig, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = if (tv.mode == TrMode.REPLACE && !keep) 2 else 8, overflow = TextOverflow.Ellipsis)
        if (!keep) {
            val m = tv.mark
            Surface(shape = MaterialTheme.shapes.small, color = if (m == TrMark.NONE) Color.White else Color(m.fill), contentColor = Color(0xFF16171C),
                border = BorderStroke(0.dp, Color.Transparent), modifier = Modifier.fillMaxWidth().padding(top = 3.dp)) {
                Row {
                    Box(Modifier.width(3.dp).height(1.dp))
                    if (tr == null) Box(Modifier.padding(10.dp)) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) }
                    else Text(tr, Modifier.padding(horizontal = 10.dp, vertical = 6.dp).fillMaxWidth(),
                        style = MaterialTheme.typography.bodyMedium.copy(textDirection = if (rtl) TextDirection.Rtl else TextDirection.Content))
                }
            }
        }
    }
}

@Composable
private fun LanguageStore(tv: TranslateViewModel, onClose: () -> Unit) {
    SubPage(stringResource(R.string.tr_store), onClose) {
        Note(stringResource(R.string.tr_store_note))
        SectionTitle(stringResource(R.string.tr_basics))
        val basics = Catalog.packs.filter { it.basic }
        basics.forEach { PackRow(tv, it) }
        tv.installedTick
        if (basics.any { !tv.store.installed(it) }) {
            Button(onClick = { tv.downloadBasics() }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.CloudDownload, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.tr_get_basics))
            }
        }
        SectionTitle(stringResource(R.string.tr_more_langs))
        Catalog.packs.filter { !it.basic && !it.light }.forEach { PackRow(tv, it) }
        // The older packs stay out of the way; those already on the phone are shown so they can be removed.
        val light = Catalog.packs.filter { it.light }
        var showLight by remember { mutableStateOf(false) }
        TextButton(onClick = { showLight = !showLight }) { Text(stringResource(R.string.tr_light_packs)) }
        Note(stringResource(R.string.tr_light_note))
        light.filter { showLight || tv.store.installed(it) }.forEach { PackRow(tv, it) }
    }
}

@Composable
private fun packTitle(p: Pack): String =
    if (p.ocr) stringResource(R.string.tr_reader_for, if (p.id == "ocr-ar") langName("ar") else stringResource(R.string.tr_latin))
    else "${langName(p.from)} ${if (LocalLayoutDirection.current == LayoutDirection.Rtl) "←" else "→"} ${langName(p.to)}"

@Composable
private fun PackRow(tv: TranslateViewModel, p: Pack, compact: Boolean = false) {
    tv.installedTick
    val installed = tv.store.installed(p)
    val dl = tv.downloads[p.id]
    Surface(shape = MaterialTheme.shapes.medium, color = if (compact) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = if (compact) 0.dp else 12.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(packTitle(p), style = MaterialTheme.typography.bodyLarge)
                    val sub = when {
                        installed -> stringResource(R.string.tr_installed, tv.store.sizeOnDisk(p) / 1_000_000)
                        p.sizeMb > 0 -> stringResource(R.string.tr_size, p.sizeMb)
                        else -> null
                    }
                    if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = if (compact) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                when {
                    dl != null -> IconButton(onClick = { tv.cancelDownload(p) }) { Icon(Icons.Outlined.Close, stringResource(R.string.cancel)) }
                    installed -> IconButton(onClick = { tv.delete(p) }) { Icon(Icons.Outlined.Delete, stringResource(R.string.remove)) }
                    else -> IconButton(onClick = { tv.download(p) }) { Icon(Icons.Outlined.CloudDownload, stringResource(R.string.tr_download)) }
                }
            }
            if (dl != null) { if (dl < 0) LinearProgressIndicator(Modifier.fillMaxWidth()) else LinearProgressIndicator({ dl }, Modifier.fillMaxWidth()) }
        }
    }
}
