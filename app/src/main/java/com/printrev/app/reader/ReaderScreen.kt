package com.printrev.app.reader

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.SuggestionChip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.BrightnessMedium
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.printrev.app.R
import com.printrev.app.files.PageOp
import com.printrev.app.files.PdfTools
import com.printrev.app.ui.AppViewModel
import com.printrev.app.ui.Note
import com.printrev.app.ui.Quill
import com.printrev.app.ui.SectionTitle
import com.printrev.app.ui.SubPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Paper looks: as printed, warm sepia for long reading, and night (light text on dark). */
private val modes = listOf(R.string.rd_mode_paper, R.string.rd_mode_sepia, R.string.rd_mode_night)

private fun filterFor(mode: Int): ColorFilter? = when (mode) {
    1 -> ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
        0.94f, 0f, 0f, 0f, 0f,
        0f, 0.86f, 0f, 0f, 0f,
        0f, 0f, 0.70f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f)))
    // Night: inverts brightness, softened so white paper becomes dark grey, not pure black.
    2 -> ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
        -0.78f, 0f, 0f, 0f, 225f,
        0f, -0.78f, 0f, 0f, 225f,
        0f, 0f, -0.74f, 0f, 220f,
        0f, 0f, 0f, 1f, 0f)))
    else -> null
}

/**
 * The built-in PDF reader: light (Android's own renderer), remembers where you stopped in every file,
 * jumps by the file's sections, pinch to zoom, paper / sepia / night looks, its own brightness, and
 * one tap to translate, print or save a section.
 */
@Composable
fun ReaderScreen(vm: AppViewModel, start: String?, onClose: () -> Unit, openTranslate: (Uri) -> Unit) {
    var current by remember { mutableStateOf(start?.let { Uri.parse(it) }) }
    val u = current
    if (u == null) ReaderHome(onClose) { current = it } else ReaderView(vm, u, onClose = { if (start == null) current = null else onClose() }, openTranslate)
}

@Composable
private fun ReaderHome(onClose: () -> Unit, open: (Uri) -> Unit) {
    val ctx = LocalContext.current
    val store = remember { ReaderStore(ctx) }
    var recent by remember { mutableStateOf(store.recent()) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            open(u)
        }
    }
    SubPage(stringResource(R.string.rd_title), onClose) {
        Button(onClick = { pick.launch(arrayOf("application/pdf")) }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Icon(Icons.Outlined.FolderOpen, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.rd_open))
        }
        var shelves by remember { mutableStateOf(store.shelves()) }
        var filter by remember { mutableStateOf<String?>(null) }
        var naming by remember { mutableStateOf<String?>(null) } // uri to move after naming, or "" for none
        fun reload() { recent = store.recent(); shelves = store.shelves() }
        if (recent.isNotEmpty() || shelves.isNotEmpty()) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(filter == null, { filter = null }, { Text(stringResource(R.string.rd_shelf_all)) })
            shelves.forEach { sh ->
                val n = recent.count { it.shelf == sh }
                FilterChip(filter == sh, { filter = if (filter == sh) null else sh }, { Text("$sh · $n") })
            }
            AssistChip({ naming = "" }, { Text(stringResource(R.string.rd_shelf_new)) },
                leadingIcon = { Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)) })
        }
        // "All" shows every shelf as its own section, then the files not sorted yet.
        val groups: List<Pair<String, List<RecentDoc>>> = if (filter != null) listOf(filter!! to recent.filter { it.shelf == filter })
            else shelves.map { sh -> sh to recent.filter { it.shelf == sh } }.filter { it.second.isNotEmpty() } +
                listOf("" to recent.filter { it.shelf.isEmpty() || it.shelf !in shelves })
        groups.forEach { (sh, docs) ->
            if (docs.isEmpty() && filter == null) return@forEach
            SectionTitle(if (sh.isEmpty()) stringResource(if (shelves.isEmpty()) R.string.rd_recent else R.string.rd_shelf_none) else sh)
            if (docs.isEmpty()) Note(stringResource(R.string.rd_shelf_empty))
            docs.forEach { d -> RecentRow(d, shelves, store.suggest(d), open = { open(Uri.parse(d.uri)) },
                move = { to -> store.move(d.uri, to); reload() }, newShelf = { naming = d.uri },
                forget = { store.forget(d.uri); reload() }) }
            if (filter != null && sh.isNotEmpty()) TextButton({ store.removeShelf(sh); filter = null; reload() }) {
                Text(stringResource(R.string.rd_shelf_delete), color = MaterialTheme.colorScheme.error)
            }
        }
        naming?.let { target ->
            var name by remember { mutableStateOf("") }
            AlertDialog(onDismissRequest = { naming = null },
                title = { Text(stringResource(R.string.rd_shelf_new)) },
                text = { OutlinedTextField(name, { name = it }, singleLine = true, placeholder = { Text(stringResource(R.string.rd_shelf_hint)) }) },
                confirmButton = { TextButton({
                    if (name.isNotBlank()) { store.addShelf(name); if (target.isNotEmpty()) store.move(target, name.trim().take(40)) }
                    naming = null; reload()
                }) { Text(stringResource(android.R.string.ok)) } },
                dismissButton = { TextButton({ naming = null }) { Text(stringResource(android.R.string.cancel)) } })
        }
        if (recent.isEmpty()) Row(Modifier.padding(top = 12.dp)) {
            Quill(Modifier.padding(top = 6.dp, start = 4.dp).size(18.dp))
            Note(stringResource(R.string.rd_intro), Modifier.weight(1f))
        }
    }
}

@Composable
private fun RecentRow(d: RecentDoc, shelves: List<String>, suggested: String?, open: () -> Unit, move: (String) -> Unit, newShelf: () -> Unit, forget: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Surface(onClick = open, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Outlined.MenuBook, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(d.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                if (d.pages > 0) {
                    Text(stringResource(R.string.rd_stopped_at, d.page + 1, d.pages), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LinearProgressIndicator({ (d.page + 1f) / d.pages }, Modifier.fillMaxWidth().height(3.dp).clip(MaterialTheme.shapes.small))
                }
                // A file not on a shelf yet gets a one-tap suggestion when its name matches one.
                if (d.shelf.isEmpty() && suggested != null) SuggestionChip({ move(suggested) },
                    { Text(stringResource(R.string.rd_shelf_suggest, suggested), maxLines = 1) }, Modifier.height(28.dp))
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(if (d.shelf.isEmpty()) Icons.Outlined.BookmarkBorder else Icons.Outlined.Bookmark, stringResource(R.string.rd_shelf_move))
                }
                DropdownMenu(menu, { menu = false }) {
                    (listOfNotNull(suggested) + (shelves - setOfNotNull(suggested))).forEach { sh ->
                        DropdownMenuItem({ Text(if (sh == suggested) "$sh ★" else sh) }, { menu = false; move(sh) },
                            trailingIcon = { if (d.shelf == sh) Icon(Icons.Outlined.Check, null) })
                    }
                    if (d.shelf.isNotEmpty()) DropdownMenuItem({ Text(stringResource(R.string.rd_shelf_none)) }, { menu = false; move("") })
                    DropdownMenuItem({ Text(stringResource(R.string.rd_shelf_new)) }, { menu = false; newShelf() },
                        leadingIcon = { Icon(Icons.Outlined.Add, null) })
                    DropdownMenuItem({ Text(stringResource(R.string.remove)) }, { menu = false; forget() },
                        leadingIcon = { Icon(Icons.Outlined.Close, null) })
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, kotlinx.coroutines.FlowPreview::class)
@Composable
private fun ReaderView(vm: AppViewModel, uri: Uri, onClose: () -> Unit, openTranslate: (Uri) -> Unit) {
    val ctx = LocalContext.current
    val store = remember { ReaderStore(ctx) }
    val doc by produceState<ReaderDoc?>(null, uri) {
        value = withContext(Dispatchers.IO) { runCatching { ReaderDoc(ctx, uri) }.getOrNull() }
        if (value == null) { vm.notify(com.printrev.app.ui.UiMessage("err_pdf_cannot_open", null)); onClose() }
    }
    DisposableEffect(doc) { val d = doc; onDispose { d?.close() } }
    BackHandler { onClose() }
    val d = doc ?: run { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)); return }

    val saved = remember(uri) { store.get(uri.toString()) }
    val list = rememberLazyListState(saved?.page?.coerceIn(0, d.pageCount - 1) ?: 0, saved?.offset ?: 0)
    var mode by remember { mutableIntStateOf(store.mode) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var chrome by remember { mutableStateOf(true) }
    var sheet by remember { mutableStateOf<String?>(null) }   // "sections", "look", "goto"
    var widthPx by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val page = list.firstVisibleItemIndex

    // Remember the place: page and how far into it, a moment after scrolling stops.
    LaunchedEffect(d) {
        snapshotFlow { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }.debounce(400).collect { (p, o) ->
            store.save(RecentDoc(uri.toString(), d.name, p, d.pageCount, o))
        }
    }
    // Reader brightness applies only while reading; the phone's own setting comes back on leaving.
    val activity = ctx as? Activity
    var bright by remember { mutableFloatStateOf(store.brightness) }
    DisposableEffect(bright) {
        val w = activity?.window
        val before = w?.attributes?.screenBrightness
        w?.attributes = w?.attributes?.apply { screenBrightness = bright }
        onDispose { w?.attributes = w?.attributes?.apply { screenBrightness = before ?: -1f } }
    }
    val view = LocalView.current
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }

    val filter = remember(mode) { filterFor(mode) }
    val bg = when (mode) { 1 -> Color(0xFFE9DFC8); 2 -> Color(0xFF1B1B1E); else -> Color(0xFF5B5D63) }
    Box(Modifier.fillMaxSize().background(bg).onSizeChanged { widthPx = it.width }
        .pointerInput(Unit) {
            // Two fingers zoom and slide sideways; one finger scrolls the pages as usual.
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                do {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    if (ev.changes.count { it.pressed } >= 2) {
                        zoom = (zoom * ev.calculateZoom()).coerceIn(1f, 4f)
                        val maxPan = (zoom - 1f) * size.width / 2f
                        panX = (panX + ev.calculatePan().x).coerceIn(-maxPan, maxPan)
                        ev.changes.forEach { it.consume() }
                    }
                } while (ev.changes.any { it.pressed })
                if (zoom <= 1.01f) { zoom = 1f; panX = 0f }
            }
        }
        .pointerInput(Unit) {
            detectTapGestures(onTap = { chrome = !chrome }, onDoubleTap = { zoom = if (zoom > 1.2f) 1f else 2f; if (zoom == 1f) panX = 0f })
        }
    ) {
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = panX },
            contentPadding = PaddingValues(top = 72.dp, bottom = 96.dp, start = 8.dp, end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(d.ratios) { i, r ->
                // Sharper drawing when zoomed in, up to twice the screen width.
                val w = ((widthPx.coerceAtLeast(400)) * (if (zoom > 1.5f) 2f else 1f)).toInt()
                val bmp by produceState<Bitmap?>(null, i, w) { value = d.render(i, w) }
                Box(Modifier.fillMaxWidth().aspectRatio(r).background(Color.White)) {
                    bmp?.let { Image(it.asImageBitmap(), stringResource(R.string.rd_page_n, i + 1), Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, colorFilter = filter) }
                }
            }
        }
        AnimatedVisibility(chrome, Modifier.align(Alignment.TopCenter)) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.96f), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                    Text(d.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = { sheet = "sections" }) { Icon(Icons.AutoMirrored.Outlined.List, stringResource(R.string.rd_sections)) }
                    IconButton(onClick = { sheet = "look" }) { Icon(Icons.Outlined.BrightnessMedium, stringResource(R.string.rd_look)) }
                    IconButton(onClick = { openTranslate(uri) }) { Icon(Icons.Outlined.Translate, stringResource(R.string.tr_title)) }
                }
            }
        }
        AnimatedVisibility(chrome, Modifier.align(Alignment.BottomCenter)) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.96f), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { sheet = "goto" }) { Text("${page + 1} / ${d.pageCount}") }
                    var drag by remember { mutableStateOf<Float?>(null) }
                    if (d.pageCount > 1) Slider(
                        value = drag ?: page.toFloat(), valueRange = 0f..(d.pageCount - 1).toFloat(),
                        onValueChange = { drag = it }, onValueChangeFinished = { drag?.let { v -> scope.launch { list.scrollToItem(v.toInt()) } }; drag = null },
                        modifier = Modifier.weight(1f))
                    else Spacer(Modifier.weight(1f))
                    IconButton(onClick = { vm.addUris(listOf(uri), copy = true); vm.notify(com.printrev.app.ui.UiMessage("tr_queued", null)) }) {
                        Icon(Icons.Outlined.Print, stringResource(R.string.rd_print))
                    }
                }
            }
        }
    }

    when (sheet) {
        "sections" -> SectionsSheet(vm, d, page, onDismiss = { sheet = null }) { p -> scope.launch { list.scrollToItem(p) }; sheet = null }
        "look" -> ModalBottomSheet(onDismissRequest = { sheet = null }) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.rd_look), style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    modes.forEachIndexed { i, m -> FilterChip(selected = mode == i, onClick = { mode = i; store.mode = i }, label = { Text(stringResource(m)) }) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.rd_own_brightness), Modifier.weight(1f))
                    Switch(bright >= 0f, { on -> bright = if (on) 0.5f else -1f; store.brightness = bright })
                }
                if (bright >= 0f) Slider(bright, { bright = it.coerceIn(0.02f, 1f) }, onValueChangeFinished = { store.brightness = bright }, valueRange = 0.02f..1f)
                Note(stringResource(R.string.rd_look_note))
            }
        }
        "goto" -> GoToDialog(d.pageCount, onDismiss = { sheet = null }) { p -> scope.launch { list.scrollToItem(p) }; sheet = null }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SectionsSheet(vm: AppViewModel, d: ReaderDoc, current: Int, onDismiss: () -> Unit, go: (Int) -> Unit) {
    val ctx = LocalContext.current
    val sections by produceState<List<Section>?>(null, d) { value = withContext(Dispatchers.IO) { d.sections() } }
    var saveRange by remember { mutableStateOf<IntRange?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { out ->
        val r = saveRange
        if (out != null && r != null) vm.runFileTool({
            ctx.contentResolver.openOutputStream(out)?.use { PdfTools.organize(ctx, d.uri, r.map { PageOp(it) }, it) }
            "files_organized"
        })
    }
    fun saveAs(r: IntRange, title: String) { saveRange = r; save.launch("${d.name.substringBeforeLast('.')} - $title.pdf") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
            Text(stringResource(R.string.rd_sections), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
            val list = sections
            when {
                list == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                list.isEmpty() -> {
                    // No bookmarks in the file: offer even chunks so long files are still easy to split.
                    Note(stringResource(R.string.rd_no_sections))
                    val step = when { d.pageCount > 200 -> 50; d.pageCount > 60 -> 20; else -> 10 }
                    for (a in 0 until d.pageCount step step) {
                        val r = a..minOf(d.pageCount - 1, a + step - 1)
                        SectionRow(stringResource(R.string.rd_pages_range, r.first + 1, r.last + 1), r, current in r, 0, { go(r.first) }) { saveAs(r, "${r.first + 1}-${r.last + 1}") }
                    }
                }
                else -> list.forEachIndexed { i, s ->
                    val end = (list.drop(i + 1).firstOrNull { it.level <= s.level }?.page ?: d.pageCount) - 1
                    val r = s.page..maxOf(s.page, end)
                    SectionRow(s.title, r, current in r, s.level, { go(s.page) }) { saveAs(r, s.title.take(40)) }
                }
            }
        }
    }
}

@Composable
private fun SectionRow(title: String, r: IntRange, here: Boolean, level: Int, onOpen: () -> Unit, onSave: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
        .background(if (here) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
        .clickable(onClick = onOpen).padding(start = (12 + level * 14).dp, end = 0.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = if (level == 0) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.rd_pages_range, r.first + 1, r.last + 1), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onSave) { Icon(Icons.Outlined.SaveAlt, stringResource(R.string.rd_save_section)) }
    }
}

@Composable
private fun GoToDialog(pages: Int, onDismiss: () -> Unit, go: (Int) -> Unit) {
    var text by remember { mutableStateOf("") }
    val n = text.map { c -> if (c in '٠'..'٩') '0' + (c - '٠') else c }.joinToString("").toIntOrNull()
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rd_goto)) },
        text = { OutlinedTextField(text, { text = it.take(5) }, singleLine = true, label = { Text("1 – $pages") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)) },
        confirmButton = { Button(onClick = { go((n ?: 1).coerceIn(1, pages) - 1) }, enabled = n != null) { Text(stringResource(R.string.rd_go)) } },
        dismissButton = { OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}
