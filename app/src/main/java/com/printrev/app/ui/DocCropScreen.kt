package com.printrev.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CenterFocusWeak
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.printrev.app.R
import com.printrev.app.scan.DocCapture
import com.printrev.app.scan.DocScan
import com.printrev.core.scan.DocFilter
import com.printrev.core.scan.Pt
import com.printrev.core.scan.Quad
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Checks a camera photo before it joins the stack: the detected page corners can be dragged to the
 * paper's edges, and a look (original, document, grey, black and white) chosen with a live preview.
 */
@Composable
fun DocCropDialog(
    capture: DocCapture,
    onFilter: (DocFilter) -> Unit,
    onKeep: (Quad) -> Unit,
    onRetake: () -> Unit,
    onCancel: () -> Unit,
) {
    var quad by remember(capture.path) { mutableStateOf(capture.quad) }
    var showResult by remember(capture.path) { mutableStateOf(false) }
    val photo by produceState<Bitmap?>(null, capture.path) { value = withContext(Dispatchers.IO) { DocScan.preview(capture, 1400) } }
    // The cleaned page, re-rendered a moment after the corners or the look stop changing.
    val result by produceState<Bitmap?>(null, showResult, quad, capture.filter) {
        if (!showResult) { value = null; return@produceState }
        delay(150)
        value = withContext(Dispatchers.Default) { runCatching { DocScan.render(capture, quad, capture.filter, 900) }.getOrNull() }
    }

    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, stringResource(R.string.cancel)) }
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.doc_title), style = MaterialTheme.typography.titleLarge)
                        Text(
                            stringResource(if (capture.detected) R.string.doc_found else R.string.doc_not_found),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { showResult = !showResult }) {
                        Icon(if (showResult) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            stringResource(if (showResult) R.string.doc_edit_corners else R.string.doc_preview))
                    }
                }

                Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    val p = photo
                    when {
                        p == null -> CircularProgressIndicator()
                        showResult -> {
                            val r = result
                            if (r == null) CircularProgressIndicator()
                            else Image(r.asImageBitmap(), stringResource(R.string.doc_preview), Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                        }
                        else -> CornerEditor(p, quad) { quad = it }
                    }
                }

                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (f in DocFilter.entries) {
                        FilterChip(selected = capture.filter == f, onClick = { onFilter(f) }, label = { Text(filterLabel(f)) })
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(onClick = onRetake) {
                        Icon(Icons.Outlined.PhotoCamera, null)
                        Spacer(Modifier.padding(start = 6.dp))
                        Text(stringResource(R.string.doc_retake))
                    }
                    IconButton(onClick = { quad = if (quad == Quad.full()) capture.quad else Quad.full() }) {
                        Icon(Icons.Outlined.CenterFocusWeak, stringResource(R.string.doc_whole_photo))
                    }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { onKeep(quad.ordered()) }, enabled = quad.ordered().isConvex) { Text(stringResource(R.string.doc_keep)) }
                }
            }
        }
    }
}

@Composable
internal fun filterLabel(f: DocFilter): String = stringResource(when (f) {
    DocFilter.ORIGINAL -> R.string.doc_f_original
    DocFilter.DOCUMENT -> R.string.doc_f_document
    DocFilter.GRAY -> R.string.doc_f_gray
    DocFilter.BW -> R.string.doc_f_bw
    DocFilter.MAGIC -> R.string.doc_f_magic
})

/** The photo with the page outline and four round handles that follow the finger. */
@Composable
internal fun CornerEditor(photo: Bitmap, quad: Quad, onChange: (Quad) -> Unit) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    var dragging by remember { mutableIntStateOf(-1) }
    val density = LocalDensity.current
    val touch = with(density) { 48.dp.toPx() }
    val handle = with(density) { 11.dp.toPx() }
    val line = with(density) { 2.dp.toPx() }
    val accent = MaterialTheme.colorScheme.primary
    val current by androidx.compose.runtime.rememberUpdatedState(quad)

    Box(
        Modifier.aspectRatio(photo.width.toFloat() / photo.height)
            .onSizeChanged { size = it }
            .pointerInput(photo) {
                detectDragGestures(
                    onDragStart = { at ->
                        val pts = current.points.map { Offset((it.x * size.width).toFloat(), (it.y * size.height).toFloat()) }
                        val nearest = pts.indices.minBy { (pts[it] - at).getDistance() }
                        dragging = if ((pts[nearest] - at).getDistance() <= touch) nearest else -1
                    },
                    onDragEnd = { dragging = -1 },
                    onDragCancel = { dragging = -1 },
                    onDrag = { change, amount ->
                        if (dragging < 0 || size.width == 0) return@detectDragGestures
                        change.consume()
                        val pts = current.points.toMutableList()
                        val p = pts[dragging]
                        pts[dragging] = Pt(
                            (p.x + amount.x / size.width).coerceIn(0.0, 1.0),
                            (p.y + amount.y / size.height).coerceIn(0.0, 1.0),
                        )
                        onChange(Quad(pts[0], pts[1], pts[2], pts[3]))
                    },
                )
            },
    ) {
        Image(photo.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        Canvas(Modifier.fillMaxSize()) {
            val pts = quad.points.map { Offset((it.x * size.width).toFloat(), (it.y * size.height).toFloat()) }
            // Dim what is outside the page.
            val outside = Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(androidx.compose.ui.geometry.Rect(0f, 0f, size.width.toFloat(), size.height.toFloat()))
                moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; close()
            }
            drawPath(outside, Color.Black.copy(alpha = 0.45f))
            val outline = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; close() }
            drawPath(outline, accent, style = Stroke(line))
            pts.forEachIndexed { i, o ->
                drawCircle(Color.White, handle + line, o)
                drawCircle(accent, if (i == dragging) handle * 1.25f else handle, o)
            }
        }
    }
}
