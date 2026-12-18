package com.printrev.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.West
import androidx.compose.material.icons.filled.East
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.printrev.app.R
import com.printrev.core.model.PrintSettings
import kotlin.math.roundToInt

/**
 * Full-screen editor for hand placement. Pinch to zoom and drag to move; the buttons do the same in
 * fixed steps, so it also works with a mouse or on an emulator. The sheet preview is re-rendered by
 * the settings screen as [s] changes.
 */
@Composable
fun PlacementEditor(s: PrintSettings, preview: Bitmap?, onChange: (PrintSettings) -> Unit, onDone: () -> Unit) {
    val current by rememberUpdatedState(s)
    val change by rememberUpdatedState(onChange)
    var step by remember { mutableIntStateOf(5) }

    // Sheet size in mm, turned the same way as the rendered preview.
    val landscape = preview != null && preview.width > preview.height
    val sheetW = if (landscape == s.media.isLandscapeShaped) s.media.widthMm else s.media.heightMm
    val sheetH = if (landscape == s.media.isLandscapeShaped) s.media.heightMm else s.media.widthMm

    fun set(zoom: Double = current.placeZoom, dx: Double = current.placeOffsetXmm, dy: Double = current.placeOffsetYmm) =
        change(current.copy(placeZoom = zoom.coerceIn(0.2, 5.0), placeOffsetXmm = dx.coerceIn(-sheetW, sheetW), placeOffsetYmm = dy.coerceIn(-sheetH, sheetH)))

    Dialog(onDismissRequest = onDone, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
                    Text(stringResource(R.string.place_title), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.place_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                // The sheet. Gestures are read on the sheet box so pixels map straight to millimetres.
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(20.dp),
                    contentAlignment = Alignment.Center) {
                    val ratio = (sheetW / sheetH).toFloat()
                    val density = LocalDensity.current
                    val boxW = with(density) { maxWidth.toPx() }
                    val boxH = with(density) { maxHeight.toPx() }
                    val shownW = if (boxW / boxH > ratio) boxH * ratio else boxW
                    val mmPerPx = sheetW / shownW
                    Box(Modifier.wrapContentSize().aspectRatio(ratio).shadow(6.dp).background(Color.White)
                        .pointerInput(mmPerPx) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                set(zoom = current.placeZoom * zoom,
                                    dx = current.placeOffsetXmm + pan.x * mmPerPx,
                                    dy = current.placeOffsetYmm + pan.y * mmPerPx)
                            }
                        }) {
                        preview?.let { Image(it.asImageBitmap(), stringResource(R.string.preview), Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                    }
                }

                // Readout and fine controls.
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.place_state, (s.placeZoom * 100).roundToInt(), s.placeOffsetXmm.roundToInt(), s.placeOffsetYmm.roundToInt()),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalIconButton(onClick = { set(zoom = current.placeZoom - 0.05) }) { Icon(Icons.Filled.ZoomOut, stringResource(R.string.place_zoom_out)) }
                        FilledTonalIconButton(onClick = { set(zoom = current.placeZoom + 0.05) }) { Icon(Icons.Filled.ZoomIn, stringResource(R.string.place_zoom_in)) }
                        Spacer(Modifier.width(6.dp))
                        listOf(1, 5).forEach { n -> FilterChip(selected = step == n, onClick = { step = n }, label = { Text(stringResource(R.string.tpl_mm, n.toString())) }) }
                        Spacer(Modifier.weight(1f))
                        FilledTonalIconButton(onClick = { set(zoom = 1.0, dx = 0.0, dy = 0.0) }) { Icon(Icons.Filled.CenterFocusStrong, stringResource(R.string.place_reset)) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        // Arrows describe where the page goes on the sheet, so they do not flip in right-to-left layouts.
                        FilledTonalIconButton(onClick = { set(dx = current.placeOffsetXmm - step) }) { Icon(Icons.Filled.West, null) }
                        FilledTonalIconButton(onClick = { set(dy = current.placeOffsetYmm - step) }) { Icon(Icons.Filled.ArrowUpward, null) }
                        FilledTonalIconButton(onClick = { set(dy = current.placeOffsetYmm + step) }) { Icon(Icons.Filled.ArrowDownward, null) }
                        FilledTonalIconButton(onClick = { set(dx = current.placeOffsetXmm + step) }) { Icon(Icons.Filled.East, null) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { set(zoom = 1.0, dx = 0.0, dy = 0.0) }, Modifier.weight(1f).height(50.dp)) { Text(stringResource(R.string.place_reset)) }
                        Button(onClick = onDone, Modifier.weight(1f).height(50.dp)) { Text(stringResource(R.string.place_done)) }
                    }
                }
            }
        }
    }
}
