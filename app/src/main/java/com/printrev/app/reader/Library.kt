package com.printrev.app.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.PlaylistAddCheck
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.printrev.app.R
import com.printrev.app.files.PdfTools
import com.printrev.app.ui.AppViewModel
import com.printrev.app.ui.Note
import com.printrev.app.ui.Quill
import com.printrev.app.ui.UiMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

/** What the shelf dialog is about to do once a name is given. */
private sealed interface Naming {
    data class NewShelf(val thenMove: Set<String>) : Naming
    data class RenameShelf(val old: String) : Naming
    data class RenameFile(val doc: RecentDoc) : Naming
}

/**
 * The reader's own library: every file added to it, on shelves the user makes. Each file has a menu
 * (move, rename, print, translate, remove); a long press selects several files to move or remove at once.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Library(vm: AppViewModel, onClose: () -> Unit, open: (Uri) -> Unit, openTranslate: (Uri) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { ReaderStore(ctx) }
    var docs by remember { mutableStateOf(store.recent()) }
    var shelves by remember { mutableStateOf(store.shelves()) }
    fun reload() { docs = store.recent(); shelves = store.shelves() }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { store.tidy() } }

    /** The shelf shown: null = every file, "" = files on no shelf. */
    var shelf by rememberSaveable { mutableStateOf<String?>(null) }
    if (!shelf.isNullOrEmpty() && shelf !in shelves) shelf = null
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var moving by remember { mutableStateOf<Set<String>?>(null) }
    var naming by remember { mutableStateOf<Naming?>(null) }
    var removed by remember { mutableStateOf<List<RecentDoc>>(emptyList()) }
    var removingShelf by remember { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf<String?>(null) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val target = shelf.orEmpty()
        scope.launch {
            val added = withContext(Dispatchers.IO) { uris.mapNotNull { runCatching { store.add(it, target) }.getOrNull() } }
            reload()
            if (added.size < uris.size) vm.notify(UiMessage("err_pdf_cannot_open", null))
            // One file on its own is opened to read; several are only added.
            if (uris.size == 1 && added.size == 1 && target.isEmpty()) open(Uri.parse(added[0].uri))
        }
    }

    fun remove(uris: Set<String>) { removed = store.forget(uris); selected = emptySet(); reload() }
    fun moveTo(uris: Set<String>, to: String) { store.move(uris, to); moving = null; selected = emptySet(); reload() }

    LaunchedEffect(removed) { if (removed.isNotEmpty()) { delay(7000); removed = emptyList() } }
    BackHandler {
        when {
            selected.isNotEmpty() -> selected = emptySet()
            query != null -> query = null
            shelf != null -> shelf = null
            else -> onClose()
        }
    }

    val q = query?.trim().orEmpty()
    val shown = docs.filter { d ->
        (shelf == null || d.shelf == shelf) && (q.isEmpty() || d.name.contains(q, ignoreCase = true) || d.shelf.contains(q, ignoreCase = true))
    }

    Scaffold(
        topBar = {
            if (selected.isNotEmpty()) TopAppBar(
                title = { Text(stringResource(R.string.lib_selected, selected.size)) },
                navigationIcon = { IconButton(onClick = { selected = emptySet() }) { Icon(Icons.Outlined.Close, stringResource(R.string.cancel)) } },
                actions = { TextButton(onClick = { selected = shown.map { it.uri }.toSet() }) { Text(stringResource(R.string.lib_select_all)) } },
            ) else TopAppBar(
                title = {
                    if (query == null) Text(stringResource(R.string.rd_title))
                    else OutlinedTextField(query.orEmpty(), { query = it }, singleLine = true, placeholder = { Text(stringResource(R.string.lib_search)) }, modifier = Modifier.fillMaxWidth().padding(end = 8.dp))
                },
                navigationIcon = { IconButton(onClick = { if (query != null) query = null else onClose() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
                actions = {
                    if (query == null && docs.size > 3) IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Search, stringResource(R.string.lib_search)) }
                    if (query == null && shown.isNotEmpty()) IconButton(onClick = { selected = setOf(shown.first().uri) }) {
                        Icon(Icons.AutoMirrored.Outlined.PlaylistAddCheck, stringResource(R.string.lib_select))
                    }
                },
            )
        },
        floatingActionButton = {
            if (selected.isEmpty()) ExtendedFloatingActionButton(
                onClick = { pick.launch(arrayOf("application/pdf")) },
                icon = { Icon(Icons.Outlined.Add, null) },
                text = { Text(stringResource(if (shelf.isNullOrEmpty()) R.string.lib_add else R.string.lib_add_here)) },
            )
        },
        bottomBar = {
            Column {
                AnimatedVisibility(removed.isNotEmpty()) {
                    Surface(color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface) {
                        Row(Modifier.fillMaxWidth().then(if (selected.isEmpty()) Modifier.navigationBarsPadding() else Modifier).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(pluralStringResource(R.plurals.lib_removed, removed.size.coerceAtLeast(1), removed.size), Modifier.weight(1f).padding(vertical = 14.dp))
                            TextButton(onClick = { store.restore(removed); removed = emptyList(); reload() }) {
                                Text(stringResource(R.string.undo), color = MaterialTheme.colorScheme.inversePrimary)
                            }
                        }
                    }
                }
                if (selected.isNotEmpty()) Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { moving = selected }, modifier = Modifier.weight(1f).height(52.dp)) {
                            Icon(Icons.AutoMirrored.Outlined.DriveFileMove, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.lib_move), maxLines = 1)
                        }
                        OutlinedButton(onClick = { remove(selected) }, modifier = Modifier.weight(1f).height(52.dp)) {
                            Icon(Icons.Outlined.Delete, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.error); Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.lib_remove), maxLines = 1, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "shelves") {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(shelf == null, { shelf = null }, { Text(stringResource(R.string.rd_shelf_all) + " · ${docs.size}") })
                    shelves.forEach { sh -> FilterChip(shelf == sh, { shelf = if (shelf == sh) null else sh }, { Text("$sh · ${docs.count { it.shelf == sh }}") }) }
                    val loose = docs.count { it.shelf.isEmpty() }
                    if (shelves.isNotEmpty() && loose > 0) FilterChip(shelf == "", { shelf = if (shelf == "") null else "" }, { Text(stringResource(R.string.rd_shelf_none) + " · $loose") })
                    FilterChip(false, { naming = Naming.NewShelf(emptySet()) }, { Text(stringResource(R.string.rd_shelf_new)) },
                        leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, null, Modifier.size(18.dp)) })
                }
            }
            val here = shelf
            if (!here.isNullOrEmpty()) item(key = "shelf-actions") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { naming = Naming.RenameShelf(here) }) { Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.lib_rename_shelf)) }
                    TextButton(onClick = { removingShelf = here }) {
                        Icon(Icons.Outlined.Delete, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error); Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.lib_delete_shelf), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (shown.isEmpty()) item(key = "empty") {
                if (docs.isEmpty()) Row(Modifier.padding(top = 12.dp)) {
                    Quill(Modifier.padding(top = 6.dp, start = 4.dp).size(18.dp))
                    Note(stringResource(R.string.rd_intro), Modifier.weight(1f))
                } else Note(stringResource(if (q.isNotEmpty()) R.string.lib_nothing_found else R.string.rd_shelf_empty))
            }
            items(shown, key = { it.uri }) { d ->
                BookRow(d, store, showShelf = shelf == null, picking = selected.isNotEmpty(), selected = d.uri in selected,
                    suggested = if (d.shelf.isEmpty()) store.suggest(d) else null,
                    onOpen = { open(Uri.parse(d.uri)) },
                    onToggle = { selected = if (d.uri in selected) selected - d.uri else selected + d.uri },
                    onMove = { moving = setOf(d.uri) }, onMoveTo = { moveTo(setOf(d.uri), it) },
                    onRename = { naming = Naming.RenameFile(d) },
                    onPrint = { vm.addUris(listOf(Uri.parse(d.uri)), copy = true); vm.notify(UiMessage("tr_queued", null)) },
                    onTranslate = { openTranslate(Uri.parse(d.uri)) },
                    onRemove = { remove(setOf(d.uri)) },
                    modifier = Modifier.animateItem())
            }
        }
    }

    moving?.let { uris ->
        ShelfSheet(shelves, current = docs.filter { it.uri in uris }.map { it.shelf }.distinct().singleOrNull(), count = uris.size,
            onDismiss = { moving = null }, onNew = { moving = null; naming = Naming.NewShelf(uris) }) { moveTo(uris, it) }
    }
    naming?.let { n ->
        NameDialog(n, taken = shelves, onDismiss = { naming = null }) { name ->
            when (n) {
                is Naming.NewShelf -> { store.addShelf(name); if (n.thenMove.isNotEmpty()) moveTo(n.thenMove, name) else shelf = name }
                is Naming.RenameShelf -> { store.renameShelf(n.old, name); shelf = name }
                is Naming.RenameFile -> store.rename(n.doc.uri, name)
            }
            naming = null; reload()
        }
    }
    removingShelf?.let { sh ->
        AlertDialog(onDismissRequest = { removingShelf = null },
            title = { Text(stringResource(R.string.lib_delete_shelf_title, sh)) },
            text = { Text(stringResource(R.string.lib_delete_shelf_sub)) },
            confirmButton = { TextButton({ store.removeShelf(sh); shelf = null; removingShelf = null; reload() }) { Text(stringResource(R.string.lib_delete_shelf), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ removingShelf = null }) { Text(stringResource(R.string.cancel)) } })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookRow(
    d: RecentDoc, store: ReaderStore, showShelf: Boolean, picking: Boolean, selected: Boolean, suggested: String?,
    onOpen: () -> Unit, onToggle: () -> Unit, onMove: () -> Unit, onMoveTo: (String) -> Unit, onRename: () -> Unit,
    onPrint: () -> Unit, onTranslate: () -> Unit, onRemove: () -> Unit, modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val cover by produceState<Bitmap?>(null, d.uri) { value = store.cover(d) }
    Surface(shape = MaterialTheme.shapes.large, color = if (selected) scheme.secondaryContainer else scheme.surfaceContainerLow, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.combinedClickable(onClick = if (picking) onToggle else onOpen, onLongClick = onToggle).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp, 70.dp).clip(MaterialTheme.shapes.small).background(scheme.surfaceContainerHighest).border(1.dp, scheme.outlineVariant, MaterialTheme.shapes.small), contentAlignment = Alignment.Center) {
                cover?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().background(Color.White), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter) }
                    ?: Icon(Icons.AutoMirrored.Outlined.MenuBook, null, tint = scheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(d.name.removeSuffix(".pdf"), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                val place = if (d.pages > 0) stringResource(R.string.rd_stopped_at, d.page + 1, d.pages) else null
                Text(listOfNotNull(if (showShelf) d.shelf.ifEmpty { null } else null, place).joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                if (d.pages > 1) LinearProgressIndicator({ (d.page + 1f) / d.pages }, Modifier.fillMaxWidth().height(3.dp).clip(MaterialTheme.shapes.small), drawStopIndicator = {})
                // A file not on a shelf yet gets a one-tap suggestion when its name matches one.
                if (suggested != null && !picking) TextButton({ onMoveTo(suggested) }, contentPadding = PaddingValues(horizontal = 6.dp), modifier = Modifier.height(30.dp)) {
                    Text(stringResource(R.string.rd_shelf_suggest, suggested), maxLines = 1, style = MaterialTheme.typography.labelMedium)
                }
            }
            if (picking) IconButton(onClick = onToggle) {
                Icon(if (selected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked, stringResource(R.string.lib_select), tint = if (selected) scheme.primary else scheme.onSurfaceVariant)
            } else Box {
                var menu by remember { mutableStateOf(false) }
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.lib_options)) }
                DropdownMenu(menu, { menu = false }) {
                    @Composable
                    fun entry(label: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color = scheme.onSurfaceVariant, run: () -> Unit) =
                        DropdownMenuItem({ Text(stringResource(label), color = if (tint == scheme.error) tint else Color.Unspecified) }, { menu = false; run() }, leadingIcon = { Icon(icon, null, tint = tint) })
                    entry(R.string.lib_move, Icons.AutoMirrored.Outlined.DriveFileMove, run = onMove)
                    entry(R.string.lib_rename, Icons.Outlined.Edit, run = onRename)
                    entry(R.string.rd_print, Icons.Outlined.Print, run = onPrint)
                    entry(R.string.tr_title, Icons.Outlined.Translate, run = onTranslate)
                    entry(R.string.lib_select, Icons.AutoMirrored.Outlined.PlaylistAddCheck, run = onToggle)
                    HorizontalDivider()
                    entry(R.string.lib_remove, Icons.Outlined.Delete, scheme.error, onRemove)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShelfSheet(shelves: List<String>, current: String?, count: Int, onDismiss: () -> Unit, onNew: () -> Unit, onPick: (String) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
            Text(pluralStringResource(R.plurals.lib_move_title, count, count), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            val colors = ListItemDefaults.colors(containerColor = Color.Transparent)
            @Composable
            fun row(label: String, on: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector, run: () -> Unit) =
                Surface(onClick = run, color = Color.Transparent) {
                    ListItem({ Text(label) }, leadingContent = { Icon(icon, null) }, trailingContent = { if (on) Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary) }, colors = colors)
                }
            row(stringResource(R.string.rd_shelf_new), false, Icons.Outlined.CreateNewFolder, onNew)
            shelves.forEach { sh -> row(sh, current == sh, Icons.AutoMirrored.Outlined.MenuBook) { onPick(sh) } }
            if (current != "") row(stringResource(R.string.lib_off_shelf), false, Icons.Outlined.Close) { onPick("") }
        }
    }
}

@Composable
private fun NameDialog(n: Naming, taken: List<String>, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by remember(n) { mutableStateOf(when (n) { is Naming.NewShelf -> ""; is Naming.RenameShelf -> n.old; is Naming.RenameFile -> n.doc.name.removeSuffix(".pdf") }) }
    val clean = name.trim().take(if (n is Naming.RenameFile) 120 else ReaderStore.SHELF_NAME)
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(when (n) { is Naming.NewShelf -> R.string.rd_shelf_new; is Naming.RenameShelf -> R.string.lib_rename_shelf; is Naming.RenameFile -> R.string.lib_rename })) },
        text = { OutlinedTextField(name, { name = it }, singleLine = true, placeholder = { if (n is Naming.NewShelf) Text(stringResource(R.string.rd_shelf_hint)) }) },
        confirmButton = { TextButton({ onDone(clean) }, enabled = clean.isNotEmpty() && !(n is Naming.RenameShelf && clean != n.old && clean in taken)) { Text(stringResource(android.R.string.ok)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } })
}

/** Small pictures of first pages, kept in the cache folder so the library scrolls smoothly. */
internal object Covers {
    private val turns = Semaphore(2)
    private val memory = android.util.LruCache<String, Bitmap>(60)

    suspend fun of(ctx: Context, uri: String): Bitmap? {
        memory.get(uri)?.let { return it }
        return withContext(Dispatchers.IO) {
            turns.withPermit {
                val f = File(File(ctx.cacheDir, "covers").apply { mkdirs() }, "${uri.hashCode().toUInt()}_${uri.length}.jpg")
                val bmp = (if (f.isFile) BitmapFactory.decodeFile(f.path) else null)
                    ?: PdfTools.thumbnail(ctx, Uri.parse(uri), 0, 180)?.also { b -> runCatching { f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) } } }
                bmp?.also { memory.put(uri, it) }
            }
        }
    }
}
