package com.printrev.app.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.outlined.CallMerge
import androidx.compose.material.icons.outlined.CallSplit
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.printrev.app.R
import com.printrev.app.files.PageOp
import com.printrev.app.files.PdfTools
import com.printrev.app.files.parseRanges
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class FileMode { HOME, MERGE, SPLIT, ORGANIZE }

/**
 * File tools: edit a picture or page, join files into one PDF, split a PDF, and reorder, turn or
 * drop its pages. PDF pages are copied as they are, so text stays sharp.
 */
@Composable
fun FilesScreen(vm: AppViewModel, onClose: () -> Unit, openEditor: (String) -> Unit) {
    var mode by remember { mutableStateOf(FileMode.HOME) }
    val back = { if (mode == FileMode.HOME) onClose() else mode = FileMode.HOME }
    BackHandler { back() }
    val title = stringResource(when (mode) {
        FileMode.HOME -> R.string.files_title; FileMode.MERGE -> R.string.files_merge
        FileMode.SPLIT -> R.string.files_split; FileMode.ORGANIZE -> R.string.files_organize
    })
    when (mode) {
        FileMode.HOME -> SubPage(title, onClose) { FilesHome(vm, openEditor) { mode = it } }
        FileMode.MERGE -> MergePage(vm, title, back)
        FileMode.SPLIT -> SubPage(title, back) { SplitPage(vm) }
        FileMode.ORGANIZE -> OrganizePage(vm, title, back)
    }
}

@Composable
private fun FilesHome(vm: AppViewModel, openEditor: (String) -> Unit, go: (FileMode) -> Unit) {
    val pickEdit = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) vm.addForEdit(u, openEditor) }
    FileCard(Icons.Outlined.Edit, R.string.files_edit, R.string.files_edit_sub) { pickEdit.launch(arrayOf("image/*", "application/pdf")) }
    FileCard(Icons.Outlined.CallMerge, R.string.files_merge, R.string.files_merge_sub) { go(FileMode.MERGE) }
    FileCard(Icons.Outlined.CallSplit, R.string.files_split, R.string.files_split_sub) { go(FileMode.SPLIT) }
    FileCard(Icons.Outlined.ViewModule, R.string.files_organize, R.string.files_organize_sub) { go(FileMode.ORGANIZE) }
    Note(stringResource(R.string.files_note))
}

@Composable
private fun FileCard(icon: ImageVector, title: Int, sub: Int, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun BottomAction(label: String, enabled: Boolean, busy: Boolean, onClick: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Button(onClick = onClick, enabled = enabled && !busy,
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp).height(52.dp)) {
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) else Text(label)
        }
    }
}

@Composable
private fun MergePage(vm: AppViewModel, title: String, back: () -> Unit) {
    val ctx = LocalContext.current
    val files = remember { mutableStateListOf<Uri>() }
    var busy by remember { mutableStateOf(false) }
    var toQueue by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files.addAll(it) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { out ->
        if (out == null) return@rememberLauncherForActivityResult
        busy = true
        val list = files.toList()
        vm.runFileTool({
            ctx.contentResolver.openOutputStream(out)?.use { PdfTools.merge(ctx, list, it) }
            if (toQueue) vm.addUris(listOf(out), copy = true)
            "files_merged"
        }) { busy = false; files.clear() }
    }
    SubPage(title, back, bottomBar = {
        BottomAction(stringResource(R.string.files_merge_save, files.size), files.size >= 2, busy) { save.launch(mergedName(ctx, files)) }
    }) {
        files.forEachIndexed { i, u ->
            val name = remember(u) { PdfTools.displayName(ctx, u) }
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (name.endsWith(".pdf", true)) Icons.Outlined.PictureAsPdf else Icons.Outlined.Image, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Text("${i + 1}. $name", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = { files.add(i - 1, files.removeAt(i)) }, enabled = i > 0) { Icon(Icons.Outlined.KeyboardArrowUp, stringResource(R.string.move_up)) }
                    IconButton(onClick = { files.add(i + 1, files.removeAt(i)) }, enabled = i < files.size - 1) { Icon(Icons.Outlined.KeyboardArrowDown, stringResource(R.string.move_down)) }
                    IconButton(onClick = { files.removeAt(i) }) { Icon(Icons.Outlined.Close, stringResource(R.string.remove)) }
                }
            }
        }
        OutlinedButton(onClick = { pick.launch(arrayOf("application/pdf", "image/*")) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(if (files.isEmpty()) R.string.files_pick_many else R.string.files_add_more))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.files_also_queue), Modifier.weight(1f))
            Switch(toQueue, { toQueue = it })
        }
        Note(stringResource(R.string.files_merge_note))
    }
}

private fun mergedName(ctx: android.content.Context, files: List<Uri>): String =
    (files.firstOrNull()?.let { PdfTools.displayName(ctx, it).substringBeforeLast('.') } ?: "PrintRev") + " + ${files.size - 1}.pdf"

@Composable
private fun SplitPage(vm: AppViewModel) {
    val ctx = LocalContext.current
    var source by remember { mutableStateOf<Uri?>(null) }
    var pages by remember { mutableStateOf(0) }
    var everyPage by remember { mutableStateOf(true) }
    var rangesText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) { source = u; pages = runCatching { PdfTools.pageCount(ctx, u) }.getOrDefault(0) }
    }
    val ranges = if (everyPage) (0 until pages).map { it..it } else parseRanges(rangesText, pages)
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val src = source; val r = ranges
        if (tree == null || src == null || r == null) return@rememberLauncherForActivityResult
        busy = true
        vm.runFileTool({ PdfTools.split(ctx, src, r, tree); "files_split_done" }) { busy = false }
    }
    OutlinedButton(onClick = { pick.launch(arrayOf("application/pdf")) }, modifier = Modifier.fillMaxWidth()) {
        Text(source?.let { PdfTools.displayName(ctx, it) + " · " + stringResource(R.string.files_pages, pages) } ?: stringResource(R.string.files_pick_pdf),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (source != null && pages > 0) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(everyPage, { everyPage = true }, label = { Text(stringResource(R.string.files_split_each)) })
            FilterChip(!everyPage, { everyPage = false }, label = { Text(stringResource(R.string.files_split_ranges)) })
        }
        if (!everyPage) {
            OutlinedTextField(rangesText, { rangesText = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.files_ranges_label)) }, placeholder = { Text("1-3, 4, 5-") },
                isError = rangesText.isNotBlank() && ranges == null,
                supportingText = { Text(stringResource(R.string.files_ranges_help)) })
        }
        Button(onClick = { folder.launch(null) }, enabled = !busy && ranges != null, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            else Text(stringResource(R.string.files_split_save, ranges?.size ?: 0))
        }
    }
    Note(stringResource(R.string.files_split_note))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OrganizePage(vm: AppViewModel, title: String, back: () -> Unit) {
    val ctx = LocalContext.current
    var source by remember { mutableStateOf<Uri?>(null) }
    val ops = remember { mutableStateListOf<PageOp>() }
    var busy by remember { mutableStateOf(false) }
    var toQueue by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(-1) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) {
            source = u; ops.clear(); selected = -1
            ops.addAll((0 until runCatching { PdfTools.pageCount(ctx, u) }.getOrDefault(0)).map { PageOp(it) })
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { out ->
        val src = source
        if (out == null || src == null) return@rememberLauncherForActivityResult
        busy = true
        val list = ops.toList()
        vm.runFileTool({
            ctx.contentResolver.openOutputStream(out)?.use { PdfTools.organize(ctx, src, list, it) }
            if (toQueue) vm.addUris(listOf(out), copy = true)
            "files_organized"
        }) { busy = false }
    }
    SubPage(title, back, bottomBar = {
        if (source != null) BottomAction(stringResource(R.string.files_organize_save, ops.size), ops.isNotEmpty(), busy) {
            save.launch(PdfTools.displayName(ctx, source!!).substringBeforeLast('.') + " (edited).pdf")
        }
    }) {
        OutlinedButton(onClick = { pick.launch(arrayOf("application/pdf")) }, modifier = Modifier.fillMaxWidth()) {
            Text(source?.let { PdfTools.displayName(ctx, it) } ?: stringResource(R.string.files_pick_pdf), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val src = source
        if (src != null) {
            Note(stringResource(R.string.files_organize_hint))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ops.forEachIndexed { i, op ->
                    val thumb by produceState<Bitmap?>(null, src, op.index) { value = withContext(Dispatchers.IO) { PdfTools.thumbnail(ctx, src, op.index, 220) } }
                    val on = selected == i
                    Surface(onClick = { selected = if (on) -1 else i }, shape = MaterialTheme.shapes.medium,
                        color = if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = if (on) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null) {
                        Column(Modifier.padding(6.dp).width(96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) {
                                thumb?.let {
                                    Image(it.asImageBitmap(), null, Modifier.rotate(op.rotation.toFloat()).aspectRatio(it.width.toFloat() / it.height)
                                        .background(Color.White).border(1.dp, MaterialTheme.colorScheme.outlineVariant))
                                }
                            }
                            Text(stringResource(R.string.files_page_n, op.index + 1), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            if (selected in ops.indices) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { ops.add(selected - 1, ops.removeAt(selected)); selected-- }, enabled = selected > 0) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.move_up)) }
                    IconButton(onClick = { ops.add(selected + 1, ops.removeAt(selected)); selected++ }, enabled = selected < ops.size - 1) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, stringResource(R.string.move_down)) }
                    IconButton(onClick = { ops[selected] = ops[selected].copy(rotation = (ops[selected].rotation + 90) % 360) }) {
                        Icon(Icons.AutoMirrored.Outlined.RotateRight, stringResource(R.string.ed_rotate_right)) }
                    IconButton(onClick = { ops.removeAt(selected); selected = -1 }) { Icon(Icons.Outlined.Delete, stringResource(R.string.remove)) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.files_also_queue), Modifier.weight(1f))
                Switch(toQueue, { toQueue = it })
            }
        }
    }
}


/**
 * After editing a file opened from Tools: the result is kept aside, out of the print queue,
 * until the user saves it, prints it or edits it again.
 */
@Composable
fun EditDoneScreen(vm: AppViewModel, itemId: String, onClose: () -> Unit, editAgain: () -> Unit) {
    val ctx = LocalContext.current
    val loose by vm.loose.collectAsStateWithLifecycle()
    val item = loose.firstOrNull { it.id == itemId }
    if (item == null) { androidx.compose.runtime.LaunchedEffect(Unit) { onClose() }; return }
    BackHandler { onClose() }
    val preview by produceState<Bitmap?>(null, item.uri) { value = vm.loadForEdit(item, 0, 1400) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")) { out ->
        if (out != null) vm.runFileTool({
            ctx.contentResolver.openInputStream(Uri.parse(item.uri))?.use { input -> ctx.contentResolver.openOutputStream(out)?.use { input.copyTo(it) } }
            "files_organized"
        })
    }
    SubPage(stringResource(R.string.ed_done_title), onClose, bottomBar = {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { save.launch(item.displayName) }, modifier = Modifier.weight(1f).height(52.dp)) { Text(stringResource(R.string.ed_save_copy)) }
                Button(onClick = { vm.queueLoose(itemId); onClose() }, modifier = Modifier.weight(1f).height(52.dp)) { Text(stringResource(R.string.ed_add_queue)) }
            }
        }
    }) {
        preview?.let { Image(it.asImageBitmap(), item.displayName, Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)) }
            ?: Box(Modifier.fillMaxWidth().aspectRatio(0.71f).background(MaterialTheme.colorScheme.surfaceContainerLow))
        Text(item.displayName, style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = editAgain, modifier = Modifier.weight(1f)) { Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.ed_edit_again)) }
            OutlinedButton(onClick = onClose, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.ed_done)) }
        }
        Note(stringResource(R.string.ed_done_note))
    }
}
