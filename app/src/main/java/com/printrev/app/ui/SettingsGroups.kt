package com.printrev.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.printrev.app.R
import com.printrev.app.data.AssetPrinterDb
import com.printrev.app.scan.ScanAutoSaver
import com.printrev.core.ink.InkPrices
import com.printrev.core.maintenance.Maintenance
import com.printrev.core.model.AppSettings
import com.printrev.core.model.AutoSaveFormat
import com.printrev.core.model.SavedPrinter
import com.printrev.core.printers.PrinterProfile
import java.util.Locale

// Settings groups and printer controls used by Screens.kt: print flow, scan folder, ink prices,
// USB printers and per-printer defaults. Kept apart so Screens.kt stays about layout.

private val divider @Composable get() = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)

/** Folder where every scan is also saved by itself (for a Nextcloud or Syncthing folder, for example). */
@Composable
fun ScanAutoSaveGroup(vm: AppViewModel, s: AppSettings) {
    val ctx = LocalContext.current
    val cfg = s.scanAutoSave
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri? ->
        if (tree != null) {
            ScanAutoSaver.releasePermission(ctx, cfg.treeUri?.takeIf { it != tree.toString() })
            ScanAutoSaver.takePermission(ctx, tree)
            val label = ScanAutoSaver.folderName(ctx, tree)
            vm.updateAppSettings { it.copy(scanAutoSave = it.scanAutoSave.copy(treeUri = tree.toString(), label = label)) }
        }
    }
    Group {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
            IconBadge(Icons.Outlined.Folder)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.set_autosave), style = MaterialTheme.typography.bodyLarge)
                Text(if (cfg.enabled) cfg.label.ifBlank { stringResource(R.string.set_autosave_folder_unnamed) } else stringResource(R.string.set_autosave_off),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (cfg.enabled) {
            Choice(stringResource(R.string.set_autosave_format), cfg.format, AutoSaveFormat.entries, {
                stringResource(if (it == AutoSaveFormat.PDF) R.string.set_autosave_pdf else R.string.set_autosave_jpeg)
            }) { f -> vm.updateAppSettings { it.copy(scanAutoSave = it.scanAutoSave.copy(format = f)) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            FilledTonalButton(onClick = { pick.launch(cfg.treeUri?.let(Uri::parse)) }) {
                Text(stringResource(if (cfg.enabled) R.string.set_autosave_change else R.string.set_autosave_pick))
            }
            if (cfg.enabled) TextButton(onClick = {
                ScanAutoSaver.releasePermission(ctx, cfg.treeUri)
                vm.updateAppSettings { it.copy(scanAutoSave = it.scanAutoSave.copy(treeUri = null, label = "")) }
            }) { Text(stringResource(R.string.set_autosave_stop)) }
        }
    }
    Note(stringResource(R.string.set_autosave_sub))
}

/** What a bottle of ink costs and yields, for the cost line in the job sheet. */
@Composable
fun InkPriceGroup(vm: AppViewModel, prices: InkPrices) {
    Group {
        var currency by remember(prices.currency) { mutableStateOf(prices.currency) }
        var black by remember(prices.blackBottlePrice) { mutableStateOf(priceText(prices.blackBottlePrice)) }
        var color by remember(prices.colorBottlePrice) { mutableStateOf(priceText(prices.colorBottlePrice)) }
        var blackYield by remember(prices.blackYieldPages) { mutableStateOf(prices.blackYieldPages.toString()) }
        var colorYield by remember(prices.colorYieldPages) { mutableStateOf(prices.colorYieldPages.toString()) }
        fun save() = vm.updateAppSettings {
            it.copy(inkPrices = it.inkPrices.copy(
                currency = currency.trim().take(8).ifBlank { "IQD" },
                blackBottlePrice = black.toPrice(),
                colorBottlePrice = color.toPrice(),
                blackYieldPages = blackYield.toPrice().toInt().coerceIn(50, 100_000),
                colorYieldPages = colorYield.toPrice().toInt().coerceIn(50, 100_000),
            ))
        }
        Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(black, { black = it; save() }, singleLine = true, modifier = Modifier.weight(1f),
                    label = { Text(stringResource(R.string.set_ink_black)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(color, { color = it; save() }, singleLine = true, modifier = Modifier.weight(1f),
                    label = { Text(stringResource(R.string.set_ink_color)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(blackYield, { blackYield = it; if (it.toPrice() >= 50) save() }, singleLine = true, modifier = Modifier.weight(1f),
                    label = { Text(stringResource(R.string.set_ink_black_yield)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(colorYield, { colorYield = it; if (it.toPrice() >= 50) save() }, singleLine = true, modifier = Modifier.weight(1f),
                    label = { Text(stringResource(R.string.set_ink_color_yield)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
            OutlinedTextField(currency, { currency = it; save() }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.set_ink_currency)) })
        }
    }
    Note(stringResource(R.string.set_ink_sub, prices.blackYieldPages, prices.colorYieldPages))
}

/** The paper side of the cost: what a ream costs and how many sheets are in it. */
@Composable
fun PaperCostGroup(vm: AppViewModel, prices: InkPrices) {
    Group {
        var price by remember(prices.paperReamPrice) { mutableStateOf(priceText(prices.paperReamPrice)) }
        var sheets by remember(prices.paperReamSheets) { mutableStateOf(prices.paperReamSheets.toString()) }
        fun save() = vm.updateAppSettings {
            it.copy(inkPrices = it.inkPrices.copy(paperReamPrice = price.toPrice(), paperReamSheets = sheets.toPrice().toInt().coerceIn(1, 10_000)))
        }
        Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(price, { price = it; save() }, singleLine = true, modifier = Modifier.weight(1f),
                label = { Text(stringResource(R.string.set_paper_ream_price)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            OutlinedTextField(sheets, { sheets = it; if (it.toPrice() >= 1) save() }, singleLine = true, modifier = Modifier.weight(1f),
                label = { Text(stringResource(R.string.set_paper_ream_sheets)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
    }
}

/** A small price list: what one sheet costs in the four common ways of printing it. */
@Composable
fun SheetCostSummary(prices: InkPrices) {
    if (!prices.isSet) { Note(stringResource(R.string.cost_fill_prices)); return }
    fun fmt(v: Double) = String.format(java.util.Locale.getDefault(), if (v >= 100) "%.0f" else "%.1f", v) + " " + prices.currency
    SectionTitle(stringResource(R.string.cost_per_sheet))
    Group {
        val rows = listOf(
            R.string.cost_mono_one to com.printrev.core.ink.InkCost.sheetCost(prices, color = false, twoSided = false),
            R.string.cost_color_one to com.printrev.core.ink.InkCost.sheetCost(prices, color = true, twoSided = false),
            R.string.cost_mono_two to com.printrev.core.ink.InkCost.sheetCost(prices, color = false, twoSided = true),
            R.string.cost_color_two to com.printrev.core.ink.InkCost.sheetCost(prices, color = true, twoSided = true),
        )
        rows.forEachIndexed { i, (label, v) ->
            if (i > 0) HorizontalDivider(color = divider)
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text(fmt(v), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
    Note(stringResource(R.string.cost_per_sheet_sub))
}

private fun priceText(v: Double): String = if (v <= 0.0) "" else if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()

/** Accepts Western and Arabic-Indic digits and either decimal mark. */
private fun String.toPrice(): Double {
    val ascii = map { ch -> if (ch in '\u0660'..'\u0669') '0' + (ch - '\u0660') else if (ch in '\u06F0'..'\u06F9') '0' + (ch - '\u06F0') else ch }
        .joinToString("").replace('٫', '.').replace(',', '.').filter { it.isDigit() || it == '.' }
    return ascii.toDoubleOrNull()?.coerceIn(0.0, 1e9) ?: 0.0
}

/** Pause between sheets, how jobs from other apps start, the nozzle reminder and Android's print settings. */
@Composable
fun PrintFlowGroup(vm: AppViewModel, s: AppSettings) {
    val ctx = LocalContext.current
    Group {
        StepperRow(stringResource(R.string.set_sheet_pause), s.sheetPauseSeconds, 0..120, 5,
            valueText = { if (it == 0) stringResource(R.string.off) else stringResource(R.string.seconds_short, it) }) { v ->
            vm.updateAppSettings { it.copy(sheetPauseSeconds = v) }
        }
        Text(stringResource(R.string.set_sheet_pause_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 6.dp))
        HorizontalDivider(color = divider)
        SwitchRow(stringResource(R.string.set_system_start), s.systemJobsStartAtOnce, sub = stringResource(R.string.set_system_start_sub)) { on ->
            vm.updateAppSettings { it.copy(systemJobsStartAtOnce = on) }
        }
        HorizontalDivider(color = divider)
        StepperRow(stringResource(R.string.set_maint_days), Maintenance.clampDays(s.maintenanceIntervalDays), 2..60, 1, enabled = s.maintenanceReminder,
            valueText = { stringResource(R.string.days_short, it) }) { v ->
            vm.updateAppSettings { it.copy(maintenanceIntervalDays = v) }
        }
        HorizontalDivider(color = divider)
        TextButton(onClick = {
            runCatching { ctx.startActivity(Intent(android.provider.Settings.ACTION_PRINT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }, modifier = Modifier.padding(vertical = 4.dp)) { Text(stringResource(R.string.set_system_print)) }
    }
    Note(stringResource(R.string.set_system_print_sub))
}

@Composable
private fun StepperRow(label: String, value: Int, range: IntRange, step: Int, enabled: Boolean = true, valueText: @Composable (Int) -> String, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline)
        FilledTonalIconButton(onClick = { onChange((value - step).coerceIn(range)) }, enabled = enabled && value > range.first, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Filled.Remove, null, Modifier.size(18.dp))
        }
        Text(valueText(value), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 64.dp))
        FilledTonalIconButton(onClick = { onChange((value + step).coerceIn(range)) }, enabled = enabled && value < range.last, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
        }
    }
}

/** Printers on the USB cable (IPP-over-USB). Shown on the Printers tab. */
@Composable
fun UsbPrintersSection(vm: AppViewModel, saved: List<SavedPrinter>) {
    val usb by vm.usb.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.scanUsb() }
    val known = saved.map { it.uri }.toSet()
    val fresh = usb.filter { it.uri !in known }
    if (fresh.isEmpty()) return
    SectionTitle(stringResource(R.string.usb_found))
    fresh.forEach { p ->
        Card(onClick = { vm.addUsbPrinter(p) }, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBadge(Icons.Filled.Usb, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.name, style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.usb_tap_to_add), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Filled.Add, stringResource(R.string.printers_tap_to_add), tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** "Keep the current settings as this printer's own" and "forget them", inside a saved printer's card. */
@Composable
fun PrinterDefaultsRow(vm: AppViewModel, p: SavedPrinter) {
    val queue by vm.queue.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        PrinterDbInfo(vm, p, settings)
        Text(stringResource(if (p.defaultSettings != null) R.string.printer_defaults_on else R.string.printer_defaults_off),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // Wraps onto a second line on narrow screens instead of squeezing a button to one letter per line.
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            OutlinedButton(onClick = { vm.setPrinterDefaults(p.id, queue.batchSettings) }) { Text(stringResource(R.string.printer_defaults_save)) }
            if (p.defaultSettings != null) TextButton(onClick = { vm.setPrinterDefaults(p.id, null) }) { Text(stringResource(R.string.printer_defaults_clear)) }
            TextButton(onClick = {
                val path = settings.paperPaths.firstOrNull { it.printerId == p.id }
                val f = AssetPrinterDb.exportReport(ctx, p, path)
                val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .putExtra(Intent.EXTRA_SUBJECT, "PrintRev printer report: ${p.capabilities?.makeAndModel ?: p.name}")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                ctx.startActivity(Intent.createChooser(send, ctx.getString(R.string.pdb_share_report)))
            }) {
                Icon(Icons.Outlined.Share, null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.pdb_share_report))
            }
        }
    }
}

@Composable
private fun profileStatusLabel(status: String): String = stringResource(when (status) {
    PrinterProfile.STATUS_TESTED -> R.string.pdb_status_tested
    PrinterProfile.STATUS_REPORTED -> R.string.pdb_status_reported
    PrinterProfile.STATUS_PARTIAL -> R.string.pdb_status_partial
    else -> R.string.pdb_status_reference
})

/** Shows the matched community database entry (notes + ink bottle yields) right inside a saved printer card. */
@Composable
private fun PrinterDbInfo(vm: AppViewModel, p: SavedPrinter, settings: AppSettings) {
    val profile = remember(p.name, p.capabilities?.makeAndModel) { vm.matchedProfile(p) } ?: return
    val lang = Locale.getDefault().language
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.Verified, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                Text(profile.name, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                Text(profileStatusLabel(profile.status), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            profile.note(lang)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            profile.ink?.let { ink ->
                Text(stringResource(R.string.pdb_ink_line, ink.system, ink.blackYieldPages, ink.colorYieldPages),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val differs = settings.inkPrices.blackYieldPages != ink.blackYieldPages || settings.inkPrices.colorYieldPages != ink.colorYieldPages
                if (differs) {
                    AssistChip(onClick = { vm.applyPrinterYields(profile) }, label = { Text(stringResource(R.string.pdb_use_yields, ink.system)) })
                }
            }
        }
    }
}

/** Dialog listing all printer profiles bundled in `printers/` so users can check notes and contribute reports. */
@Composable
fun PrinterCatalogDialog(profiles: List<PrinterProfile>, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val lang = Locale.getDefault().language
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pdb_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.pdb_subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                profiles.forEach { p ->
                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(p.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                Text(profileStatusLabel(p.status), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                            p.ink?.let { ink ->
                                Text(stringResource(R.string.pdb_ink_line, ink.system, ink.blackYieldPages, ink.colorYieldPages),
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            p.note(lang)?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                runCatching {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/weebos2/printrev/issues/new?template=printer_report.yml")))
                }
            }) { Text(stringResource(R.string.pdb_open_issue)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } },
    )
}

/** Export or restore all PrintRev settings, printers, duplex paths and colour profiles as a single JSON file. */
@Composable
fun SettingsBackupGroup(vm: AppViewModel) {
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.exportBackup(uri)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importBackup(uri)
    }
    Group {
        Text(
            stringResource(R.string.set_backup_sub),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            FilledTonalButton(onClick = { exportLauncher.launch("printrev-backup.json") }) {
                Text(stringResource(R.string.set_backup_export))
            }
            OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/*", "*/*")) }) {
                Text(stringResource(R.string.set_backup_import))
            }
        }
    }
}

/** Dialog to type or paste clipboard text (or a checklist) and queue it directly for printing. */
@Composable
fun QuickNoteDialog(onAdd: (title: String, body: String, checklist: Boolean) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var title by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var checklist by rememberSaveable { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.qnote_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.qnote_heading)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    minLines = 5,
                    maxLines = 10,
                    label = { Text(stringResource(R.string.qnote_body)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
                        val clip = cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()
                        if (!clip.isNullOrBlank()) {
                            body = if (body.isBlank()) clip else "$body\n$clip"
                        }
                    }) { Text(stringResource(R.string.qnote_paste)) }
                }
                SwitchRow(stringResource(R.string.qnote_checklist), checklist) { checklist = it }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onAdd(title, body, checklist); onDismiss() },
                enabled = title.isNotBlank() || body.isNotBlank(),
            ) { Text(stringResource(R.string.qnote_add)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
