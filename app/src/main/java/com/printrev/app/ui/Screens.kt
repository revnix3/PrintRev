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
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.History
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubPage(title: String, onClose: () -> Unit, bottomBar: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Scaffold(bottomBar = bottomBar, topBar = {
        TopAppBar(
            title = { Text(title) },
            navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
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

    // Look for printers only while this tab is on screen, to save battery.
    DisposableEffect(Unit) { vm.startDiscovery(); onDispose { vm.stopDiscovery() } }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TabHeader(stringResource(R.string.tab_printers))
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionTitle(stringResource(R.string.printers_saved))
            if (settings.printers.isEmpty()) EmptyState(Icons.Outlined.Print, stringResource(R.string.printers_none), stringResource(R.string.printers_help))
            settings.printers.forEach { p -> SavedPrinterCard(vm, p, selected = p.id == queue.printerId) }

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
}

@Composable
private fun SavedPrinterCard(vm: AppViewModel, p: SavedPrinter, selected: Boolean) {
    val caps = p.capabilities
    var confirmRemove by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(Icons.Filled.Print)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (selected) Icon(Icons.Filled.CheckCircle, stringResource(R.string.printers_default), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 6.dp).size(18.dp))
                    }
                    Text(caps?.makeAndModel ?: p.uri, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                    val borderless = caps.borderlessSizes
                    Text(
                        if (borderless.isEmpty()) stringResource(R.string.printers_no_borderless)
                        else stringResource(R.string.printers_borderless_sizes, borderless.map { paperLabel(it) }.joinToString("، ")),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    p.scanner?.let { sc ->
                        Text(stringResource(R.string.printers_scanner_yes, if (sc.protocol == com.printrev.core.model.ScanProtocol.ESCL) "eSCL" else "WSD"),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    caps.markers.filter { (it.level ?: -1) >= 0 }.forEach { mk -> InkBar(mk) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 2.dp)) {
                    if (!selected) Button(onClick = { vm.selectPrinter(p.id) }) { Text(stringResource(R.string.printers_use)) }
                    OutlinedButton(onClick = { vm.selectPrinter(p.id); vm.addTestPage(TestPages.RULER) }) {
                        Icon(Icons.Outlined.Straighten, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.test_ruler))
                    }
                }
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

@Composable
fun ToolsScreen(vm: AppViewModel, modifier: Modifier, openDuplex: () -> Unit, openColor: () -> Unit, openHistory: () -> Unit, openScan: () -> Unit, openTemplates: () -> Unit) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TabHeader(stringResource(R.string.tab_tools))
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ToolTile(Icons.Outlined.DocumentScanner, stringResource(R.string.scan_title), stringResource(R.string.tool_scan_sub), Modifier.weight(1f), MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer, openScan)
                ToolTile(Icons.Outlined.Flip, stringResource(R.string.tool_duplex), stringResource(R.string.tool_duplex_sub), Modifier.weight(1f), MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer, openDuplex)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ToolTile(Icons.Outlined.Palette, stringResource(R.string.tool_color), stringResource(R.string.tool_color_sub), Modifier.weight(1f), MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer, openColor)
                ToolTile(Icons.Outlined.History, stringResource(R.string.tool_history), stringResource(R.string.tool_history_sub), Modifier.weight(1f), MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurfaceVariant, openHistory)
            }
            Card(onClick = openTemplates, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(Icons.Outlined.GridOn, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.tpl_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.tpl_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            SectionTitle(stringResource(R.string.tool_test_pages))
            ToolRow(Icons.Outlined.Straighten, stringResource(R.string.test_ruler), stringResource(R.string.test_ruler_sub), tonal = false) { vm.addTestPage(TestPages.RULER) }
            ToolRow(Icons.Outlined.Flip, stringResource(R.string.test_duplex), stringResource(R.string.test_duplex_sub), tonal = false) { vm.startDuplexCalibration(); openDuplex() }
            ToolRow(Icons.Outlined.Palette, stringResource(R.string.test_color), stringResource(R.string.test_color_sub), tonal = false) { vm.addTestPage(TestPages.COLOR_CHECK) }
            Note(stringResource(R.string.tool_test_note))
        }
    }
}

/** A square-ish tool tile: big tinted icon, title and one-line description. */
@Composable
private fun ToolTile(icon: ImageVector, title: String, sub: String, modifier: Modifier, container: Color, content: Color, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = modifier.height(148.dp), shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content)) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(content.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(24.dp))
            }
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sub, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, color = content.copy(alpha = 0.8f))
            }
        }
    }
}

@Composable
private fun ToolRow(icon: ImageVector, title: String, sub: String, tonal: Boolean = true, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (tonal) IconBadge(icon) else IconBadge(icon, MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun InkBar(mk: com.printrev.core.model.Marker) {
    val c = remember(mk.color) {
        mk.color?.split('#')?.getOrNull(1)?.take(6)?.let { hex -> runCatching { Color(android.graphics.Color.parseColor("#$hex")) }.getOrNull() }
    } ?: MaterialTheme.colorScheme.primary
    val level = (mk.level ?: 0).coerceIn(0, 100)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(c).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(mk.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(96.dp))
        LinearProgressIndicator(progress = { level / 100f }, color = c, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.weight(1f).height(6.dp).clip(CircleShape))
        Spacer(Modifier.width(8.dp))
        Text("$level%", style = MaterialTheme.typography.labelMedium, color = if (level < 15) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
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

// ---------------------------------------------------------------- settings

@Composable
fun SettingsScreen(vm: AppViewModel, modifier: Modifier) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TabHeader(stringResource(R.string.tab_settings))
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            SectionTitle(stringResource(R.string.set_appearance))
            AppearanceGroup(s.theme) { t -> vm.updateAppSettings { it.copy(theme = t) } }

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

@Composable
fun ColorScreen(vm: AppViewModel, onClose: () -> Unit) {
    val ring by vm.ring.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    var mediaType by remember { mutableStateOf(com.printrev.core.model.MediaTypes.PLAIN) }
    var quality by remember { mutableStateOf(com.printrev.core.model.PrintQuality.NORMAL) }
    var manual by remember { mutableStateOf(com.printrev.core.color.ColorAdjustments()) }
    var saveName by remember { mutableStateOf<String?>(null) }
    var saveAdj by remember { mutableStateOf(com.printrev.core.color.ColorAdjustments()) }
    var saveMethod by remember { mutableStateOf("manual") }

    SubPage(stringResource(R.string.tool_color), { vm.cancelRing(); onClose() }) {
        val types = listOf(com.printrev.core.model.MediaTypes.PLAIN, com.printrev.core.model.MediaTypes.GLOSSY, com.printrev.core.model.MediaTypes.SEMI_GLOSS, com.printrev.core.model.MediaTypes.MATTE)
        Choice(stringResource(R.string.media_type), mediaType, types, { mediaTypeLabel(it) }, enabled = !ring.active) { mediaType = it }
        Choice(stringResource(R.string.quality), quality, com.printrev.core.model.PrintQuality.entries, { qualityLabel(it) }, enabled = !ring.active) { quality = it }

        SectionTitle(stringResource(R.string.color_ring_title))
        when {
            !ring.active -> {
                Text(stringResource(R.string.color_ring_intro), style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { vm.ringStart(mediaType, quality) }) { Text(stringResource(R.string.color_ring_start)) }
            }
            !ring.finished -> {
                Text(stringResource(R.string.color_ring_round, ring.round + 1, 3), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.color_ring_pick), style = MaterialTheme.typography.bodyMedium)
                for (row in 0 until 3) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (col in 0 until 3) {
                            val idx = row * 3 + col
                            FilledTonalButton(onClick = { vm.ringPick(idx) }, modifier = Modifier.weight(1f).height(56.dp), shape = MaterialTheme.shapes.medium) {
                                Text((idx + 1).toString(), style = MaterialTheme.typography.titleLarge)
                            }
                        }
                    }
                }
                Text(stringResource(R.string.color_ring_center), style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.printRing() }) { Text(stringResource(R.string.color_ring_reprint)) }
                    TextButton(onClick = { vm.cancelRing() }) { Text(stringResource(R.string.cancel)) }
                }
            }
            else -> {
                Text(stringResource(R.string.color_ring_done), style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { saveAdj = ring.current; saveMethod = "ring"; saveName = "" }) { Text(stringResource(R.string.color_save)) }
                TextButton(onClick = { vm.cancelRing() }) { Text(stringResource(R.string.cancel)) }
            }
        }

        SectionTitle(stringResource(R.string.color_manual_title))
        AdjSlider(stringResource(R.string.adj_brightness), manual.brightness, -0.5f..0.5f) { manual = manual.copy(brightness = it) }
        AdjSlider(stringResource(R.string.adj_contrast), manual.contrast, -0.5f..0.5f) { manual = manual.copy(contrast = it) }
        AdjSlider(stringResource(R.string.adj_saturation), manual.saturation, -0.5f..0.5f) { manual = manual.copy(saturation = it) }
        AdjSlider(stringResource(R.string.adj_gamma), manual.gamma, 0.6f..1.6f) { manual = manual.copy(gamma = it) }
        AdjSlider(stringResource(R.string.adj_red), manual.redGain, 0.7f..1.3f) { manual = manual.copy(redGain = it) }
        AdjSlider(stringResource(R.string.adj_green), manual.greenGain, 0.7f..1.3f) { manual = manual.copy(greenGain = it) }
        AdjSlider(stringResource(R.string.adj_blue), manual.blueGain, 0.7f..1.3f) { manual = manual.copy(blueGain = it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { manual = com.printrev.core.color.ColorAdjustments() }) { Text(stringResource(R.string.reset)) }
            Button(onClick = { saveAdj = manual; saveMethod = "manual"; saveName = "" }, enabled = !manual.isNeutral) { Text(stringResource(R.string.color_save)) }
        }

        if (s.colorProfiles.isNotEmpty()) {
            SectionTitle(stringResource(R.string.color_profiles))
            s.colorProfiles.forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name, style = MaterialTheme.typography.bodyLarge)
                        Text(mediaTypeLabel(p.mediaType) + " · " + p.quality, style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { vm.deleteProfile(p.id) }) { Icon(Icons.Filled.Delete, stringResource(R.string.remove)) }
                }
            }
            Text(stringResource(R.string.color_profiles_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    saveName?.let { name ->
        AlertDialog(
            onDismissRequest = { saveName = null },
            title = { Text(stringResource(R.string.color_save)) },
            text = { OutlinedTextField(name, { saveName = it }, singleLine = true, label = { Text(stringResource(R.string.color_profile_name)) }) },
            confirmButton = {
                TextButton(onClick = {
                    vm.saveProfile(name.ifBlank { "${mediaType} ${quality.name}" }, saveAdj, mediaType, quality, saveMethod)
                    saveName = null
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { saveName = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun AdjSlider(label: String, value: Double, range: ClosedFloatingPointRange<Float>, onChange: (Double) -> Unit) {
    Column {
        Row { Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); Text("%.2f".format(value), style = MaterialTheme.typography.labelMedium) }
        Slider(value = value.toFloat().coerceIn(range), onValueChange = { onChange(it.toDouble()) }, valueRange = range)
    }
}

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
