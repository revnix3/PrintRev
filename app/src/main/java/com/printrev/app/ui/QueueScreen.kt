package com.printrev.app.ui

import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.TaskAlt
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material3.FilterChip
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.printrev.app.R
import com.printrev.core.model.DuplexMode
import com.printrev.core.model.JobStatus
import com.printrev.core.model.PrinterIssue
import com.printrev.core.model.QueueItem
import com.printrev.core.model.SourceKind

@Composable
fun QueueScreen(
    vm: AppViewModel,
    modifier: Modifier,
    openSettings: (String?) -> Unit,
    openDuplex: () -> Unit,
    openScan: () -> Unit,
    openEditor: (String) -> Unit = {},
    openPrinters: () -> Unit = {},
) {
    val queue by vm.queue.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var passwordFor by remember { mutableStateOf<QueueItem?>(null) }
    var noteDialog by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.addUris(uris, copy = false)
    }
    val printer = settings.printers.firstOrNull { it.id == (queue.printerId ?: settings.defaultPrinterId) }

    val waitingIds = queue.items.filter { it.status == JobStatus.WAITING }.map { it.id }
    val jobRow: @Composable (QueueItem) -> Unit = { item ->
        // Order only matters between waiting jobs, so arrows show only where a move is possible.
        val pos = waitingIds.indexOf(item.id)
        QueueRow(
            item, queue.batchSettings.let { item.settings ?: it }.duplex != DuplexMode.OFF,
            onUp = if (pos > 0) ({ vm.move(item.id, -1) }) else null,
            onDown = if (pos >= 0 && pos < waitingIds.size - 1) ({ vm.move(item.id, 1) }) else null,
            onSettings = { openSettings(item.id) }, onEdit = { openEditor(item.id) }, onRemove = { vm.remove(item.id) },
            onCancel = { vm.cancelItem(item.id) }, onRetry = { vm.retry(item.id) },
            onResume = { fromStart -> vm.resume(item.id, fromStart) },
            onPassword = { passwordFor = item }, onDuplex = { vm.startDuplex(listOf(item)); openDuplex() },
        )
    }

    Box(modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 112.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                var menu by remember { mutableStateOf(false) }
                TabHeader(stringResource(R.string.queue_title), edge = 4.dp) {
                    IconButton(onClick = { openSettings(null) }) { Icon(Icons.Filled.Tune, stringResource(R.string.batch_settings)) }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more_options)) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.clear_finished)) }, onClick = { menu = false; vm.clearFinished() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.print_with_android)) }, onClick = {
                                menu = false; vm.systemPrint(queue.items.filter { it.status == JobStatus.WAITING })
                            })
                        }
                    }
                }
            }
            item {
                val waitingCount = queue.items.count { it.status == JobStatus.WAITING }
                PrinterHero(
                    printer = printer,
                    waiting = waitingCount,
                    onOpenPrinters = openPrinters,
                    onAdd = { picker.launch(arrayOf("application/pdf", "image/*", "text/plain", "text/html")) },
                    onScan = openScan,
                    onNote = { noteDialog = true },
                    inkLeft = rememberInkLeft(vm, printer),
                )
            }
            if (queue.items.any { it.status == JobStatus.WAITING } && settings.presets.isNotEmpty()) {
                item {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        settings.presets.forEach { preset ->
                            val active = queue.batchSettings == preset.settings
                            FilterChip(
                                selected = active,
                                onClick = { vm.setBatchSettings(preset.settings) },
                                label = { Text(presetName(preset)) },
                            )
                        }
                    }
                }
            }
            progress?.let { p ->
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), shape = MaterialTheme.shapes.large) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(R.string.printing_now, p.itemName), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (p.sidesTotal > 0) LinearProgressIndicator(progress = { p.sidesSent.toFloat() / p.sidesTotal }, modifier = Modifier.fillMaxWidth())
                            else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(stringResource(R.string.sides_progress, p.sidesSent, p.sidesTotal), style = MaterialTheme.typography.bodySmall)
                            p.issues.forEach { issue ->
                                Text(ctx.issueText(issue), color = if (PrinterIssue.isBlocking(issue)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        }
                    }
                }
            }
            if (queue.items.isEmpty()) {
                item {
                    EmptyState(Icons.Outlined.Description, stringResource(R.string.queue_empty), stringResource(R.string.queue_empty_hint))
                }
            }
            val finished = setOf(JobStatus.DONE, JobStatus.CANCELLED)
            val active = queue.items.filter { it.status !in finished }
            val completed = queue.items.filter { it.status in finished }
            items(active, key = { it.id }) { item ->
                Box(Modifier.animateItem()) { jobRow(item) }
            }
            if (completed.isNotEmpty()) {
                item(key = "completed_header") {
                    CompletedHeader(completed.size, expanded = !settings.completedCollapsed, modifier = Modifier.animateItem(),
                        onToggle = { vm.updateAppSettings { it.copy(completedCollapsed = !it.completedCollapsed) } },
                        onClear = { vm.clearFinished() })
                }
                if (!settings.completedCollapsed) items(completed, key = { it.id }) { item ->
                    Box(Modifier.animateItem()) { jobRow(item) }
                }
            }
        }
        // The main action lives at the bottom, in thumb reach: print what is waiting, or pause what is printing.
        val waiting = waitingIds.size
        androidx.compose.animation.AnimatedVisibility(
            visible = progress != null || waiting > 0,
            enter = androidx.compose.animation.slideInVertically { it } + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.slideOutVertically { it } + androidx.compose.animation.fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            androidx.compose.material3.Surface(
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.96f),
                shape = MaterialTheme.shapes.extraLarge,
                tonalElevation = 2.dp, shadowElevation = 6.dp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth(),
            ) {
                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (progress != null) {
                        // The progress card above already names the file; the bar only offers the action.
                        OutlinedButton(onClick = { vm.pause() }, modifier = Modifier.weight(1f).height(52.dp), shape = MaterialTheme.shapes.large,
                            contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                            Icon(Icons.Filled.Pause, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.pause))
                        }
                    } else {
                        if (queue.paused) AssistChip(onClick = { vm.startPrinting() }, label = { Text(stringResource(R.string.queue_paused)) })
                        Button(onClick = { vm.startPrinting() }, modifier = Modifier.weight(1f).height(52.dp),
                            shape = MaterialTheme.shapes.large, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                            Icon(Icons.Filled.Print, null); Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.print_n, waiting), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }
    }

    if (noteDialog) {
        QuickNoteDialog(
            onAdd = { title, body, checklist -> vm.addQuickNote(title, body, checklist) },
            onDismiss = { noteDialog = false },
        )
    }

    passwordFor?.let { item ->
        var pw by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { passwordFor = null },
            title = { Text(stringResource(R.string.pdf_password_title)) },
            text = {
                OutlinedTextField(pw, { pw = it }, label = { Text(stringResource(R.string.password)) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            },
            confirmButton = { TextButton(onClick = { vm.setPassword(item.id, pw); passwordFor = null }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton(onClick = { passwordFor = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun QueueRow(
    item: QueueItem, duplex: Boolean,
    onUp: (() -> Unit)?, onDown: (() -> Unit)?, onSettings: () -> Unit, onEdit: () -> Unit, onRemove: () -> Unit,
    onCancel: () -> Unit, onRetry: () -> Unit, onResume: (Boolean) -> Unit, onPassword: () -> Unit, onDuplex: () -> Unit,
) {
    val ctx = LocalContext.current
    val bad = item.status == JobStatus.FAILED || item.status == JobStatus.NEEDS_USER
    Card(shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val icon = when (item.kind) {
                    SourceKind.PDF -> Icons.Outlined.PictureAsPdf
                    SourceKind.IMAGE -> Icons.Outlined.Image
                    SourceKind.TEXT -> Icons.Outlined.Description
                    SourceKind.TEST_PAGE -> Icons.Outlined.Straighten
                }
                IconBadge(icon,
                    if (bad) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                    if (bad) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val pages = item.pageCount?.let { " · " + stringResource(R.string.doc_pages, it) } ?: ""
                    val custom = if (item.settings != null) " · " + stringResource(R.string.own_settings) else ""
                    val two = if (duplex) " · " + stringResource(R.string.two_sided_badge) else ""
                    Text("${statusText(item.status)}$pages$two$custom", style = MaterialTheme.typography.bodySmall,
                        color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    item.error?.let { Text(ctx.messageText("err_$it"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                }
                if (onUp != null || onDown != null) Column {
                    IconButton(onClick = { onUp?.invoke() }, enabled = onUp != null, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.move_up)) }
                    IconButton(onClick = { onDown?.invoke() }, enabled = onDown != null, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.move_down)) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                when (item.status) {
                    JobStatus.PRINTING, JobStatus.PREPARING -> TextButton(onClick = onCancel) { Icon(Icons.Filled.Close, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.cancel)) }
                    JobStatus.FAILED, JobStatus.CANCELLED, JobStatus.PAUSED -> TextButton(onClick = onRetry) { Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.retry)) }
                    JobStatus.NEEDS_USER -> when (item.error) {
                        "pdf_password" -> TextButton(onClick = onPassword) { Text(stringResource(R.string.enter_password)) }
                        "interrupted" -> {
                            TextButton(onClick = { onResume(false) }) { Text(stringResource(R.string.resume_from_checkpoint)) }
                            TextButton(onClick = { onResume(true) }) { Text(stringResource(R.string.resume_from_start)) }
                        }
                        "use_duplex_wizard" -> TextButton(onClick = onDuplex) { Text(stringResource(R.string.open_duplex_wizard)) }
                        else -> TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                    }
                    else -> {}
                }
                Spacer(Modifier.weight(1f))
                val editable = item.kind != SourceKind.TEST_PAGE && (item.status == JobStatus.WAITING || item.status == JobStatus.FAILED || item.status == JobStatus.CANCELLED)
                if (editable) TextButton(onClick = onEdit) { Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.ed_open)) }
                TextButton(onClick = onSettings) { Icon(Icons.Outlined.Tune, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.settings_short)) }
                if (item.status != JobStatus.PRINTING && item.status != JobStatus.PREPARING) {
                    IconButton(onClick = onRemove) { Icon(Icons.Outlined.Delete, stringResource(R.string.remove), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
}

@Composable
fun statusText(s: JobStatus): String = stringResource(when (s) {
    JobStatus.WAITING -> R.string.st_waiting
    JobStatus.PREPARING -> R.string.st_preparing
    JobStatus.PRINTING -> R.string.st_printing
    JobStatus.PAUSED -> R.string.st_paused
    JobStatus.NEEDS_USER -> R.string.st_needs_you
    JobStatus.DONE -> R.string.st_done
    JobStatus.FAILED -> R.string.st_failed
    JobStatus.CANCELLED -> R.string.st_cancelled
})

/** Top card of the queue: the printer at a glance (state and ink) and the three things people do most. */
@Composable
private fun PrinterHero(
    printer: com.printrev.core.model.SavedPrinter?,
    waiting: Int,
    onOpenPrinters: () -> Unit,
    onAdd: () -> Unit,
    onScan: () -> Unit,
    onNote: () -> Unit,
    inkLeft: com.printrev.core.ink.InkLeft? = null,
) {
    val caps = printer?.capabilities
    // One hue, darkening toward the corner: reads like a pool of ink rather than a rainbow.
    val brush = androidx.compose.ui.graphics.Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.primary, androidx.compose.ui.graphics.Color.Black, 0.38f)))
    Box(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(brush)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onOpenPrinters).padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(printer?.name ?: stringResource(R.string.hero_no_printer), style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val stateText = when {
                        printer == null -> stringResource(R.string.hero_tap_printer)
                        caps == null -> stringResource(R.string.printers_not_read)
                        else -> stringResource(when (caps.state) {
                            com.printrev.core.model.PrinterStateKind.IDLE -> R.string.state_idle
                            com.printrev.core.model.PrinterStateKind.PROCESSING -> R.string.state_processing
                            com.printrev.core.model.PrinterStateKind.STOPPED -> R.string.state_stopped
                            com.printrev.core.model.PrinterStateKind.UNKNOWN -> R.string.state_unknown
                        })
                    }
                    Text(stateText + if (waiting > 0) " · " + stringResource(R.string.hero_waiting_n, waiting) else "",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f), maxLines = 2)
                }
                // Ink at a glance: one small bar per tank, in its own colour.
                val inks = caps?.markers?.filter { (it.level ?: -1) >= 0 }.orEmpty().take(6)
                    .ifEmpty { inkLeft?.let { estimatedMarkers(it) }.orEmpty() }
                if (inks.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.Bottom, modifier = Modifier.height(40.dp)) {
                    inks.forEach { mk ->
                        val c = mk.color?.split('#')?.getOrNull(1)?.take(6)?.let { hex -> runCatching { Color(android.graphics.Color.parseColor("#$hex")) }.getOrNull() } ?: MaterialTheme.colorScheme.onPrimary
                        Box(Modifier.width(8.dp).fillMaxHeight().clip(CircleShape).background(MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.25f)), contentAlignment = Alignment.BottomCenter) {
                            Box(Modifier.fillMaxWidth().fillMaxHeight(((mk.level ?: 0).coerceIn(4, 100)) / 100f).clip(CircleShape).background(c))
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HeroAction(Icons.Filled.Add, stringResource(R.string.add_files), Modifier.weight(1f), onAdd)
                HeroAction(Icons.Outlined.DocumentScanner, stringResource(R.string.tab_scan), Modifier.weight(1f), onScan)
                HeroAction(Icons.Outlined.EditNote, stringResource(R.string.qnote_button), Modifier.weight(1f), onNote)
            }
        }
    }
}

@Composable
private fun HeroAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    androidx.compose.material3.Surface(onClick = onClick, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.14f), modifier = modifier.height(60.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(22.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Folding header for finished jobs: they move here on their own when they complete. */
@Composable
private fun CompletedHeader(count: Int, expanded: Boolean, modifier: Modifier, onToggle: () -> Unit, onClear: () -> Unit) {
    val turn by androidx.compose.animation.core.animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")
    Surface(onClick = onToggle, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.TaskAlt, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.queue_completed, count), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onClear) { Text(stringResource(R.string.clear_finished_short)) }
            Icon(Icons.Filled.ExpandMore, stringResource(if (expanded) R.string.collapse else R.string.expand),
                modifier = Modifier.padding(12.dp).size(24.dp).graphicsLayer { rotationZ = turn })
        }
    }
}
