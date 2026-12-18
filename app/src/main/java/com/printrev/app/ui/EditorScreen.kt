package com.printrev.app.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.printrev.app.R
import com.printrev.app.render.EditPipeline
import com.printrev.app.render.EditState
import com.printrev.app.render.Stroke
import com.printrev.app.render.TextMark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

private enum class Tool { CROP, TURN, ADJUST, TEXT, DRAW }

private val inks = listOf(0xFF111114.toInt(), 0xFFFFFFFF.toInt(), 0xFFC8102E.toInt(), 0xFF1E5AC8.toInt(), 0xFF2E8B57.toInt(), 0x99FFD84D.toInt())

/**
 * A light editor for one picture or one page before it is printed: crop, turn, light and colour,
 * text and freehand drawing. Work is done on a screen-sized copy; saving renders the full size once.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(vm: AppViewModel, itemId: String, onClose: () -> Unit) {
    val queue by vm.queue.collectAsStateWithLifecycle()
    val item = queue.items.firstOrNull { it.id == itemId }
    if (item == null) { LaunchedEffect(Unit) { onClose() }; return }
    val pages = (item.pageCount ?: 1).coerceAtLeast(1)
    var page by remember { mutableIntStateOf(0) }
    var e by remember(page) { mutableStateOf(EditState()) }
    val undo = remember(page) { mutableStateListOf<EditState>() }
    fun commit(n: EditState) { undo.add(e); if (undo.size > 40) undo.removeAt(0); e = n }
    var tool by remember { mutableStateOf(Tool.CROP) }
    var saving by remember { mutableStateOf(false) }
    var askDiscard by remember { mutableStateOf(false) }
    var textDialog by remember { mutableStateOf(false) }
    var selectedText by remember(page) { mutableIntStateOf(-1) }
    var ink by remember { mutableIntStateOf(inks[2]) }
    var penWidth by remember { mutableStateOf(0.012f) }

    val src by produceState<Bitmap?>(null, item.uri, page) { value = null; value = vm.loadForEdit(item, page, 1400) }
    val oriented by produceState<Bitmap?>(null, src, e.rotation, e.flipH) {
        val s = src; value = if (s == null) null else withContext(Dispatchers.Default) { EditPipeline.orient(s, e) }
    }
    val cropped by produceState<Bitmap?>(null, oriented, e.cropL, e.cropT, e.cropR, e.cropB) {
        val o = oriented; value = if (o == null) null else withContext(Dispatchers.Default) { EditPipeline.crop(o, e) }
    }

    fun leave() { if (e.isEmpty) onClose() else askDiscard = true }
    BackHandler { leave() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.ed_title), maxLines = 1) },
                navigationIcon = { IconButton(onClick = { leave() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
                actions = {
                    IconButton(onClick = { undo.removeLastOrNull()?.let { e = it } }, enabled = undo.isNotEmpty()) { Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.ed_undo)) }
                    Button(onClick = { saving = true; vm.saveEdit(item, page, e) { saving = false; onClose() } }, enabled = !e.isEmpty && !saving && src != null,
                        modifier = Modifier.padding(end = 8.dp)) { Text(stringResource(R.string.ed_save)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                listOf(Tool.CROP to Icons.Outlined.Crop, Tool.TURN to Icons.Outlined.RotateRight, Tool.ADJUST to Icons.Outlined.Tune,
                    Tool.TEXT to Icons.Outlined.TextFields, Tool.DRAW to Icons.Outlined.Brush).forEach { (t, icon) ->
                    NavigationBarItem(selected = tool == t, onClick = { tool = t }, icon = { Icon(icon, null) },
                        label = { Text(stringResource(when (t) { Tool.CROP -> R.string.ed_crop; Tool.TURN -> R.string.ed_turn; Tool.ADJUST -> R.string.ed_adjust; Tool.TEXT -> R.string.ed_text; Tool.DRAW -> R.string.ed_draw }), maxLines = 1) })
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (pages > 1) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    IconButton(onClick = { page-- }, enabled = page > 0 && e.isEmpty) { Icon(Icons.Filled.ChevronLeft, null) }
                    Text(stringResource(R.string.ed_page, page + 1, pages), style = MaterialTheme.typography.labelLarge)
                    IconButton(onClick = { page++ }, enabled = page < pages - 1 && e.isEmpty) { Icon(Icons.Filled.ChevronRight, null) }
                }
            }

            // Work area.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(16.dp),
                contentAlignment = Alignment.Center) {
                val shown = if (tool == Tool.CROP) oriented else cropped
                if (shown == null) CircularProgressIndicator()
                else {
                    val ratio = shown.width.toFloat() / shown.height
                    Box(Modifier.wrapContentSize().aspectRatio(ratio)) {
                        Image(shown.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds,
                            colorFilter = if (e.hasColor) ColorFilter.colorMatrix(ColorMatrix(e.colorMatrix())) else null)
                        when (tool) {
                            Tool.CROP -> CropOverlay(e, onStart = { undo.add(e) }, onChange = { e = it })
                            else -> MarksOverlay(e, tool, ink, penWidth, selectedText,
                                onStroke = { commit(e.copy(strokes = e.strokes + it)) },
                                onMoveText = { x, y -> if (selectedText in e.texts.indices) commit(e.copy(texts = e.texts.toMutableList().also { l -> l[selectedText] = l[selectedText].copy(x = x, y = y) })) })
                        }
                    }
                }
            }

            // Tool panel.
            AnimatedContent(tool, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "tool") { t ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    when (t) {
                        Tool.CROP -> {
                            val o = oriented
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                val ratios = listOf(R.string.ed_ratio_free to 0f, R.string.ed_ratio_1_1 to 1f, R.string.ed_ratio_4_3 to 4f / 3f,
                                    R.string.ed_ratio_3_2 to 1.5f, R.string.ed_ratio_a4 to 210f / 297f)
                                ratios.forEach { (label, r) ->
                                    FilterChip(selected = false, onClick = {
                                        if (r == 0f || o == null) commit(e.copy(cropL = 0f, cropT = 0f, cropR = 1f, cropB = 1f))
                                        else {
                                            // Largest centred box with this shape, turned to match the picture.
                                            val want = if ((o.width > o.height) != (r > 1f) && r != 1f) 1f / r else r
                                            var wn = 1f; var hn = (o.width / want) / o.height
                                            if (hn > 1f) { hn = 1f; wn = (o.height * want) / o.width }
                                            commit(e.copy(cropL = (1 - wn) / 2, cropR = (1 + wn) / 2, cropT = (1 - hn) / 2, cropB = (1 + hn) / 2))
                                        }
                                    }, label = { Text(stringResource(label)) })
                                }
                            }
                            Hint(stringResource(R.string.ed_crop_hint))
                        }
                        Tool.TURN -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(onClick = { commit(e.copy(rotation = (e.rotation + 270) % 360, cropL = 0f, cropT = 0f, cropR = 1f, cropB = 1f)) }) {
                                    Icon(Icons.AutoMirrored.Filled.RotateLeft, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.ed_rotate_left)) }
                                FilledTonalButton(onClick = { commit(e.copy(rotation = (e.rotation + 90) % 360, cropL = 0f, cropT = 0f, cropR = 1f, cropB = 1f)) }) {
                                    Icon(Icons.AutoMirrored.Filled.RotateRight, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.ed_rotate_right)) }
                            }
                            FilledTonalButton(onClick = { commit(e.copy(flipH = !e.flipH, cropL = 0f, cropT = 0f, cropR = 1f, cropB = 1f)) }) {
                                Icon(Icons.Outlined.Flip, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.ed_flip)) }
                        }
                        Tool.ADJUST -> {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                val presets = listOf(
                                    R.string.ed_pre_none to EditState(),
                                    R.string.ed_pre_doc to EditState(brightness = 0.18f, contrast = 0.45f, saturation = -1f),
                                    R.string.ed_pre_bw to EditState(saturation = -1f, contrast = 0.1f),
                                    R.string.ed_pre_vivid to EditState(saturation = 0.35f, contrast = 0.12f),
                                    R.string.ed_pre_soft to EditState(brightness = 0.08f, contrast = -0.12f, warmth = 0.3f),
                                )
                                presets.forEach { (label, p) ->
                                    val on = e.brightness == p.brightness && e.contrast == p.contrast && e.saturation == p.saturation && e.warmth == p.warmth
                                    FilterChip(selected = on, onClick = { commit(e.copy(brightness = p.brightness, contrast = p.contrast, saturation = p.saturation, warmth = p.warmth)) },
                                        label = { Text(stringResource(label)) })
                                }
                            }
                            EdSlider(stringResource(R.string.adj_brightness), e.brightness, { undo.add(e) }) { e = e.copy(brightness = it) }
                            EdSlider(stringResource(R.string.adj_contrast), e.contrast, { undo.add(e) }) { e = e.copy(contrast = it) }
                            EdSlider(stringResource(R.string.adj_saturation), e.saturation, { undo.add(e) }) { e = e.copy(saturation = it) }
                            EdSlider(stringResource(R.string.ed_warmth), e.warmth, { undo.add(e) }) { e = e.copy(warmth = it) }
                        }
                        Tool.TEXT -> {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(onClick = { textDialog = true }) { Icon(Icons.Filled.Add, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.ed_text_add)) }
                                if (selectedText in e.texts.indices) {
                                    IconButton(onClick = { commit(e.copy(texts = e.texts.filterIndexed { i, _ -> i != selectedText })); selectedText = -1 }) {
                                        Icon(Icons.Outlined.Delete, stringResource(R.string.remove)) }
                                }
                            }
                            InkRow(ink) { c -> ink = c; if (selectedText in e.texts.indices) commit(e.copy(texts = e.texts.toMutableList().also { l -> l[selectedText] = l[selectedText].copy(color = c) })) }
                            if (selectedText in e.texts.indices) {
                                val sz = e.texts[selectedText].size
                                Text(stringResource(R.string.ed_text_size), style = MaterialTheme.typography.labelMedium)
                                Slider(sz, onValueChange = { v -> e = e.copy(texts = e.texts.toMutableList().also { l -> l[selectedText] = l[selectedText].copy(size = v) }) },
                                    valueRange = 0.02f..0.2f)
                            }
                            Hint(stringResource(R.string.ed_text_hint))
                        }
                        Tool.DRAW -> {
                            InkRow(ink) { ink = it }
                            Text(stringResource(R.string.ed_pen_width), style = MaterialTheme.typography.labelMedium)
                            Slider(penWidth, { penWidth = it }, valueRange = 0.004f..0.05f)
                            Hint(stringResource(R.string.ed_draw_hint))
                        }
                    }
                }
            }
        }
    }

    if (saving) {
        AlertDialog(onDismissRequest = {}, confirmButton = {}, title = { Text(stringResource(R.string.ed_saving)) },
            text = { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(28.dp)) } })
    }

    if (textDialog) {
        var txt by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { textDialog = false }, title = { Text(stringResource(R.string.ed_text_add)) },
            text = { OutlinedTextField(txt, { txt = it }, label = { Text(stringResource(R.string.ed_text)) }, minLines = 1, maxLines = 4) },
            confirmButton = { TextButton(onClick = {
                if (txt.isNotBlank()) { commit(e.copy(texts = e.texts + TextMark(txt.trim(), 0.5f, 0.5f, 0.06f, ink))); selectedText = e.texts.size - 1 }
                textDialog = false
            }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton(onClick = { textDialog = false }) { Text(stringResource(R.string.cancel)) } })
    }

    if (askDiscard) {
        AlertDialog(onDismissRequest = { askDiscard = false }, title = { Text(stringResource(R.string.ed_discard_title)) },
            text = { Text(stringResource(R.string.ed_discard_sub)) },
            confirmButton = { TextButton(onClick = { askDiscard = false; onClose() }) { Text(stringResource(R.string.ed_discard)) } },
            dismissButton = { TextButton(onClick = { askDiscard = false }) { Text(stringResource(R.string.ed_keep)) } })
    }
}

/** Crop frame with four corner handles; dragging inside moves the frame. */
@Composable
private fun CropOverlay(e: EditState, onStart: () -> Unit, onChange: (EditState) -> Unit) {
    val start by rememberUpdatedState(onStart)
    val change by rememberUpdatedState(onChange)
    var handle by remember { mutableIntStateOf(-1) }
    var cur by remember { mutableStateOf(e) }
    cur = e
    val accent = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxSize().pointerInput(Unit) {
        detectDragGestures(
            onDragStart = { p ->
                val w = size.width.toFloat(); val h = size.height.toFloat()
                val corners = listOf(Offset(cur.cropL * w, cur.cropT * h), Offset(cur.cropR * w, cur.cropT * h), Offset(cur.cropL * w, cur.cropB * h), Offset(cur.cropR * w, cur.cropB * h))
                val near = corners.indices.minByOrNull { (corners[it] - p).getDistance() }!!
                handle = if ((corners[near] - p).getDistance() < 48.dp.toPx()) near else 4
                start()
            },
            onDrag = { ch, d ->
                ch.consume()
                val dx = d.x / size.width; val dy = d.y / size.height
                val m = 0.05f
                var (l, t, r, b) = listOf(cur.cropL, cur.cropT, cur.cropR, cur.cropB)
                when (handle) {
                    0 -> { l = (l + dx).coerceIn(0f, r - m); t = (t + dy).coerceIn(0f, b - m) }
                    1 -> { r = (r + dx).coerceIn(l + m, 1f); t = (t + dy).coerceIn(0f, b - m) }
                    2 -> { l = (l + dx).coerceIn(0f, r - m); b = (b + dy).coerceIn(t + m, 1f) }
                    3 -> { r = (r + dx).coerceIn(l + m, 1f); b = (b + dy).coerceIn(t + m, 1f) }
                    else -> {
                        val mx = dx.coerceIn(-l, 1f - r); val my = dy.coerceIn(-t, 1f - b)
                        l += mx; r += mx; t += my; b += my
                    }
                }
                cur = cur.copy(cropL = l, cropT = t, cropR = r, cropB = b)
                change(cur)
            },
        )
    }) {
        val l = e.cropL * size.width; val t = e.cropT * size.height; val r = e.cropR * size.width; val b = e.cropB * size.height
        val shade = Color.Black.copy(alpha = 0.45f)
        drawRect(shade, Offset.Zero, Size(size.width, t))
        drawRect(shade, Offset(0f, b), Size(size.width, size.height - b))
        drawRect(shade, Offset(0f, t), Size(l, b - t))
        drawRect(shade, Offset(r, t), Size(size.width - r, b - t))
        drawRect(Color.White, Offset(l, t), Size(r - l, b - t), style = DrawStroke(2.dp.toPx()))
        // Rule of thirds, faint.
        for (i in 1..2) {
            drawLine(Color.White.copy(alpha = 0.35f), Offset(l + (r - l) * i / 3, t), Offset(l + (r - l) * i / 3, b), 1.dp.toPx())
            drawLine(Color.White.copy(alpha = 0.35f), Offset(l, t + (b - t) * i / 3), Offset(r, t + (b - t) * i / 3), 1.dp.toPx())
        }
        listOf(Offset(l, t), Offset(r, t), Offset(l, b), Offset(r, b)).forEach {
            drawCircle(Color.White, 9.dp.toPx(), it); drawCircle(accent, 6.dp.toPx(), it)
        }
    }
}

/** Shows the drawings and text, and takes new strokes (draw tool) or text moves (text tool). */
@Composable
private fun MarksOverlay(e: EditState, tool: Tool, ink: Int, penWidth: Float, selected: Int, onStroke: (Stroke) -> Unit, onMoveText: (Float, Float) -> Unit) {
    val stroke by rememberUpdatedState(onStroke)
    val moveText by rememberUpdatedState(onMoveText)
    var live by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    val input = when (tool) {
        Tool.DRAW -> Modifier.pointerInput(ink, penWidth) {
            detectDragGestures(
                onDragStart = { p -> live = listOf(p.x / size.width to p.y / size.height) },
                onDrag = { ch, _ -> ch.consume(); val p = ch.position; live = live + ((p.x / size.width).coerceIn(0f, 1f) to (p.y / size.height).coerceIn(0f, 1f)) },
                onDragEnd = { if (live.isNotEmpty()) stroke(Stroke(live, ink, penWidth)); live = emptyList() },
                onDragCancel = { live = emptyList() },
            )
        }.pointerInput(ink, penWidth, "tap") {
            detectTapGestures { p -> stroke(Stroke(listOf(p.x / size.width to p.y / size.height), ink, penWidth)) }
        }
        Tool.TEXT -> Modifier.pointerInput(selected) {
            detectTapGestures { p -> moveText(p.x / size.width, p.y / size.height) }
        }
        else -> Modifier
    }
    Canvas(Modifier.fillMaxSize().then(input)) {
        val w = size.width.toInt(); val h = size.height.toInt()
        val shownState = if (live.isEmpty()) e else e.copy(strokes = e.strokes + Stroke(live, ink, penWidth))
        drawIntoCanvas { EditPipeline.drawMarks(it.nativeCanvas, w, h, shownState) }
        if (tool == Tool.TEXT && selected in e.texts.indices) {
            val t = e.texts[selected]
            val s = t.size * size.width
            drawRect(Color.White, Offset(t.x * size.width - s * 2, t.y * size.height - s * 0.8f), Size(s * 4, s * 1.6f), style = DrawStroke(1.5.dp.toPx()))
        }
    }
}

@Composable
private fun InkRow(selected: Int, onPick: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        inks.forEach { c ->
            val on = c == selected
            Box(Modifier.size(32.dp).clip(CircleShape).background(Color(c))
                .border(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape)
                .clickable { onPick(c) })
        }
    }
}

@Composable
private fun EdSlider(label: String, value: Float, onStart: () -> Unit, onChange: (Float) -> Unit) {
    var dragging by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(96.dp), style = MaterialTheme.typography.bodyMedium)
        Slider(value, onValueChange = { if (!dragging) { onStart(); dragging = true }; onChange(if (abs(it) < 0.03f) 0f else it) },
            onValueChangeFinished = { dragging = false }, valueRange = -1f..1f, modifier = Modifier.weight(1f))
        Text("%+d".format((value * 100).toInt()), Modifier.width(44.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
