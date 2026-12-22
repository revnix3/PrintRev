package com.printrev.app.ui

import android.graphics.Bitmap
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.printrev.app.R
import com.printrev.app.files.PdfTools
import com.printrev.app.files.parseRanges
import com.printrev.core.model.Stamp
import com.printrev.core.model.StampSpot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStream

/** The file a tool works on: its name, page count and size, or a button to pick one. */
private class Source(val uri: Uri, val name: String, val pages: Int, val bytes: Long)

@Composable
private fun SourceRow(vm: AppViewModel, src: Source?, types: Array<String>, needPages: Boolean = true, onPicked: (Source?) -> Unit) {
    val ctx = LocalContext.current
    var picked by remember { mutableStateOf<Uri?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) picked = u }
    LaunchedEffect(picked) {
        val u = picked ?: return@LaunchedEffect
        val s = withContext(Dispatchers.IO) {
            val pages = if (PdfTools.isPdf(ctx, u)) runCatching { PdfTools.pageCount(ctx, u) }.getOrDefault(0) else 1
            val bytes = runCatching { ctx.contentResolver.openFileDescriptor(u, "r")?.use { it.statSize } }.getOrNull() ?: 0L
            Source(u, PdfTools.displayName(ctx, u), pages, bytes)
        }
        if (needPages && s.pages == 0) vm.notify(UiMessage("err_pdf_cannot_open")) else onPicked(s)
        picked = null
    }
    Surface(onClick = { pick.launch(types) }, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(if (src == null) Icons.Outlined.FolderOpen else Icons.Outlined.Description)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(src?.name ?: stringResource(if ("image/*" in types) R.string.ft_pick_any else R.string.files_pick_pdf), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                if (src != null) Text(listOfNotNull(if (src.pages > 0) stringResource(R.string.files_pages, src.pages) else null, if (src.bytes > 0) Formatter.formatShortFileSize(ctx, src.bytes) else null).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (src != null) Text(stringResource(R.string.ft_change), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** The shared frame of the one-file tools: pick a file, set it up, save the result as a new PDF. */
@Composable
private fun OneFileTool(
    vm: AppViewModel, title: String, back: () -> Unit, types: Array<String>, suffix: String, enabled: Boolean, offerPrint: Boolean = true, needPages: Boolean = true,
    write: (Uri, OutputStream) -> Unit, onSaved: () -> Unit = {}, preview: (@Composable ColumnScope.(Source) -> Unit)? = null, body: @Composable ColumnScope.(Source) -> Unit,
) {
    val ctx = LocalContext.current
    var src by remember { mutableStateOf<Source?>(null) }
    var busy by remember { mutableStateOf(false) }
    var toQueue by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { out ->
        val s = src
        if (out == null || s == null) return@rememberLauncherForActivityResult
        busy = true
        vm.runFileTool({
            // Made beside first, so a tool that fails never leaves a half-written file in the user's folder.
            val tmp = java.io.File.createTempFile("tool", ".pdf", ctx.cacheDir)
            try {
                tmp.outputStream().buffered().use { write(s.uri, it) }
                (ctx.contentResolver.openOutputStream(out, "wt") ?: throw com.printrev.app.files.PdfToolException("pdf_cannot_save")).use { o -> tmp.inputStream().use { it.copyTo(o) } }
            } catch (e: Throwable) {
                runCatching { android.provider.DocumentsContract.deleteDocument(ctx.contentResolver, out) }
                throw e
            } finally { tmp.delete() }
            if (toQueue) vm.addUris(listOf(out), copy = true)
            onSaved()
            "files_organized"
        }) { busy = false }
    }
    SubPage(title, back, bottomBar = {
        src?.let { s -> BottomAction(stringResource(R.string.ft_save), enabled, busy) { save.launch(s.name.substringBeforeLast('.') + " ($suffix).pdf") } }
    }, pinned = src?.let { s -> preview?.let { p -> { p(s) } } }) {
        SourceRow(vm, src, types, needPages) { src = it }
        src?.let { s ->
            body(s)
            if (offerPrint) SwitchRow(stringResource(R.string.files_also_queue), toQueue) { toQueue = it }
        }
        Note(stringResource(R.string.ft_note))
    }
}

/** A watermark or a signature on the pages of a file, with a live preview that can be dragged. */
@Composable
internal fun StampPage(vm: AppViewModel, title: String, signing: Boolean, back: () -> Unit) {
    val ctx = LocalContext.current
    val draft = stringResource(R.string.wm_draft)
    var stamp by remember {
        val last = vm.settings.value.lastStamp
        mutableStateOf(if (signing) Stamp(imageUri = vm.settings.value.templateStyles.values.firstNotNullOfOrNull { it.signatureUri }, spot = StampSpot.BOTTOM_RIGHT, size = 0.25f, angle = 0f, opacity = 1f, color = 0xFF111114.toInt(), bold = false)
            else (last ?: Stamp(text = draft)).copy(pages = "", offsetXmm = 0f, offsetYmm = 0f))
    }
    var page by remember { mutableIntStateOf(0) }
    OneFileTool(vm, title, back, arrayOf("application/pdf", "image/*"), stringResource(if (signing) R.string.ft_sfx_signed else R.string.ft_sfx_marked), enabled = !stamp.isEmpty,
        write = { u, out -> PdfTools.stamp(ctx, u, stamp, out) }, onSaved = { if (!signing) vm.updateAppSettings { it.copy(lastStamp = stamp) } }, preview = { src ->
        LaunchedEffect(src.uri) { page = if (signing) src.pages - 1 else 0; if (signing && src.pages > 1) stamp = stamp.copy(pages = src.pages.toString()) }
        val at = page.coerceIn(0, src.pages - 1)
        val shot by produceState<Bitmap?>(null, src.uri, at) {
            value = withContext(Dispatchers.IO) { if (PdfTools.isPdf(ctx, src.uri)) PdfTools.thumbnail(ctx, src.uri, at, 900) else PdfTools.pictureOnPage(ctx, src.uri, 900) }
        }
        val size by produceState(210f to 297f, src.uri, at) { value = withContext(Dispatchers.IO) { PdfTools.pageSizeMm(ctx, src.uri, at) } ?: shot?.let { if (it.width > it.height) 297f to 210f else null } ?: (210f to 297f) }
        val covered = stamp.pages.isBlank() || parseRanges(stamp.pages, src.pages)?.any { at in it } == true
        val tall = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.38f).dp
        StampPreview(shot, size.first, size.second, if (covered) stamp else Stamp(), Modifier.heightIn(max = tall)) { dx, dy -> stamp = stamp.copy(offsetXmm = stamp.offsetXmm + dx, offsetYmm = stamp.offsetYmm + dy) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (src.pages > 1) {
                IconButton({ page = at - 1 }, enabled = at > 0) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, stringResource(R.string.move_up)) }
                Text("${at + 1} / ${src.pages}", style = MaterialTheme.typography.labelLarge)
                IconButton({ page = at + 1 }, enabled = at < src.pages - 1) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, stringResource(R.string.move_down)) }
                Spacer(Modifier.width(12.dp))
            }
            Text(stringResource(R.string.wm_drag), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }) {
        StampControls(vm, stamp, forFile = true) { stamp = it }
    }
}

/** Page numbers written on a PDF that has none. */
@Composable
internal fun NumbersPage(vm: AppViewModel, title: String, back: () -> Unit) {
    val ctx = LocalContext.current
    var spot by rememberSaveable { mutableStateOf(StampSpot.BOTTOM) }
    var total by rememberSaveable { mutableStateOf(false) }
    var skipFirst by rememberSaveable { mutableStateOf(false) }
    var start by rememberSaveable { mutableStateOf("1") }
    OneFileTool(vm, title, back, arrayOf("application/pdf"), stringResource(R.string.ft_sfx_numbered), enabled = true,
        write = { u, out -> PdfTools.number(ctx, u, spot, start.toIntOrNull() ?: 1, total, skipFirst, out) }) {
        SectionTitle(stringResource(R.string.wm_place))
        listOf(listOf(StampSpot.TOP_LEFT to R.string.num_top_left, StampSpot.TOP to R.string.num_top, StampSpot.TOP_RIGHT to R.string.num_top_right),
            listOf(StampSpot.BOTTOM_LEFT to R.string.num_bottom_left, StampSpot.BOTTOM to R.string.num_bottom, StampSpot.BOTTOM_RIGHT to R.string.num_bottom_right)).forEach { row ->
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (s, l) -> FilterChip(spot == s, { spot = s }, { Text(stringResource(l), Modifier.fillMaxWidth(), maxLines = 1, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }, Modifier.weight(1f)) }
                }
            }
        }
        OutlinedTextField(start, { start = it.filter(Char::isDigit).take(4) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.num_start)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        SwitchRow(stringResource(R.string.num_total), total) { total = it }
        SwitchRow(stringResource(R.string.num_skip_first), skipFirst) { skipFirst = it }
    }
}

/** Makes a scanned or photo-heavy PDF smaller; words and drawings stay as they are. */
@Composable
internal fun ShrinkPage(vm: AppViewModel, title: String, back: () -> Unit) {
    val ctx = LocalContext.current
    var level by rememberSaveable { mutableIntStateOf(1) }
    var grey by rememberSaveable { mutableStateOf(false) }
    OneFileTool(vm, title, back, arrayOf("application/pdf"), stringResource(R.string.ft_sfx_small), enabled = true,
        write = { u, out -> val (side, q) = listOf(2200 to 0.8f, 1600 to 0.65f, 1100 to 0.5f)[level]; PdfTools.shrink(ctx, u, side, q, grey, out) }) {
        SectionTitle(stringResource(R.string.shr_how))
        listOf(R.string.shr_light to R.string.shr_light_sub, R.string.shr_normal to R.string.shr_normal_sub, R.string.shr_strong to R.string.shr_strong_sub).forEachIndexed { i, (t, sub) ->
            ChoiceRow(stringResource(t), stringResource(sub), level == i) { level = i }
        }
        SwitchRow(stringResource(R.string.shr_grey), grey, sub = stringResource(R.string.shr_grey_sub)) { grey = it }
    }
}

@Composable
private fun ChoiceRow(title: String, sub: String, on: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = MaterialTheme.shapes.medium, color = if (on) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            androidx.compose.material3.RadioButton(on, null)
        }
    }
}

/** Puts a password on a PDF, or takes a known one off. */
@Composable
internal fun LockPage(vm: AppViewModel, title: String, back: () -> Unit) {
    val ctx = LocalContext.current
    var locking by rememberSaveable { mutableStateOf(true) }
    var word by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    OneFileTool(vm, title, back, arrayOf("application/pdf"), stringResource(if (locking) R.string.ft_sfx_locked else R.string.ft_sfx_open), enabled = word.isNotEmpty() && (!locking || word == again),
        offerPrint = !locking, needPages = false, write = { u, out -> if (locking) PdfTools.lock(ctx, u, word, out) else PdfTools.unlock(ctx, u, word, out) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(locking, { locking = true }, { Text(stringResource(R.string.lock_add)) })
            FilterChip(!locking, { locking = false }, { Text(stringResource(R.string.lock_remove)) })
        }
        val keys = KeyboardOptions(keyboardType = KeyboardType.Password)
        OutlinedTextField(word, { word = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.lock_word)) }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = keys)
        if (locking) {
            OutlinedTextField(again, { again = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.lock_again)) }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = keys,
                isError = again.isNotEmpty() && again != word)
            Note(stringResource(R.string.lock_note))
        }
    }
}

/** Saves the pages of a PDF as pictures in a folder. */
@Composable
internal fun PicturesPage(vm: AppViewModel, title: String, back: () -> Unit) {
    val ctx = LocalContext.current
    var src by remember { mutableStateOf<Source?>(null) }
    var dpi by rememberSaveable { mutableIntStateOf(200) }
    var pages by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val s = src
    val ranges = if (s == null) null else if (pages.isBlank()) listOf(0 until s.pages) else parseRanges(pages, s.pages)
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree == null || s == null || ranges == null) return@rememberLauncherForActivityResult
        busy = true
        vm.runFileTool({ PdfTools.toPictures(ctx, s.uri, ranges.flatten().distinct(), dpi, tree); "files_split_done" }) { busy = false }
    }
    SubPage(title, back, bottomBar = { if (s != null) BottomAction(stringResource(R.string.pic_save, ranges?.flatten()?.distinct()?.size ?: 0), ranges != null, busy) { folder.launch(null) } }) {
        SourceRow(vm, s, arrayOf("application/pdf")) { src = it }
        if (s != null) {
            SectionTitle(stringResource(R.string.pic_sharpness))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(100 to R.string.pic_screen, 200 to R.string.pic_good, 300 to R.string.pic_print).forEach { (d, l) -> FilterChip(dpi == d, { dpi = d }, { Text(stringResource(l)) }) }
            }
            OutlinedTextField(pages, { pages = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.wm_pages)) }, placeholder = { Text("1, 3-5, 8-") }, isError = ranges == null)
        }
        Note(stringResource(R.string.files_split_note))
    }
}
