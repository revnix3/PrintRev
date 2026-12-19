package com.printrev.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.Scanner
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.printrev.app.R
import com.printrev.app.scan.ScanImages
import com.printrev.app.scan.ScanViewModel
import com.printrev.app.scan.ScanWork
import com.printrev.app.scan.ScannerState
import com.printrev.core.model.ColorMode
import com.printrev.core.model.DuplexMode
import com.printrev.core.model.PaperSizes
import com.printrev.core.model.PrintQuality
import com.printrev.core.model.PrintSettings
import com.printrev.core.model.ScanArea
import com.printrev.core.model.ScanColor
import com.printrev.core.model.ScanPage
import com.printrev.core.model.ScanProtocol
import com.printrev.core.model.ScaleMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanScreen(app: AppViewModel, vm: ScanViewModel, modifier: Modifier, openDuplex: () -> Unit, openPrinters: () -> Unit, autoCamera: Boolean = false, onAutoCameraDone: () -> Unit = {}) {
    val ctx = LocalContext.current
    val stack by vm.stack.collectAsStateWithLifecycle()
    val checking by vm.checking.collectAsStateWithLifecycle()
    val work by vm.work.collectAsStateWithLifecycle()
    val appSettings by app.settings.collectAsStateWithLifecycle()
    val queue by app.queue.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val state = remember(appSettings, queue.printerId, checking) { vm.state(checking) }
    var printSheet by remember { mutableStateOf(false) }
    var copyDialog by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<ScanPage?>(null) }
    var pendingCamera by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(queue.printerId, appSettings.printers.size) { vm.detect() }
    LaunchedEffect(msg) { msg?.let { app.notify(it); vm.consumeMessage() } }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = pendingCamera
        // Camera photos go through the corner check (page found, straightened and cleaned) before joining the stack.
        if (ok && u != null) vm.startDocCapture(Uri.parse(u))
        pendingCamera = null
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris -> vm.importImages(uris, "gallery") }
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri -> uri?.let { vm.exportPdf(it) } }

    fun openCamera() {
        val dir = File(ctx.cacheDir, "camera").apply { mkdirs() }
        val f = File(dir, "photo_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        pendingCamera = uri.toString()
        try { camera.launch(uri) } catch (_: Exception) { pendingCamera = null; app.notify(UiMessage("err_no_camera")) }
    }
    // Opened from the quick-settings tile or the widget: go straight to the camera.
    LaunchedEffect(autoCamera) { if (autoCamera) { openCamera(); onAutoCameraDone() } }
    val capture by vm.capture.collectAsStateWithLifecycle()
    capture?.let { cap ->
        DocCropDialog(
            cap,
            onFilter = { vm.setCaptureFilter(it) },
            onKeep = { vm.finishDocCapture(it) },
            onRetake = { vm.cancelDocCapture(); openCamera() },
            onCancel = { vm.cancelDocCapture() },
        )
    }

    fun share() = vm.pdfForSharing { uri ->
        val send = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, ctx.getString(R.string.scan_share)))
    }

    val ready = state as? ScannerState.Ready
    val busy = work != null

    Box(modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = if (stack.pages.isEmpty()) 24.dp else 112.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                TabHeader(stringResource(R.string.scan_title), when (state) {
                    is ScannerState.Ready -> state.info.name ?: state.printer.name
                    is ScannerState.NotFound -> state.printer.name
                    else -> null
                }, edge = 4.dp) {
                    IconButton(onClick = { vm.detect(force = true) }, enabled = !checking && vm.printer() != null) {
                        Icon(Icons.Filled.Refresh, stringResource(R.string.scan_detect_again))
                    }
                }
            }
            item { ScannerStatus(state, onRetry = { vm.detect(force = true) }, onOpenPrinters = openPrinters) }
            item {
                ScanHero(
                    stack.pages.size, stack.twoSidedOriginal, work, enabled = ready != null && !busy,
                    onScan = { vm.scan() }, onCamera = { openCamera() },
                    onGallery = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    onCopy = { copyDialog = true }, copyEnabled = ready != null && !busy, sideEnabled = !busy,
                )
            }
            item {
                ScanOptions(stack.settings.color, stack.settings.dpi, stack.settings.area, stack.twoSidedOriginal, ready,
                    onColor = { c -> vm.updateSettings { it.copy(color = c) } },
                    onDpi = { d -> vm.updateSettings { it.copy(dpi = d) } },
                    onArea = { a -> vm.updateSettings { it.copy(area = a) } },
                    onTwoSided = { vm.setTwoSided(it) })
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    Box(Modifier.weight(1f)) { SectionTitle(stringResource(R.string.scan_pages_n, stack.pages.size)) }
                    if (stack.pages.isNotEmpty()) TextButton(onClick = { confirmClear = true }, modifier = Modifier.padding(top = 12.dp)) { Text(stringResource(R.string.scan_clear)) }
                }
            }
            if (stack.pages.isEmpty()) item { Note(stringResource(R.string.scan_pages_empty)) }
            if (stack.pages.isNotEmpty()) item(key = "filters") {
                // Filters apply to every page and to the next scans; the scanned files stay untouched underneath.
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.printrev.core.scan.DocFilter.entries.forEach { f ->
                        androidx.compose.material3.FilterChip(selected = stack.filter == f, onClick = { vm.setFilter(f) },
                            label = { Text(filterLabel(f)) })
                    }
                }
            }
            items(stack.pages.chunked(3), key = { row -> row.first().id }) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { p ->
                        val index = stack.pages.indexOf(p)
                        PageTile(p, index + 1, index > 0, index < stack.pages.size - 1, Modifier.weight(1f),
                            onOpen = { preview = p }, onRotate = { vm.rotate(p.id) }, onEarlier = { vm.move(p.id, -1) },
                            onLater = { vm.move(p.id, 1) }, onDelete = { vm.remove(p.id) })
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }

        AnimatedVisibility(
            visible = stack.pages.isNotEmpty(), modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut(),
        ) {
            ActionBar(busy, onPrint = { printSheet = true }, onSavePdf = { savePdf.launch(vm.defaultFileName()) }, onShare = { share() },
                onSaveImages = { vm.saveImagesToGallery() })
        }
    }

    if (printSheet) {
        PrintScanSheet(stack.pages.size, stack.twoSidedOriginal, onDismiss = { printSheet = false }) { settings ->
            printSheet = false
            if (app.currentPrinter() == null) { app.notify(UiMessage("err_no_printer")); return@PrintScanSheet }
            vm.pdfForPrinting { file, n ->
                val name = ctx.getString(R.string.scan_job_name, n)
                if (app.enqueueDocument(file, name, n, settings)) openDuplex()
            }
        }
    }
    if (copyDialog) {
        QuickCopyDialog(onDismiss = { copyDialog = false }) { copies, color ->
            copyDialog = false
            if (app.currentPrinter() == null) { app.notify(UiMessage("err_no_printer")); return@QuickCopyDialog }
            vm.quickCopy { file ->
                app.enqueueDocument(file, ctx.getString(R.string.copy_job_name), 1,
                    PrintSettings(copies = copies, colorMode = if (color) ColorMode.COLOR else ColorMode.MONOCHROME, scaleMode = ScaleMode.ACTUAL_SIZE))
            }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.scan_clear_q)) },
            text = { Text(stringResource(R.string.scan_clear_body, stack.pages.size)) },
            confirmButton = { TextButton(onClick = { confirmClear = false; vm.clear() }) { Text(stringResource(R.string.scan_clear)) } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    preview?.let { p -> PagePreview(p, stack.pages.indexOfFirst { it.id == p.id } + 1) { preview = null } }
}

// ------------------------------------------------------------------ pieces

@Composable
private fun ScannerStatus(state: ScannerState, onRetry: () -> Unit, onOpenPrinters: () -> Unit) {
    when (state) {
        ScannerState.NoPrinter -> InfoCard(Icons.Outlined.Print, stringResource(R.string.scan_no_printer), stringResource(R.string.scan_no_printer_sub),
            MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer) {
            Button(onClick = onOpenPrinters, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.onSecondaryContainer, contentColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Text(stringResource(R.string.scan_go_printers))
            }
        }
        ScannerState.Checking -> Group {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 10.dp)) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(stringResource(R.string.scan_checking), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.scan_checking_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        is ScannerState.NotFound -> InfoCard(Icons.Outlined.Scanner, stringResource(R.string.scan_not_found), stringResource(R.string.scan_not_found_sub),
            MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer) {
            Button(onClick = onRetry, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.onErrorContainer, contentColor = MaterialTheme.colorScheme.errorContainer)) {
                Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.retry))
            }
        }
        is ScannerState.Ready -> Group {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                IconBadge(Icons.Outlined.Scanner, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.scan_ready), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.scan_ready_sub, state.info.maxWidthMm.toInt(), state.info.maxHeightMm.toInt()),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                    Text(if (state.info.protocol == ScanProtocol.ESCL) "eSCL" else "WSD", style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun InfoCard(icon: ImageVector, title: String, body: String, container: androidx.compose.ui.graphics.Color, content: androidx.compose.ui.graphics.Color, action: @Composable () -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = container, contentColor = content, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null)
                Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleSmall)
            }
            Text(body, style = MaterialTheme.typography.bodyMedium)
            action()
        }
    }
}

/** The main card: what to put on the glass next, the big scan button, and the other ways to add pages. */
@Composable
private fun ScanHero(
    count: Int, twoSided: Boolean, work: ScanWork?, enabled: Boolean,
    onScan: () -> Unit, onCamera: () -> Unit, onGallery: () -> Unit, onCopy: () -> Unit, copyEnabled: Boolean, sideEnabled: Boolean,
) {
    val sheet = count / 2 + 1
    val back = twoSided && count % 2 == 1
    val title = when {
        !twoSided -> stringResource(R.string.scan_place_page, count + 1)
        back -> stringResource(R.string.scan_place_back, sheet)
        else -> stringResource(R.string.scan_place_front, sheet)
    }
    val hint = if (back) stringResource(R.string.scan_hint_back) else stringResource(R.string.scan_hint_front)
    // Paper-toned card with a faint wash of the accent, no second hue.
    val brush = Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f), MaterialTheme.colorScheme.surfaceContainerLow))
    Box(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(brush)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                    Icon(if (back) Icons.Outlined.Flip else Icons.Outlined.DocumentScanner, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(28.dp))
                }
                Spacer(Modifier.width(14.dp))
                AnimatedContent(title to hint, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "scan-step") { (t, h) ->
                    Column {
                        Text(t, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text(h, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                    }
                }
            }
            if (work == ScanWork.SCANNING || work == ScanWork.COPYING) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape))
                    Text(stringResource(if (work == ScanWork.COPYING) R.string.work_copying else R.string.work_scanning),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            } else {
                Button(onClick = onScan, enabled = enabled, modifier = Modifier.fillMaxWidth().height(56.dp), shape = MaterialTheme.shapes.large,
                    contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                    Icon(Icons.Outlined.DocumentScanner, null); Spacer(Modifier.width(10.dp))
                    Text(stringResource(if (count == 0) R.string.scan_now else R.string.scan_next), style = MaterialTheme.typography.titleMedium)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                HeroChip(Icons.Outlined.PhotoCamera, stringResource(R.string.scan_camera), sideEnabled, Modifier.weight(1f), onCamera)
                HeroChip(Icons.Outlined.Collections, stringResource(R.string.scan_gallery), sideEnabled, Modifier.weight(1f), onGallery)
                HeroChip(Icons.Outlined.ContentCopy, stringResource(R.string.scan_copy), copyEnabled, Modifier.weight(1f), onCopy)
            }
        }
    }
}

@Composable
private fun HeroChip(icon: ImageVector, label: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f), modifier = modifier.height(64.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center, modifier = Modifier.padding(4.dp)) {
            Icon(icon, null, tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, modifier = Modifier.size(22.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScanOptions(
    color: ScanColor, dpi: Int, area: ScanArea, twoSided: Boolean, ready: ScannerState.Ready?,
    onColor: (ScanColor) -> Unit, onDpi: (Int) -> Unit, onArea: (ScanArea) -> Unit, onTwoSided: (Boolean) -> Unit,
) {
    Group {
        Label(stringResource(R.string.scan_color))
        val colors = listOf(ScanColor.COLOR to R.string.scan_c_color, ScanColor.GRAY to R.string.scan_c_gray, ScanColor.BW to R.string.scan_c_bw)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            colors.forEachIndexed { i, (c, label) ->
                SegmentedButton(selected = color == c, onClick = { onColor(c) }, shape = SegmentedButtonDefaults.itemShape(i, colors.size)) {
                    Text(stringResource(label), maxLines = 1)
                }
            }
        }
        Label(stringResource(R.string.scan_resolution))
        val dpis = (ready?.info?.offeredResolutions() ?: listOf(150, 300, 600)).filter { it in setOf(150, 200, 300, 600) }.ifEmpty { listOf(150, 300, 600) }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            dpis.forEachIndexed { i, d ->
                SegmentedButton(selected = dpi == d, onClick = { onDpi(d) }, shape = SegmentedButtonDefaults.itemShape(i, dpis.size)) {
                    Text(stringResource(R.string.scan_dpi_n, d), maxLines = 1)
                }
            }
        }
        Note(stringResource(when { dpi <= 150 -> R.string.scan_dpi_150; dpi <= 300 -> R.string.scan_dpi_300; else -> R.string.scan_dpi_600 }))
        Label(stringResource(R.string.scan_area))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(ScanArea.A4 to R.string.paper_a4, ScanArea.LETTER to R.string.paper_letter, ScanArea.A5 to R.string.paper_a5,
                ScanArea.PHOTO_10x15 to R.string.paper_10x15, ScanArea.FULL to R.string.scan_area_full).forEach { (a, label) ->
                FilterChip(selected = area == a, onClick = { onArea(a) }, label = { Text(stringResource(label)) })
            }
        }
        SwitchRow(stringResource(R.string.scan_two_sided), twoSided, sub = stringResource(R.string.scan_two_sided_sub), onChange = onTwoSided)
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
}

@Composable
private fun PageTile(
    p: ScanPage, number: Int, canEarlier: Boolean, canLater: Boolean, modifier: Modifier,
    onOpen: () -> Unit, onRotate: () -> Unit, onEarlier: () -> Unit, onLater: () -> Unit, onDelete: () -> Unit,
) {
    val thumb by produceState<ImageBitmap?>(null, p.path, p.rotation, p.filter) {
        value = withContext(Dispatchers.IO) { try { ScanImages.thumbnail(p, 360)?.asImageBitmap() } catch (_: Throwable) { null } }
    }
    var menu by remember { mutableStateOf(false) }
    Card(modifier, shape = MaterialTheme.shapes.medium, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.72f).padding(6.dp).clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest).clickable(onClick = onOpen), contentAlignment = Alignment.Center) {
            thumb?.let { Image(it, stringResource(R.string.scan_page_n, number), contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                ?: CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Box(Modifier.align(Alignment.TopStart).padding(6.dp).size(24.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                Text("$number", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimary)
            }
            p.side?.let { side ->
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.align(Alignment.BottomCenter).padding(6.dp)) {
                    Text(stringResource(if (side == "back") R.string.side_back else R.string.side_front), style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onRotate, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.RotateRight, stringResource(R.string.scan_rotate), Modifier.size(20.dp)) }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more_options), Modifier.size(20.dp)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.scan_move_earlier)) }, enabled = canEarlier,
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }, onClick = { menu = false; onEarlier() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.scan_move_later)) }, enabled = canLater,
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowForward, null) }, onClick = { menu = false; onLater() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.remove)) }, leadingIcon = { Icon(Icons.Outlined.Delete, null) }, onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}

@Composable
private fun ActionBar(busy: Boolean, onPrint: () -> Unit, onSavePdf: () -> Unit, onShare: () -> Unit, onSaveImages: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), color = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = 8.dp, modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(CircleShape))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onPrint, enabled = !busy, modifier = Modifier.weight(1f).height(52.dp), shape = MaterialTheme.shapes.large) {
                    Icon(Icons.Filled.Print, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.scan_print), maxLines = 1, softWrap = false)
                }
                FilledTonalButton(onClick = onSavePdf, enabled = !busy, modifier = Modifier.height(52.dp), shape = MaterialTheme.shapes.large) {
                    Icon(Icons.Outlined.PictureAsPdf, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.scan_save_pdf), maxLines = 1, softWrap = false)
                }
                FilledTonalIconButton(onClick = onShare, enabled = !busy, modifier = Modifier.size(52.dp)) { Icon(Icons.Outlined.Share, stringResource(R.string.scan_share)) }
                Box {
                    IconButton(onClick = { menu = true }, enabled = !busy) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more_options)) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.scan_save_images)) }, leadingIcon = { Icon(Icons.Outlined.Collections, null) },
                            onClick = { menu = false; onSaveImages() })
                    }
                }
            }
        }
    }
}

/** Print options for the scanned pages. Two-sided is always the manual kind: this printer can't turn paper over. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PrintScanSheet(pages: Int, twoSidedOriginal: Boolean, onDismiss: () -> Unit, onPrint: (PrintSettings) -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var copies by remember { mutableIntStateOf(1) }
    var color by remember { mutableStateOf(true) }
    var paper by remember { mutableStateOf(PaperSizes.A4) }
    var quality by remember { mutableStateOf(PrintQuality.NORMAL) }
    var duplex by remember { mutableStateOf(if (twoSidedOriginal) DuplexMode.MANUAL_LONG_EDGE else DuplexMode.OFF) }
    var actual by remember { mutableStateOf(false) }
    val sheets = (if (duplex == DuplexMode.OFF) pages else (pages + 1) / 2) * copies

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.scan_print_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.scan_print_sub, pages), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.copies), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                FilledTonalIconButton(onClick = { copies = (copies - 1).coerceAtLeast(1) }, enabled = copies > 1, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.Remove, null, Modifier.size(18.dp)) }
                Text("$copies", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.width(48.dp))
                FilledTonalIconButton(onClick = { copies = (copies + 1).coerceAtMost(99) }, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)) }
            }
            Choice(stringResource(R.string.paper_size), paper, listOf(PaperSizes.A4, PaperSizes.LETTER, PaperSizes.A5, PaperSizes.PHOTO_10x15), { paperLabel(it) }) { paper = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = color, onClick = { color = true }, label = { Text(stringResource(R.string.color)) })
                FilterChip(selected = !color, onClick = { color = false }, label = { Text(stringResource(R.string.grayscale)) })
                Spacer(Modifier.weight(1f))
                FilterChip(selected = actual, onClick = { actual = !actual }, label = { Text(stringResource(R.string.sc_actual)) })
            }
            Choice(stringResource(R.string.quality), quality, PrintQuality.entries, { qualityLabel(it) }) { quality = it }
            Choice(stringResource(R.string.two_sided), duplex, DuplexMode.entries, { stringResource(when (it) { DuplexMode.OFF -> R.string.dx_off; DuplexMode.MANUAL_LONG_EDGE -> R.string.dx_long; DuplexMode.MANUAL_SHORT_EDGE -> R.string.dx_short }) }) { duplex = it }
            AnimatedVisibility(duplex != DuplexMode.OFF) {
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Outlined.Flip, null, Modifier.size(20.dp)); Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.scan_manual_duplex_note), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Button(onClick = {
                onPrint(PrintSettings(copies = copies, media = paper, colorMode = if (color) ColorMode.COLOR else ColorMode.MONOCHROME, quality = quality,
                    duplex = duplex, scaleMode = if (actual) ScaleMode.ACTUAL_SIZE else ScaleMode.FIT))
            }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(54.dp), shape = MaterialTheme.shapes.large) {
                Icon(Icons.Filled.Print, null); Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.scan_print_n_sheets, sheets), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun QuickCopyDialog(onDismiss: () -> Unit, onCopy: (Int, Boolean) -> Unit) {
    var copies by remember { mutableIntStateOf(1) }
    var color by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.ContentCopy, null) },
        title = { Text(stringResource(R.string.copy_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.copy_body), style = MaterialTheme.typography.bodyMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.copies), modifier = Modifier.weight(1f))
                    FilledTonalIconButton(onClick = { copies = (copies - 1).coerceAtLeast(1) }, enabled = copies > 1, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.Remove, null, Modifier.size(18.dp)) }
                    Text("$copies", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.width(44.dp))
                    FilledTonalIconButton(onClick = { copies = (copies + 1).coerceAtMost(99) }, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !color, onClick = { color = false }, label = { Text(stringResource(R.string.grayscale)) })
                    FilterChip(selected = color, onClick = { color = true }, label = { Text(stringResource(R.string.color)) })
                }
            }
        },
        confirmButton = { Button(onClick = { onCopy(copies, color) }) { Text(stringResource(R.string.copy_start)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun PagePreview(p: ScanPage, number: Int, onClose: () -> Unit) {
    val img by produceState<ImageBitmap?>(null, p.path, p.rotation, p.filter) {
        value = withContext(Dispatchers.IO) { try { ScanImages.thumbnail(p, 2000)?.asImageBitmap() } catch (_: Throwable) { null } }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.92f), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                img?.let { Image(it, stringResource(R.string.scan_page_n, number), contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(16.dp)) }
                    ?: CircularProgressIndicator(Modifier.align(Alignment.Center))
                FilledTonalIconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)) { Icon(Icons.Filled.Close, stringResource(R.string.back)) }
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surface, modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp)) {
                    Text(stringResource(R.string.scan_page_info, number, p.widthPx, p.heightPx, p.dpi), style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
            }
        }
    }
}
