package com.printrev.app.ui

import androidx.compose.material.icons.outlined.GridOn
import android.app.LocaleManager
import android.os.Build
import android.os.LocaleList
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.Opacity
import androidx.compose.material.icons.outlined.Pin
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.printrev.app.R
import com.printrev.app.render.TestPages
import com.printrev.core.model.DigitStyle
import com.printrev.core.model.PrinterStateKind
import com.printrev.core.model.SavedPrinter
import java.text.DateFormat
import java.util.Date

/** Full-screen page with a back arrow, used by every screen opened from a tab. */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SubPage(title: String, onClose: () -> Unit, bottomBar: @Composable () -> Unit = {}, pinned: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Scaffold(bottomBar = bottomBar, topBar = {
        TopAppBar(
            title = { Text(title) },
            navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            // A preview stays in sight while the options under it scroll; it steps aside for the keyboard.
            if (pinned != null) androidx.compose.animation.AnimatedVisibility(!WindowInsets.isImeVisible) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, content = pinned)
            }
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content,
            )
        }
    }
}

// ---------------------------------------------------------------- printers

@Composable
fun PrintersScreen(vm: AppViewModel, modifier: Modifier) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    val found by vm.found.collectAsStateWithLifecycle()
    val searching by vm.searching.collectAsStateWithLifecycle()
    var addDialog by remember { mutableStateOf(false) }
    var catalogDialog by remember { mutableStateOf(false) }

    // Look for printers only while this tab is on screen, to save battery.
    DisposableEffect(Unit) { vm.startDiscovery(); onDispose { vm.stopDiscovery() } }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TabHeader(stringResource(R.string.tab_printers)) {
            TextButton(onClick = { catalogDialog = true }) { Text(stringResource(R.string.pdb_title)) }
        }
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionTitle(stringResource(R.string.printers_saved))
            if (settings.printers.isEmpty()) EmptyState(Icons.Outlined.Print, stringResource(R.string.printers_none), stringResource(R.string.printers_help))
            settings.printers.forEach { p -> SavedPrinterCard(vm, p, selected = p.id == queue.printerId) }
            UsbPrintersSection(vm, settings.printers)

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { SectionTitle(stringResource(R.string.printers_found)) }
                IconButton(onClick = { vm.stopDiscovery(); vm.startDiscovery() }, modifier = Modifier.padding(top = 12.dp)) {
                    Icon(Icons.Filled.Refresh, stringResource(R.string.printers_search_again))
                }
            }
            if (searching) LinearProgressIndicator(Modifier.fillMaxWidth().clip(CircleShape))
            val known = settings.printers.map { it.uri }.toSet()
            val fresh = found.filter { it.uri !in known }
            if (fresh.isEmpty()) Note(stringResource(if (searching) R.string.printers_searching else R.string.printers_found_none))
            fresh.forEach { f ->
                Card(onClick = { vm.addPrinter(f.name, f.uri) }, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(Icons.Outlined.Wifi, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(f.name, style = MaterialTheme.typography.titleSmall)
                            Text(listOfNotNull(f.model, "${f.host}:${f.port}").joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.Filled.Add, stringResource(R.string.printers_tap_to_add), tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            FilledTonalButton(onClick = { addDialog = true }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.printers_add_ip))
            }
            if (settings.printers.isNotEmpty()) Note(stringResource(R.string.printers_help))
        }
    }

    if (addDialog) {
        var name by remember { mutableStateOf("") }
        var address by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { addDialog = false },
            title = { Text(stringResource(R.string.printers_add_ip)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(address, { address = it }, singleLine = true, label = { Text(stringResource(R.string.printers_address)) },
                        placeholder = { Text("192.168.1.20") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                    OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(stringResource(R.string.printers_name_optional)) })
                }
            },
            confirmButton = { TextButton(onClick = { addDialog = false; vm.addPrinter(name, address) }, enabled = address.isNotBlank()) { Text(stringResource(R.string.add)) } },
            dismissButton = { TextButton(onClick = { addDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (catalogDialog) PrinterCatalogDialog(vm.knownPrinters) { catalogDialog = false }
}

@Composable
private fun SavedPrinterCard(vm: AppViewModel, p: SavedPrinter, selected: Boolean) {
    val caps = p.capabilities
    var confirmRemove by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface)) {
        Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(if (p.isUsb) Icons.Filled.Usb else Icons.Filled.Print)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (selected) Icon(Icons.Filled.CheckCircle, stringResource(R.string.printers_default), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 6.dp).size(18.dp))
                    }
                    // The model usually repeats the name; then the address is the more useful second line.
                    val model = caps?.makeAndModel?.takeIf { !it.equals(p.name, ignoreCase = true) }
                    Text(model ?: (runCatching { java.net.URI(p.uri).let { u -> u.host + (if (u.port > 0) ":" + u.port else "") } }.getOrNull() ?: p.uri), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { vm.refresh(p) }) { Icon(Icons.Filled.Refresh, stringResource(R.string.printers_refresh)) }
                IconButton(onClick = { confirmRemove = true }) { Icon(Icons.Outlined.Delete, stringResource(R.string.remove)) }
            }
            Column(Modifier.padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (caps == null) {
                    Text(stringResource(R.string.printers_not_read), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                } else {
                    val (state, stateColor) = when (caps.state) {
                        PrinterStateKind.IDLE -> R.string.state_idle to Color(0xFF2E7D32)
                        PrinterStateKind.PROCESSING -> R.string.state_processing to MaterialTheme.colorScheme.primary
                        PrinterStateKind.STOPPED -> R.string.state_stopped to MaterialTheme.colorScheme.error
                        PrinterStateKind.UNKNOWN -> R.string.state_unknown to MaterialTheme.colorScheme.outline
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(stateColor))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(state) + (caps.stateMessage?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodyMedium)
                    }
                    // Saying nothing beats "not reported": many printers never list borderless sizes.
                    val borderless = caps.borderlessSizes
                    if (borderless.isNotEmpty()) Text(
                        stringResource(R.string.printers_borderless_sizes, borderless.map { paperLabel(it) }.joinToString("، ")),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    p.scanner?.let { sc ->
                        Text(stringResource(R.string.printers_scanner_yes, if (sc.protocol == com.printrev.core.model.ScanProtocol.ESCL) "eSCL" else "WSD"),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val reported = caps.markers.filter { (it.level ?: -1) >= 0 }
                    reported.forEach { mk -> InkBar(mk) }
                    if (reported.isEmpty()) InkLeftBlock(vm, p)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 2.dp)) {
                    if (!selected) Button(onClick = { vm.selectPrinter(p.id) }) { Text(stringResource(R.string.printers_use)) }
                    OutlinedButton(onClick = { vm.selectPrinter(p.id); vm.addTestPage(TestPages.RULER) }) {
                        Icon(Icons.Outlined.Straighten, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.test_ruler))
                    }
                }
                PrinterDefaultsRow(vm, p)
            }
        }
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(stringResource(R.string.printers_remove_q, p.name)) },
            confirmButton = { TextButton(onClick = { confirmRemove = false; vm.removePrinter(p.id) }) { Text(stringResource(R.string.remove)) } },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

// ---------------------------------------------------------------- tools

/**
 * Every tool in plain sight: reading and translating first, the file tools as a compact board, then what
 * looks after paper, ink and the printer.
 */
@Composable
fun ToolsScreen(
    vm: AppViewModel, modifier: Modifier, openDuplex: () -> Unit, openColor: () -> Unit, openHistory: () -> Unit, openTemplates: () -> Unit, openInkTanks: () -> Unit,
    openFiles: (FileTool) -> Unit, openEditor: (String) -> Unit, openTranslate: () -> Unit, openReader: () -> Unit, highlightNozzle: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val pickEdit = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { u -> if (u != null) vm.addForEdit(u, openEditor) }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TabHeader(stringResource(R.string.tab_tools))
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ToolTile(Icons.AutoMirrored.Outlined.MenuBook, stringResource(R.string.rd_title), stringResource(R.string.rd_tile_sub), Modifier.weight(1f), scheme.primaryContainer, scheme.onPrimaryContainer, openReader)
                ToolTile(Icons.Outlined.Translate, stringResource(R.string.tr_title), stringResource(R.string.tr_tile_sub), Modifier.weight(1f), scheme.tertiaryContainer, scheme.onTertiaryContainer, openTranslate)
            }

            SectionTitle(stringResource(R.string.files_title))
            Surface(shape = MaterialTheme.shapes.extraLarge, color = scheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 6.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FileTool.entries.chunked(5).forEach { row ->
                        Row { row.forEach { t -> FileToolButton(t, Modifier.weight(1f)) { if (t == FileTool.EDIT) pickEdit.launch(arrayOf("image/*", "application/pdf")) else openFiles(t) } } }
                    }
                }
            }

            ToolSection(R.string.toolgrp_pages) {
                ToolRow(Icons.Outlined.GridOn, R.string.tpl_title, R.string.tpl_sub, onClick = openTemplates)
                ToolRow(Icons.Outlined.Straighten, R.string.test_ruler, R.string.test_ruler_sub, prints = true) { vm.addTestPage(TestPages.RULER) }
            }
            ToolSection(R.string.toolgrp_color) {
                ToolRow(Icons.Outlined.Opacity, R.string.tool_ink_tanks, R.string.tool_ink_tanks_sub, extra = { TankGlance(vm) }, onClick = openInkTanks)
                ToolRow(Icons.Outlined.Palette, R.string.tool_color, R.string.tool_color_sub, onClick = openColor)
                ToolRow(Icons.Outlined.WaterDrop, R.string.test_nozzle, R.string.test_nozzle_sub, prints = true, highlight = highlightNozzle) { vm.printNozzleCheck() }
                ToolRow(Icons.Outlined.ColorLens, R.string.test_color, R.string.test_color_sub, prints = true) { vm.addTestPage(TestPages.COLOR_CHECK) }
            }
            ToolSection(R.string.toolgrp_duplex) {
                ToolRow(Icons.Outlined.Flip, R.string.tool_duplex, R.string.tool_duplex_sub, onClick = openDuplex)
                ToolRow(Icons.Outlined.Pin, R.string.test_duplex, R.string.test_duplex_sub) { vm.startDuplexCalibration(); openDuplex() }
            }
            ToolSection(R.string.toolgrp_log) {
                ToolRow(Icons.Outlined.History, R.string.tool_history, R.string.tool_history_sub, onClick = openHistory)
            }
            Spacer(Modifier.height(8.dp))
            Note(stringResource(R.string.tool_test_note))
        }
    }
}

@Composable
private fun FileToolButton(t: FileTool, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(MaterialTheme.shapes.large).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(46.dp).clip(RoundedCornerShape(15.dp)).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
            Icon(t.icon, null, Modifier.size(23.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Spacer(Modifier.height(6.dp))
        Text(stringResource(t.label), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ToolSection(title: Int, rows: @Composable () -> Unit) {
    SectionTitle(stringResource(title))
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 6.dp)) { rows() }
    }
}

/** One tool in a section. [prints] marks the ones that send a page to the printer at once. */
@Composable
private fun ToolRow(icon: ImageVector, title: Int, sub: Int, prints: Boolean = false, highlight: Boolean = false, extra: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().background(if (highlight) scheme.primaryContainer else Color.Transparent).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(24.dp), tint = scheme.primary)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(sub), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
        if (extra != null) { Spacer(Modifier.width(8.dp)); extra() }
        Spacer(Modifier.width(8.dp))
        Icon(if (prints) Icons.Outlined.Print else Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
    }
}

/** The four tanks as small columns, so the ink level is seen without opening its page. */
@Composable
private fun TankGlance(vm: AppViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    val p = settings.printers.firstOrNull { it.id == (queue.printerId ?: settings.defaultPrinterId) }
    val left = rememberInkLeft(vm, p) ?: return
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
        com.printrev.core.model.Tank.entries.forEach { t ->
            Box(Modifier.size(7.dp, 26.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.BottomCenter) {
                Box(Modifier.fillMaxWidth().fillMaxHeight(left.levels[t] ?: 0f).background(Color(android.graphics.Color.parseColor(tankHex(t)))))
            }
        }
    }
}

/** A tool tile: tinted icon, title and a short description. */
@Composable
private fun ToolTile(icon: ImageVector, title: String, sub: String, modifier: Modifier, container: Color, content: Color, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = modifier.height(136.dp), shape = MaterialTheme.shapes.extraLarge, colors = CardDefaults.cardColors(containerColor = container, contentColor = content)) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Icon(icon, null, Modifier.size(30.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sub, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, color = content.copy(alpha = 0.8f))
            }
        }
    }
}

/** Ink left by the app's own count, for printers that do not send percentages. Null until the user marks a refill. */
@Composable
fun rememberInkLeft(vm: AppViewModel, p: SavedPrinter?): com.printrev.core.ink.InkLeft? {
    val history by vm.history.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    if (p == null) return null
    return remember(history, p.tankReadings, p.inkFactors, p.name, settings.inkPrices) {
        com.printrev.core.ink.InkEstimator.estimate(history, p.name, p.tankReadings, settings.inkPrices, p.inkFactors)
    }
}

/** The four tanks of an estimate as markers, so the same bars can draw them. */
fun estimatedMarkers(left: com.printrev.core.ink.InkLeft): List<com.printrev.core.model.Marker> =
    com.printrev.core.model.Tank.entries.mapNotNull { t ->
        val v = left.levels[t] ?: return@mapNotNull null
        com.printrev.core.model.Marker(tankName(t), tankHex(t), (v * 100).toInt(), "ink")
    }

fun tankName(t: com.printrev.core.model.Tank) = when (t) {
    com.printrev.core.model.Tank.K -> "Black"; com.printrev.core.model.Tank.C -> "Cyan"
    com.printrev.core.model.Tank.M -> "Magenta"; com.printrev.core.model.Tank.Y -> "Yellow"
}

fun tankHex(t: com.printrev.core.model.Tank) = when (t) {
    com.printrev.core.model.Tank.K -> "#000000"; com.printrev.core.model.Tank.C -> "#00A0E0"
    com.printrev.core.model.Tank.M -> "#E0007A"; com.printrev.core.model.Tank.Y -> "#F5D000"
}

/**
 * Many tank printers (the Canon G series among them) keep ink levels to their own panel and send none
 * over the network. Then the app counts printed sides since the tanks were last filled.
 */
@Composable
private fun InkLeftBlock(vm: AppViewModel, p: SavedPrinter) {
    val left = rememberInkLeft(vm, p)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (left == null) {
            Text(stringResource(R.string.ink_not_reported), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            estimatedMarkers(left).forEach { InkBar(it) }
            Text(stringResource(R.string.ink_estimate_note2), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        androidx.compose.material3.FilledTonalButton(onClick = { vm.markInkRefilled(p.id) }) {
            Icon(Icons.Outlined.WaterDrop, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.ink_refilled_now))
        }
    }
}

/** Printers report ink names in English ("Black", "PGBK", "Cyan ink"); show the common ones in the app's language. */
@Composable
fun inkName(raw: String): String {
    val n = raw.lowercase()
    val id = when {
        "photo" in n && "black" in n -> R.string.ink_photo_black
        "black" in n || n == "k" || n == "pgbk" || n == "bk" -> R.string.ink_black
        "cyan" in n -> R.string.ink_cyan
        "magenta" in n -> R.string.ink_magenta
        "yellow" in n -> R.string.ink_yellow
        "tri" in n && "colo" in n -> R.string.ink_tricolor
        else -> 0
    }
    return if (id != 0) stringResource(id) else raw
}

@Composable
internal fun InkBar(mk: com.printrev.core.model.Marker) {
    val c = remember(mk.color) {
        mk.color?.split('#')?.getOrNull(1)?.take(6)?.let { hex -> runCatching { Color(android.graphics.Color.parseColor("#$hex")) }.getOrNull() }
    } ?: MaterialTheme.colorScheme.primary
    val level = (mk.level ?: 0).coerceIn(0, 100)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(c).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(inkName(mk.name), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(96.dp))
        LinearProgressIndicator(progress = { level / 100f }, color = c, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.weight(1f).height(6.dp).clip(CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.ink_percent, level), style = MaterialTheme.typography.labelMedium, color = if (level < 15) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---------------------------------------------------------------- history

@Composable
fun HistoryScreen(vm: AppViewModel, onClose: () -> Unit) {
    val history by vm.history.collectAsStateWithLifecycle()
    var confirmClear by remember { mutableStateOf(false) }
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    SubPage(stringResource(R.string.tool_history), onClose) {
        if (history.isEmpty()) { EmptyState(Icons.Outlined.History, stringResource(R.string.history_empty)); return@SubPage }
        val okJobs = history.filter { it.ok }
        val totalSheets = okJobs.sumOf { it.sheets }
        val totalSides = okJobs.sumOf { it.sides }
        Group {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                StatCell(totalSheets.toString(), stringResource(R.string.history_stats_sheets), Modifier.weight(1f))
                StatCell(totalSides.toString(), stringResource(R.string.history_stats_sides), Modifier.weight(1f))
                StatCell(okJobs.size.toString(), stringResource(R.string.history_stats_jobs), Modifier.weight(1f))
            }
        }
        OutlinedButton(onClick = { confirmClear = true }) { Text(stringResource(R.string.history_clear)) }
        history.forEach { h ->
            Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(if (h.ok) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                        if (h.ok) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
                        if (h.ok) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(h.displayName, style = MaterialTheme.typography.titleSmall)
                        Text(fmt.format(Date(h.finishedAt)) + " · " + h.printerName, style = MaterialTheme.typography.bodySmall)
                        Text(stringResource(if (h.ok) R.string.history_ok else R.string.history_failed, h.sheets, h.sides), style = MaterialTheme.typography.bodySmall,
                            color = if (h.ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { vm.reprint(h) }) { Text(stringResource(R.string.history_reprint)) }
                }
            }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.history_clear_q)) },
            confirmButton = { TextButton(onClick = { confirmClear = false; vm.clearHistory() }) { Text(stringResource(R.string.history_clear)) } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun StatCell(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

// ---------------------------------------------------------------- settings

private enum class SettingsTab(val label: Int, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    LOOK(R.string.set_tab_look, Icons.Outlined.Palette),
    PRINT(R.string.set_tab_print, Icons.Outlined.Print),
    COST(R.string.set_tab_cost, Icons.Outlined.Payments),
    SCAN(R.string.set_tab_scan, Icons.Outlined.DocumentScanner),
    GENERAL(R.string.set_tab_general, Icons.Outlined.Tune),
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: AppViewModel, modifier: Modifier) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(SettingsTab.LOOK) }
    Column(modifier.fillMaxSize()) {
        TabHeader(stringResource(R.string.tab_settings))
        // Five clear groups instead of one long page; each tab scrolls on its own.
        androidx.compose.material3.PrimaryScrollableTabRow(
            selectedTabIndex = tab.ordinal, edgePadding = 12.dp, containerColor = androidx.compose.ui.graphics.Color.Transparent,
            divider = { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)) },
        ) {
            SettingsTab.entries.forEach { t ->
                androidx.compose.material3.Tab(selected = tab == t, onClick = { tab = t },
                    icon = { Icon(t.icon, null, Modifier.size(20.dp)) },
                    text = { Text(stringResource(t.label), maxLines = 1) })
            }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            when (tab) {
                SettingsTab.LOOK -> {
                    SectionTitle(stringResource(R.string.set_appearance))
                    AppearanceGroup(s.theme) { t -> vm.updateAppSettings { it.copy(theme = t) } }
                }
                SettingsTab.PRINT -> {
                    SectionTitle(stringResource(R.string.set_printing))
                    PrintFlowGroup(vm, s)

                    SectionTitle(stringResource(R.string.set_paper))
                    Group {
                        NumberSetting(stringResource(R.string.set_tray), queue.trayCapacity, 10..500, 10) { vm.setTrayCapacity(it) }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        NumberSetting(stringResource(R.string.set_chunk), s.duplexChunkSheets, 10..100, 5) { v -> vm.updateAppSettings { it.copy(duplexChunkSheets = v) } }
                    }
                    Note(stringResource(R.string.set_chunk_sub))

                    SectionTitle(stringResource(R.string.set_dry))
                    Group {
                        NumberSetting(stringResource(R.string.set_dry_plain), s.inkDryDelaySecondsPlain, 0..600, 15) { v -> vm.updateAppSettings { it.copy(inkDryDelaySecondsPlain = v) } }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        NumberSetting(stringResource(R.string.set_dry_photo), s.inkDryDelaySecondsPhoto, 0..900, 30) { v -> vm.updateAppSettings { it.copy(inkDryDelaySecondsPhoto = v) } }
                    }

                    if (s.presets.isNotEmpty()) {
                        SectionTitle(stringResource(R.string.set_presets))
                        Group {
                            s.presets.forEach { p ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(presetName(p), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                    IconButton(onClick = { vm.deletePreset(p.id) }) { Icon(Icons.Outlined.Delete, stringResource(R.string.remove), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                                }
                            }
                        }
                    }

                    if (s.paperPaths.isNotEmpty()) {
                        SectionTitle(stringResource(R.string.set_paper_paths))
                        Group {
                            s.paperPaths.forEach { pp ->
                                val name = s.printers.firstOrNull { it.id == pp.printerId }?.name ?: pp.printerId
                                Text(stringResource(if (pp.verified) R.string.set_path_verified else R.string.set_path_unverified, name),
                                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp))
                            }
                        }
                    }
                }
                SettingsTab.COST -> {
                    SectionTitle(stringResource(R.string.set_ink_cost))
                    InkPriceGroup(vm, s.inkPrices)
                    SectionTitle(stringResource(R.string.set_paper_cost))
                    PaperCostGroup(vm, s.inkPrices)
                    SheetCostSummary(s.inkPrices)
                }
                SettingsTab.SCAN -> {
                    SectionTitle(stringResource(R.string.set_scans))
                    ScanAutoSaveGroup(vm, s)
                }
                SettingsTab.GENERAL -> {
                    SectionTitle(stringResource(R.string.set_general))
                    Group {
                        if (Build.VERSION.SDK_INT >= 33) LanguageChoice()
                        SwitchRow(stringResource(R.string.set_arabic_digits), s.digitStyle == DigitStyle.ARABIC_INDIC) { on ->
                            vm.updateAppSettings { it.copy(digitStyle = if (on) DigitStyle.ARABIC_INDIC else DigitStyle.WESTERN) }
                        }
                        SwitchRow(stringResource(R.string.set_maintenance), s.maintenanceReminder, sub = stringResource(R.string.set_maintenance_sub)) { on ->
                            vm.updateAppSettings { it.copy(maintenanceReminder = on) }
                        }
                        SwitchRow(stringResource(R.string.set_plain_warning), !s.plainPaperBorderlessWarningDismissed) { on ->
                            vm.updateAppSettings { it.copy(plainPaperBorderlessWarningDismissed = !on) }
                        }
                    }

                    SectionTitle(stringResource(R.string.set_backup))
                    SettingsBackupGroup(vm)

                    SectionTitle(stringResource(R.string.set_diag))
                    DiagnosticsGroup(s)

                    SectionTitle(stringResource(R.string.set_about))
                    Group {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                            IconBadge(Icons.Outlined.Lock, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                            Spacer(Modifier.width(12.dp))
                            Text(stringResource(R.string.set_privacy), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        }
                    }
                    Text(stringResource(R.string.app_name) + " " + com.printrev.app.BuildConfig.VERSION_NAME, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline, modifier = Modifier.fillMaxWidth().padding(top = 16.dp), textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun NumberSetting(label: String, value: Int, range: IntRange, step: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        FilledTonalIconButton(onClick = { onChange((value - step).coerceIn(range)) }, enabled = value > range.first, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.Remove, null, Modifier.size(18.dp)) }
        Text(value.toString(), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 48.dp))
        FilledTonalIconButton(onClick = { onChange((value + step).coerceIn(range)) }, enabled = value < range.last, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)) }
    }
}

// ---------------------------------------------------------------- colour

/** Per-app language (Android 13+): lets the app run in Arabic on a phone set to English, and the reverse. */
@androidx.annotation.RequiresApi(33)
@Composable
private fun LanguageChoice() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val lm = remember { ctx.getSystemService(LocaleManager::class.java) }
    var tag by remember { mutableStateOf(lm.applicationLocales.toLanguageTags().substringBefore('-')) }
    val system = stringResource(R.string.lang_system)
    Choice(stringResource(R.string.set_language), tag, listOf("", "ar", "en"), { when (it) { "ar" -> "العربية"; "en" -> "English"; else -> system } }) { t ->
        tag = t
        lm.applicationLocales = if (t.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(t)
    }
}

/** Shares a text report of what the printer and scanner answered, so problems on a real device can be traced. */
@Composable
private fun DiagnosticsGroup(settings: com.printrev.core.model.AppSettings) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var cleared by remember { mutableStateOf(false) }
    Group {
        Text(stringResource(R.string.diag_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            FilledTonalButton(onClick = {
                val f = com.printrev.app.data.DiagFile.report(ctx, settings)
                val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(android.content.Intent.EXTRA_STREAM, uri).putExtra(android.content.Intent.EXTRA_SUBJECT, "PrintRev diagnostics")
                    .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                ctx.startActivity(android.content.Intent.createChooser(send, ctx.getString(R.string.diag_share)))
            }) { Text(stringResource(R.string.diag_share)) }
            TextButton(onClick = { com.printrev.app.data.DiagFile.clear(); cleared = true }, enabled = !cleared) {
                Text(stringResource(if (cleared) R.string.diag_cleared else R.string.diag_clear))
            }
        }
    }
}
