package com.printrev.app.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CenterFocusWeak
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.printrev.app.R
import com.printrev.app.render.CalChart
import com.printrev.app.scan.DocCapture
import com.printrev.app.scan.DocScan
import com.printrev.core.color.CameraCalResult
import com.printrev.core.color.CameraCalWarning
import com.printrev.core.color.CameraCalibration
import com.printrev.core.color.ColorAdjustments
import com.printrev.core.model.MediaTypes
import com.printrev.core.model.PrintQuality
import com.printrev.core.scan.DocFilter
import com.printrev.core.scan.Quad
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * Colour calibration:
 * - Manual chart + live before/after sliders
 * - Camera calibration: print 24-patch target, photograph it, align corners, auto-solve CIEDE2000 adjustments
 * - Guided 3-round ring-around by eye
 */
@Composable
fun ColorScreen(vm: AppViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val ring by vm.ring.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val photoUri by vm.calPhoto.collectAsStateWithLifecycle()
    var mediaType by rememberSaveable { mutableStateOf(MediaTypes.PLAIN) }
    var quality by rememberSaveable { mutableStateOf(PrintQuality.NORMAL) }
    var adj by remember { mutableStateOf(ColorAdjustments()) }
    var currentMethod by rememberSaveable { mutableStateOf("chart") }
    var after by remember { mutableStateOf(true) }
    var saveName by remember { mutableStateOf<String?>(null) }
    var saveAdj by remember { mutableStateOf(ColorAdjustments()) }
    var saveMethod by remember { mutableStateOf("chart") }
    var open by rememberSaveable { mutableStateOf(setOf("camera", "light")) }
    fun toggle(k: String) { open = if (k in open) open - k else open + k }

    var pendingCamUri by rememberSaveable { mutableStateOf<String?>(null) }
    var camCapture by remember { mutableStateOf<DocCapture?>(null) }
    var camBusy by remember { mutableStateOf(false) }
    var camResult by remember { mutableStateOf<CameraCalResult?>(null) }

    fun loadTargetImage(uri: Uri) {
        camBusy = true
        scope.launch {
            val cap = withContext(Dispatchers.IO) { runCatching { DocScan.capture(ctx, uri) }.getOrNull() }
            camBusy = false
            if (cap != null) camCapture = cap else vm.notify(UiMessage("err_cannot_open"))
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { it?.let(vm::setCalPhoto) }
    val camLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = pendingCamUri
        pendingCamUri = null
        if (ok && u != null) loadTargetImage(Uri.parse(u))
    }
    val camGallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) loadTargetImage(uri)
    }

    fun launchTargetCamera() {
        val dir = File(ctx.cacheDir, "camera").apply { mkdirs() }
        val f = File(dir, "camcal_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        pendingCamUri = uri.toString()
        try {
            camLauncher.launch(uri)
        } catch (_: Exception) {
            pendingCamUri = null
            vm.notify(UiMessage("err_no_camera"))
        }
    }

    // Live preview: a small chart redrawn shortly after the sliders stop moving.
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(photoUri) { photo = vm.calPhotoSmall() }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    val shown = if (after) adj else ColorAdjustments()
    LaunchedEffect(shown, photo) {
        delay(60)
        preview = withContext(Dispatchers.Default) { CalChart.preview(640, shown, photo) }
    }

    SubPage(stringResource(R.string.tool_color), { vm.cancelRing(); onClose() }, bottomBar = {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { vm.printCalChart(adj, mediaType, quality) }, Modifier.weight(1f).height(52.dp)) { Text(stringResource(R.string.cal_print)) }
                Button(onClick = { saveAdj = adj; saveMethod = currentMethod; saveName = "" }, enabled = !adj.isNeutral, modifier = Modifier.weight(1f).height(52.dp)) {
                    Text(stringResource(R.string.color_save))
                }
            }
        }
    }) {
        // Preview with a before/after switch.
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Box(Modifier.fillMaxWidth().height(250.dp), contentAlignment = Alignment.Center) {
                    preview?.let { Image(it.asImageBitmap(), stringResource(R.string.preview), Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                        ?: CircularProgressIndicator()
                }
                Spacer(Modifier.height(10.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(selected = !after, onClick = { after = false }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.cal_before)) }
                    SegmentedButton(selected = after, onClick = { after = true }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.cal_after)) }
                }
            }
        }
        Note(stringResource(R.string.cal_steps))

        // Photo on the chart.
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = { pick.launch("image/*") }) {
                Icon(Icons.Outlined.AddPhotoAlternate, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text(stringResource(if (photoUri == null) R.string.cal_photo_add else R.string.cal_photo_change))
            }
            if (photoUri != null) IconButton(onClick = { vm.clearCalPhoto() }) { Icon(Icons.Outlined.Close, stringResource(R.string.remove)) }
        }

        // Which paper the profile is for.
        val types = listOf(MediaTypes.PLAIN, MediaTypes.GLOSSY, MediaTypes.SEMI_GLOSS, MediaTypes.MATTE)
        Fold("paper", Icons.Outlined.Description, stringResource(R.string.cal_for), mediaTypeLabel(mediaType) + " · " + qualityLabel(quality), "paper" in open, ::toggle) {
            Choice(stringResource(R.string.media_type), mediaType, types, { mediaTypeLabel(it) }, enabled = !ring.active) { mediaType = it }
            Choice(stringResource(R.string.quality), quality, PrintQuality.entries, { qualityLabel(it) }, enabled = !ring.active) { quality = it }
        }

        // Camera-based calibration (24-patch paper-normalized CIEDE2000 solver).
        Fold("camera", Icons.Outlined.CameraAlt, stringResource(R.string.camcal_title), stringResource(R.string.camcal_sum), "camera" in open, ::toggle) {
            Text(stringResource(R.string.camcal_intro), style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { vm.printCameraCalTarget(mediaType, quality) }) {
                    Icon(Icons.Outlined.Print, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.camcal_print_target))
                }
                FilledTonalButton(onClick = ::launchTargetCamera, enabled = !camBusy) {
                    Icon(Icons.Outlined.CameraAlt, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.camcal_take_photo))
                }
            }
            TextButton(onClick = { camGallery.launch("image/*") }, enabled = !camBusy) {
                Icon(Icons.Outlined.PhotoLibrary, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.camcal_pick_photo))
            }
            if (camBusy) LinearProgressRow()
            camResult?.takeIf { it.ok }?.let { res ->
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.camcal_result_ok, res.deltaEBefore, res.deltaEAfter),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                        res.warning?.let { w ->
                            Text(
                                stringResource(if (w == CameraCalWarning.GLARE) R.string.camcal_warn_glare else R.string.camcal_warn_dark),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }

        val f = "%+.0f" // same rounding as the slider labels
        Fold("light", Icons.Outlined.Contrast, stringResource(R.string.cal_light),
            stringResource(R.string.cal_light_sum, f.format(adj.brightness / 0.5 * 100), f.format(adj.contrast / 0.5 * 100), f.format((adj.gamma - 1) / 0.6 * 100)), "light" in open, ::toggle) {
            CalSlider(stringResource(R.string.adj_brightness), adj.brightness, -0.5..0.5, 0.0) { adj = adj.copy(brightness = it) }
            CalSlider(stringResource(R.string.adj_contrast), adj.contrast, -0.5..0.5, 0.0) { adj = adj.copy(contrast = it) }
            CalSlider(stringResource(R.string.cal_midtones), adj.gamma, 0.6..1.6, 1.0) { adj = adj.copy(gamma = it) }
            CalSlider(stringResource(R.string.cal_black), adj.blackPoint, 0.0..0.2, 0.0) { adj = adj.copy(blackPoint = it) }
        }
        Fold("colour", Icons.Outlined.Palette, stringResource(R.string.cal_colour),
            stringResource(R.string.cal_colour_sum, f.format(adj.saturation / 0.5 * 100), f.format((adj.redGain - 1) / 0.2 * 100), f.format((adj.greenGain - 1) / 0.2 * 100), f.format((adj.blueGain - 1) / 0.2 * 100)),
            "colour" in open, ::toggle) {
            CalSlider(stringResource(R.string.adj_saturation), adj.saturation, -0.5..0.5, 0.0) { adj = adj.copy(saturation = it) }
            CalSlider(stringResource(R.string.adj_red), adj.redGain, 0.8..1.2, 1.0) { adj = adj.copy(redGain = it) }
            CalSlider(stringResource(R.string.adj_green), adj.greenGain, 0.8..1.2, 1.0) { adj = adj.copy(greenGain = it) }
            CalSlider(stringResource(R.string.adj_blue), adj.blueGain, 0.8..1.2, 1.0) { adj = adj.copy(blueGain = it) }
            TextButton(onClick = { adj = ColorAdjustments(); currentMethod = "chart"; camResult = null }) { Text(stringResource(R.string.reset)) }
        }

        // The guided route: nine variations, pick the best, three rounds.
        Fold("ring", Icons.Outlined.GridView, stringResource(R.string.color_ring_title),
            stringResource(if (ring.active && !ring.finished) R.string.cal_ring_running else R.string.cal_ring_sum), "ring" in open, ::toggle) {
            when {
                !ring.active -> {
                    Text(stringResource(R.string.color_ring_intro), style = MaterialTheme.typography.bodyMedium)
                    FilledTonalButton(onClick = { vm.ringStart(mediaType, quality) }) { Text(stringResource(R.string.color_ring_start)) }
                }
                !ring.finished -> {
                    Text(stringResource(R.string.color_ring_round, ring.round + 1, 3), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.color_ring_pick), style = MaterialTheme.typography.bodyMedium)
                    for (row in 0 until 3) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                            for (col in 0 until 3) {
                                val idx = row * 3 + col
                                FilledTonalButton(onClick = { vm.ringPick(idx) }, modifier = Modifier.weight(1f).height(52.dp), shape = MaterialTheme.shapes.medium) {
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
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { saveAdj = ring.current; saveMethod = "ring"; saveName = "" }) { Text(stringResource(R.string.color_save)) }
                        OutlinedButton(onClick = { adj = ring.current; currentMethod = "ring"; vm.cancelRing() }) { Text(stringResource(R.string.cal_ring_tune)) }
                    }
                }
            }
        }

        if (s.colorProfiles.isNotEmpty()) {
            SectionTitle(stringResource(R.string.color_profiles))
            s.colorProfiles.forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name, style = MaterialTheme.typography.bodyLarge)
                        Text(mediaTypeLabel(p.mediaType) + " · " + p.quality, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { adj = p.adjustments; mediaType = p.mediaType; currentMethod = p.method }) { Text(stringResource(R.string.cal_load)) }
                    IconButton(onClick = { vm.deleteProfile(p.id) }) { Icon(Icons.Filled.Delete, stringResource(R.string.remove)) }
                }
            }
            Text(stringResource(R.string.color_profiles_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    camCapture?.let { cap ->
        CamCalAlignDialog(
            capture = cap,
            analyzing = camBusy,
            onAnalyze = { quad ->
                camBusy = true
                scope.launch {
                    val res = withContext(Dispatchers.Default) {
                        runCatching {
                            val warped = DocScan.render(cap, quad, DocFilter.ORIGINAL, 720)
                            val px = IntArray(warped.width * warped.height).also {
                                warped.getPixels(it, 0, warped.width, 0, 0, warped.width, warped.height)
                            }
                            val r = CameraCalibration.analyzeWarped(px, warped.width, warped.height)
                            warped.recycle()
                            r
                        }.getOrNull()
                    }
                    camBusy = false
                    if (res != null && res.ok) {
                        DocScan.discard(cap)
                        camCapture = null
                        camResult = res
                        adj = res.adjustments
                        currentMethod = "camera"
                        after = true
                        vm.notify(UiMessage("camcal_applied"))
                    } else {
                        vm.notify(UiMessage("err_camcal_unrecognized"))
                    }
                }
            },
            onCancel = { DocScan.discard(cap); camCapture = null },
        )
    }

    saveName?.let { name ->
        AlertDialog(
            onDismissRequest = { saveName = null },
            title = { Text(stringResource(R.string.color_save)) },
            text = { OutlinedTextField(name, { saveName = it }, singleLine = true, label = { Text(stringResource(R.string.color_profile_name)) }) },
            confirmButton = {
                TextButton(onClick = {
                    vm.saveProfile(name.ifBlank { "$mediaType ${quality.name}" }, saveAdj, mediaType, quality, saveMethod)
                    saveName = null
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { saveName = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun LinearProgressRow() {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
    }
}

@Composable
private fun CamCalAlignDialog(
    capture: DocCapture,
    analyzing: Boolean,
    onAnalyze: (Quad) -> Unit,
    onCancel: () -> Unit,
) {
    var quad by remember(capture.path) { mutableStateOf(capture.quad) }
    val photo by produceState<Bitmap?>(null, capture.path) { value = withContext(Dispatchers.IO) { DocScan.preview(capture, 1400) } }

    Dialog(onDismissRequest = { if (!analyzing) onCancel() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onCancel, enabled = !analyzing) { Icon(Icons.Filled.Close, stringResource(R.string.cancel)) }
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.camcal_align_title), style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(R.string.camcal_align_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    val p = photo
                    if (p == null) CircularProgressIndicator() else CornerEditor(p, quad) { quad = it }
                }
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { quad = if (quad == Quad.full()) capture.quad else Quad.full() }, enabled = !analyzing) {
                        Icon(Icons.Outlined.CenterFocusWeak, stringResource(R.string.doc_whole_photo))
                    }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { onAnalyze(quad.ordered()) }, enabled = !analyzing && quad.ordered().isConvex) {
                        if (analyzing) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(stringResource(R.string.camcal_analyze))
                    }
                }
            }
        }
    }
}

/** A slider showing its value as a signed percentage from neutral, with a reset button once moved. */
@Composable
private fun CalSlider(label: String, value: Double, range: ClosedFloatingPointRange<Double>, neutral: Double, onChange: (Double) -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            val pct = ((value - neutral) / (range.endInclusive - neutral).coerceAtLeast(1e-6) * 100).roundToInt()
            Text(if (pct > 0) "+$pct" else "$pct", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Always laid out, so the slider does not jump down while it is being touched.
            TextButton(onClick = { onChange(neutral) }, enabled = value != neutral) { Text(stringResource(R.string.reset)) }
        }
        Slider(value = value.toFloat(), onValueChange = { onChange(it.toDouble()) },
            valueRange = range.start.toFloat()..range.endInclusive.toFloat())
    }
}
