package com.printrev.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.printrev.app.R
import com.printrev.app.data.DuplexSession
import com.printrev.core.duplex.JamRecovery
import com.printrev.core.duplex.ReloadOrder
import com.printrev.core.duplex.Sheet
import com.printrev.core.model.MediaTypes
import kotlinx.coroutines.delay

/** The manual two-sided wizard: fronts, flip with clear instructions, backs; chunk by chunk. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DuplexScreen(vm: AppViewModel, onClose: () -> Unit) {
    val s by vm.duplex.collectAsStateWithLifecycle()
    val plan by vm.plan.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val app by vm.settings.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var jamDialog by remember { mutableStateOf(false) }
    var calQuestion by remember { mutableStateOf(false) }

    LaunchedEffect(s.active) { if (s.active && plan == null) vm.computePlan() }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(if (s.calibration) R.string.duplex_cal_title else R.string.duplex_title)) },
            navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!s.active) {
                Text(stringResource(R.string.duplex_none))
                Button(onClick = { vm.startDuplexCalibration() }) { Text(stringResource(R.string.duplex_calibrate)) }
                return@Column
            }
            val p = plan
            if (p == null) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(stringResource(R.string.duplex_planning)); return@Column }
            val chunk = p.chunks.getOrNull(s.chunkIndex)
            Text(stringResource(R.string.duplex_summary, p.sheetCount, p.chunks.size, s.chunkIndex + 1), style = MaterialTheme.typography.titleMedium)
            if (p.blankPagesAdded > 0) Text(stringResource(R.string.duplex_blanks, p.blankPagesAdded), style = MaterialTheme.typography.bodySmall)
            val profile = vm.paperPath()
            if (!profile.verified && !s.calibration) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                    Text(stringResource(R.string.duplex_unverified), Modifier.padding(12.dp))
                }
            }
            s.error?.let { Text(ctx.messageText("err_$it"), color = MaterialTheme.colorScheme.error) }
            progress?.let { pr ->
                LinearProgressIndicator(progress = { if (pr.sidesTotal == 0) 0f else pr.sidesSent.toFloat() / pr.sidesTotal }, modifier = Modifier.fillMaxWidth())
                pr.issues.forEach { Text(ctx.issueText(it), color = MaterialTheme.colorScheme.error) }
            }
            if (chunk == null) { Button(onClick = { vm.finishDuplex(); onClose() }) { Text(stringResource(R.string.done)) }; return@Column }

            when (s.phase) {
                DuplexSession.PHASE_READY -> {
                    Step(1, stringResource(R.string.dx_step_load, chunk.sheets.size))
                    Button(onClick = { vm.duplexPrintFronts() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.dx_print_fronts, chunk.pass1.size)) }
                }
                DuplexSession.PHASE_FRONTS -> Step(1, stringResource(R.string.dx_printing_fronts))
                DuplexSession.PHASE_FLIP -> {
                    val delaySec = if (MediaTypes.isPhoto(s.settings.mediaType)) app.inkDryDelaySecondsPhoto else app.inkDryDelaySecondsPlain
                    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
                    LaunchedEffect(s.frontsDoneAt) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
                    val left = ((s.frontsDoneAt + delaySec * 1000L - now) / 1000).coerceAtLeast(0)
                    if (chunk.removeBeforeReload.isNotEmpty()) {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                            Text(stringResource(R.string.dx_remove_sheets, sheetList(chunk.removeBeforeReload)), Modifier.padding(12.dp), fontWeight = FontWeight.Bold)
                        }
                    }
                    FlipGuide()
                    Step(2, stringResource(R.string.dx_flip_instructions))
                    Step(3, stringResource(if (profile.reloadOrder == ReloadOrder.FORWARD) R.string.dx_order_forward else R.string.dx_order_reverse))
                    if (chunk.leftInTray.isNotEmpty()) Text(stringResource(R.string.dx_left_in_tray, sheetList(chunk.leftInTray)), style = MaterialTheme.typography.bodySmall)
                    if (left > 0) Text(stringResource(R.string.dx_drying, left), color = MaterialTheme.colorScheme.primary)
                    Button(onClick = { vm.duplexPrintBacks() }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(if (left > 0) R.string.dx_print_backs_now else R.string.dx_print_backs, chunk.pass2.size))
                    }
                    OutlinedButton(onClick = { jamDialog = true }) { Text(stringResource(R.string.dx_jam)) }
                }
                DuplexSession.PHASE_BACKS -> Step(4, stringResource(R.string.dx_printing_backs))
                DuplexSession.PHASE_CHUNK_DONE -> {
                    if (s.calibration) {
                        Text(stringResource(R.string.cal_check))
                        Button(onClick = { calQuestion = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.cal_answer)) }
                    } else if (s.chunkIndex + 1 < p.chunks.size) {
                        Text(stringResource(R.string.dx_chunk_done, s.chunkIndex + 1, p.chunks.size))
                        Button(onClick = { vm.duplexNextChunk() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.dx_next_chunk)) }
                    } else {
                        Text(stringResource(R.string.dx_all_done), style = MaterialTheme.typography.titleMedium)
                        Button(onClick = { vm.finishDuplex(); onClose() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.done)) }
                    }
                    OutlinedButton(onClick = { jamDialog = true }) { Text(stringResource(R.string.dx_jam)) }
                }
            }
            TextButton(onClick = { vm.cancelDuplex(); onClose() }) { Text(stringResource(R.string.dx_cancel_job)) }
        }
    }

    if (jamDialog) JamDialog(vm, s.phase, onDismiss = { jamDialog = false })
    if (calQuestion) CalibrationDialog(onAnswer = { numbers, arrows -> calQuestion = false; vm.answerCalibration(numbers, arrows); onClose() }, onDismiss = { calQuestion = false })
}

@Composable
private fun Step(n: Int, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        androidx.compose.foundation.layout.Box(
            Modifier.size(32.dp).background(MaterialTheme.colorScheme.primary, androidx.compose.foundation.shape.CircleShape),
            contentAlignment = androidx.compose.ui.Alignment.Center,
        ) { Text("$n", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimary) }
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 4.dp))
    }
}

private fun sheetList(sheets: List<Sheet>) = sheets.joinToString("، ") { (it.index + 1).toString() }

@Composable
private fun JamDialog(vm: AppViewModel, phase: Int, onDismiss: () -> Unit) {
    var sheetText by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<JamRecovery?>(null) }
    // 0 = ask sheet, 1 = reprint front, 2 = reprint back, 3 = continue the rest of the pass
    var stage by remember { mutableStateOf(0) }
    val pass = if (phase >= DuplexSession.PHASE_BACKS) 2 else 1
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dx_jam)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (stage) {
                    0 -> {
                        Text(stringResource(R.string.jam_which_sheet))
                        OutlinedTextField(sheetText, { sheetText = it }, singleLine = true, label = { Text(stringResource(R.string.sheet_number)) })
                    }
                    1 -> Text(stringResource(R.string.jam_stage_front))
                    2 -> Text(stringResource(R.string.jam_stage_back))
                    else -> Text(stringResource(R.string.jam_stage_rest, result?.continueWith?.size ?: 0))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val r = result
                when (stage) {
                    0 -> {
                        val n = com.printrev.core.pages.PageRange.normalizeDigits(sheetText).trim().toIntOrNull()
                        if (n != null && n >= 1) {
                            val rr = vm.jamRecovery(pass, n - 1)
                            result = rr
                            stage = if (rr?.redoFront != null) 1 else if (rr?.redoBack != null) 2 else 3
                        }
                    }
                    1 -> { r?.redoFront?.let { vm.reprintSteps(listOf(it)) }; stage = if (r?.redoBack != null) 2 else 3 }
                    2 -> { r?.redoBack?.let { vm.reprintSteps(listOf(it)) }; stage = 3 }
                    else -> { r?.continueWith?.takeIf { it.isNotEmpty() }?.let { vm.reprintSteps(it) }; onDismiss() }
                }
            }) { Text(stringResource(if (stage == 0) R.string.ok else R.string.jam_reprint)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun CalibrationDialog(onAnswer: (Boolean, Boolean) -> Unit, onDismiss: () -> Unit) {
    var numbers by remember { mutableStateOf<Boolean?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.cal_answer)) },
        text = { Text(stringResource(if (numbers == null) R.string.cal_q_numbers else R.string.cal_q_arrows)) },
        confirmButton = { TextButton(onClick = { val n = numbers; if (n == null) numbers = true else onAnswer(n, true) }) { Text(stringResource(R.string.yes)) } },
        dismissButton = { TextButton(onClick = { val n = numbers; if (n == null) numbers = false else onAnswer(n, false) }) { Text(stringResource(R.string.no)) } },
    )
}
