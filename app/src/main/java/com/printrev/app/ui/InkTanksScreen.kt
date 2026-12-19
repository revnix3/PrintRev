package com.printrev.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.printrev.app.R
import com.printrev.core.ink.TankLevel
import com.printrev.core.model.Tank
import com.printrev.core.model.TankSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

/**
 * Ink tanks of the current printer: levels from the printer's own sensors when it sends them,
 * otherwise the app's estimate, which starts from refills, photos of the tanks or values set by hand.
 */
@Composable
fun InkTanksScreen(vm: AppViewModel, onClose: () -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    val printer = settings.printers.firstOrNull { it.id == (queue.printerId ?: settings.defaultPrinterId) }
    val ctx = LocalContext.current
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var pendingCamera by rememberSaveable { mutableStateOf<String?>(null) }

    suspend fun load(uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            // Downsample big camera photos: a tank window needs a few hundred pixels, not twelve megapixels.
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
        }.getOrNull()
    }
    var toLoad by remember { mutableStateOf<Uri?>(null) }
    LaunchedEffect(toLoad) { toLoad?.let { photo = load(it); toLoad = null } }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) pendingCamera?.let { toLoad = Uri.parse(it) }
        pendingCamera = null
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) toLoad = uri }
    fun openCamera() {
        val dir = File(ctx.cacheDir, "camera").apply { mkdirs() }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", File(dir, "tanks_${System.currentTimeMillis()}.jpg"))
        pendingCamera = uri.toString()
        try { camera.launch(uri) } catch (_: Exception) { pendingCamera = null; vm.notify(UiMessage("err_no_camera")) }
    }

    val bmp = photo
    if (bmp != null && printer != null) {
        TankPhotoMeasure(bmp, onCancel = { photo = null }) { levels ->
            vm.setTankLevels(printer.id, levels, TankSource.PHOTO)
            photo = null
        }
        return
    }

    SubPage(stringResource(R.string.tool_ink_tanks), onClose) {
        if (printer == null) { EmptyState(Icons.Outlined.WaterDrop, stringResource(R.string.tanks_no_printer)); return@SubPage }
        val sensors = printer.capabilities?.markers?.filter { (it.level ?: -1) >= 0 }.orEmpty()
        if (sensors.isNotEmpty()) {
            SectionTitle(stringResource(R.string.tanks_sensors))
            Group { Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { sensors.forEach { InkBar(it) } } }
            Note(stringResource(R.string.tanks_sensors_sub))
        }
        SectionTitle(stringResource(if (sensors.isEmpty()) R.string.tanks_estimate else R.string.tanks_estimate_also))
        val left = rememberInkLeft(vm, printer)
        val fmt = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
        Tank.entries.forEach { t ->
            val level = left?.levels?.get(t)
            val reading = printer.tankReadings.filter { it.tank == t }.maxByOrNull { it.at }
            TankCard(t, level, reading?.let {
                stringResource(when (it.source) { TankSource.REFILL -> R.string.tanks_src_refill; TankSource.PHOTO -> R.string.tanks_src_photo; TankSource.MANUAL -> R.string.tanks_src_manual },
                    fmt.format(Date(it.at)))
            }, onRefill = { vm.setTankLevels(printer.id, mapOf(t to 1f), TankSource.REFILL) },
                onSet = { v -> vm.setTankLevels(printer.id, mapOf(t to v), TankSource.MANUAL) })
        }
        FilledTonalButton(onClick = { vm.markInkRefilled(printer.id) }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.WaterDrop, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.ink_refilled_now))
        }
        SectionTitle(stringResource(R.string.tanks_photo))
        Note(stringResource(R.string.tanks_photo_sub))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { openCamera() }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.tanks_take_photo), maxLines = 1)
            }
            OutlinedButton(onClick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.PhotoLibrary, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.tanks_pick_photo), maxLines = 1)
            }
        }
        Note(stringResource(R.string.tanks_how_counted))
    }
}

@Composable
private fun TankCard(t: Tank, level: Float?, sourceText: String?, onRefill: () -> Unit, onSet: (Float) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    var draft by remember(level) { mutableFloatStateOf(level ?: 1f) }
    val color = tankColor(t)
    Card(shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(14.dp).clip(CircleShape).background(color).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
                Spacer(Modifier.width(10.dp))
                Text(inkName(tankName(t)), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(if (level == null) "—" else stringResource(R.string.ink_percent, (level * 100).toInt()),
                    style = MaterialTheme.typography.titleMedium, color = if (level != null && level < 0.15f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            }
            LinearProgressIndicator(progress = { level ?: 0f }, color = color, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape))
            Text(sourceText ?: stringResource(R.string.tanks_unknown), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (editing) {
                Slider(draft, { draft = it })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onSet(draft); editing = false }) { Text(stringResource(R.string.tanks_save_level, (draft * 100).toInt())) }
                    TextButton(onClick = { editing = false }) { Text(stringResource(R.string.cancel)) }
                }
            } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onRefill) { Text(stringResource(R.string.tanks_refilled_this)) }
                TextButton(onClick = { editing = true }) { Text(stringResource(R.string.tanks_set_by_hand)) }
            }
        }
    }
}

private fun tankColor(t: Tank) = when (t) {
    Tank.K -> Color(0xFF111114); Tank.C -> Color(0xFF00A0E0); Tank.M -> Color(0xFFE0007A); Tank.Y -> Color(0xFFF5D000)
}

/**
 * Measures tanks in one photo. Line the box up with a tank's upper and lower limit marks, pick which
 * tank it is, and the app finds the ink surface (drag the dashed line if it is off). One photo can
 * measure several tanks in turn; a separate photo works for tanks that sit apart.
 */
@Composable
private fun TankPhotoMeasure(photo: Bitmap, onCancel: () -> Unit, onSave: (Map<Tank, Float>) -> Unit) {
    val measured = remember { mutableStateMapOf<Tank, Float>() }
    var tank by remember { mutableStateOf(Tank.K) }
    // Box in photo fractions.
    var left by remember { mutableFloatStateOf(0.4f) }
    var top by remember { mutableFloatStateOf(0.3f) }
    var w by remember { mutableFloatStateOf(0.14f) }
    var h by remember { mutableFloatStateOf(0.4f) }
    var level by remember { mutableFloatStateOf(0.5f) }
    var detected by remember { mutableStateOf(false) }

    fun detect() {
        val x0 = (left * photo.width).toInt().coerceIn(0, photo.width - 2)
        val x1 = ((left + w) * photo.width).toInt().coerceIn(x0 + 1, photo.width)
        val y0 = (top * photo.height).toInt().coerceIn(0, photo.height - 2)
        val y1 = ((top + h) * photo.height).toInt().coerceIn(y0 + 1, photo.height)
        // The middle half of the box: tank walls and labels sit at its edges.
        val cx0 = x0 + (x1 - x0) / 4; val cx1 = maxOf(cx0 + 1, x1 - (x1 - x0) / 4)
        val rows = (y0 until y1).map { y ->
            var r = 0f; var g = 0f; var b = 0f
            for (x in cx0 until cx1) { val p = photo.getPixel(x, y); r += (p shr 16 and 0xFF); g += (p shr 8 and 0xFF); b += (p and 0xFF) }
            val n = (cx1 - cx0) * 255f
            floatArrayOf(r / n, g / n, b / n)
        }
        level = TankLevel.detect(rows); detected = true
    }
    LaunchedEffect(left, top, w, h) { detect() }

    SubPage(stringResource(R.string.tanks_measure_title), onCancel, bottomBar = {
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { measured[tank] = level }, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.tanks_keep_this, inkName(tankName(tank)), (level * 100).toInt()), maxLines = 1)
            }
            Button(onClick = { onSave(measured.toMap().ifEmpty { mapOf(tank to level) }) }, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.tanks_save_n, maxOf(1, measured.size)), maxLines = 1)
            }
        }
    }) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Tank.entries.forEach { t ->
                FilterChip(selected = tank == t, onClick = { tank = t }, label = {
                    Text(inkName(tankName(t)) + (measured[t]?.let { " ✓" } ?: ""), maxLines = 1)
                }, leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(tankColor(t))) })
            }
        }
        Note(stringResource(R.string.tanks_measure_hint))
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(photo.width.toFloat() / photo.height)) {
            val density = LocalDensity.current
            val pw = with(density) { maxWidth.toPx() }; val ph = with(density) { maxHeight.toPx() }
            Image(photo.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            val accent = MaterialTheme.colorScheme.primary
            Canvas(Modifier.fillMaxSize().pointerInput(pw, ph) {
                var mode = 0 // 0 move box, 1 resize, 2 level line
                detectDragGestures(onDragStart = { o ->
                    val bx = left * pw; val by = top * ph; val bw = w * pw; val bh = h * ph
                    val ly = by + (1 - level) * bh
                    mode = when {
                        kotlin.math.abs(o.x - (bx + bw)) < 60 && kotlin.math.abs(o.y - (by + bh)) < 60 -> 1
                        o.x in bx..(bx + bw) && kotlin.math.abs(o.y - ly) < 36 -> 2
                        else -> 0
                    }
                }) { change, d ->
                    change.consume()
                    when (mode) {
                        1 -> { w = (w + d.x / pw).coerceIn(0.03f, 1f - left); h = (h + d.y / ph).coerceIn(0.05f, 1f - top) }
                        2 -> { level = (level - d.y / (h * ph)).coerceIn(0f, 1f) }
                        else -> { left = (left + d.x / pw).coerceIn(0f, 1f - w); top = (top + d.y / ph).coerceIn(0f, 1f - h) }
                    }
                }
            }) {
                val bx = left * size.width; val by = top * size.height; val bw = w * size.width; val bh = h * size.height
                drawRect(Color.Black.copy(alpha = 0.35f), size = Size(size.width, by))
                drawRect(Color.Black.copy(alpha = 0.35f), Offset(0f, by + bh), Size(size.width, size.height - by - bh))
                drawRect(accent, Offset(bx, by), Size(bw, bh), style = Stroke(3.dp.toPx()))
                val ly = by + (1 - level) * bh
                drawLine(Color.White, Offset(bx - 12, ly), Offset(bx + bw + 12, ly), strokeWidth = 4.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 10f)))
                drawCircle(accent, 10.dp.toPx(), Offset(bx + bw, by + bh))
            }
        }
        Text(stringResource(R.string.tanks_found_level, inkName(tankName(tank)), (level * 100).toInt()), style = MaterialTheme.typography.titleMedium)
    }
}
