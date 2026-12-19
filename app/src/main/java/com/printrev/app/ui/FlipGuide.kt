package com.printrev.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.printrev.app.R

/**
 * A short looping picture of the manual two-sided step: the printed stack comes out, turns over like
 * a book page, and goes back into the rear tray blank side up. Tap to pause. The same words are in
 * the numbered steps under it, so the picture is a help, never the only instruction.
 */
@Composable
fun FlipGuide(modifier: Modifier = Modifier) {
    var paused by remember { mutableStateOf(false) }
    var frozen by remember { mutableFloatStateOf(0f) }
    val t = rememberInfiniteTransition(label = "flip")
    val running by t.animateFloat(0f, 1f, infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart), label = "t")
    val p = if (paused) frozen else running

    // 0.00-0.25 the stack waits in the output, printed side up ("1")
    // 0.25-0.55 it turns over like a book page (around its long edge)
    // 0.55-0.85 it rises into the rear tray, blank side towards you
    // 0.85-1.00 it rests in the tray
    val turn = ((p - 0.25f) / 0.30f).coerceIn(0f, 1f)
    val rise = ((p - 0.55f) / 0.30f).coerceIn(0f, 1f)
    val step = when { p < 0.25f -> 1; p < 0.55f -> 2; else -> 3 }
    val ease = { x: Float -> x * x * (3 - 2 * x) }

    val outline = MaterialTheme.colorScheme.outline
    val body = MaterialTheme.colorScheme.surfaceContainerHighest
    val accent = MaterialTheme.colorScheme.primary
    val paper = MaterialTheme.colorScheme.surface
    val desc = stringResource(R.string.dx_flip_anim_desc)

    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow)
        .clickable { if (!paused) frozen = running; paused = !paused }.padding(12.dp).semantics { contentDescription = desc },
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(170.dp), contentAlignment = Alignment.BottomCenter) {
            // Printer: body with the rear tray standing up at the back.
            Canvas(Modifier.fillMaxWidth().height(170.dp)) {
                val w = size.width; val h = size.height
                val bodyTop = h * 0.55f
                drawRoundRect(body, topLeft = Offset(w * 0.18f, bodyTop), size = androidx.compose.ui.geometry.Size(w * 0.64f, h * 0.38f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(18f, 18f))
                // rear tray guides
                drawLine(outline, Offset(w * 0.36f, h * 0.05f), Offset(w * 0.40f, bodyTop), strokeWidth = 5f, cap = StrokeCap.Round)
                drawLine(outline, Offset(w * 0.64f, h * 0.05f), Offset(w * 0.60f, bodyTop), strokeWidth = 5f, cap = StrokeCap.Round)
                // output slot
                drawLine(outline, Offset(w * 0.30f, h * 0.80f), Offset(w * 0.70f, h * 0.80f), strokeWidth = 4f, cap = StrokeCap.Round)
            }
            // The stack of paper.
            val y = (-18 - 112 * ease(rise)).dp
            val scale = 1f - 0.12f * ease(rise)
            Box(
                Modifier.offset(y = y).size(width = 70.dp, height = 92.dp)
                    .graphicsLayer {
                        rotationY = 180f * ease(turn)
                        cameraDistance = 12f * density
                        scaleX = scale; scaleY = scale
                    }
                    .clip(RoundedCornerShape(6.dp))
                    .background(paper)
                    .border(2.dp, if (step == 3) accent else outline, RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center,
            ) {
                val showingFront = ease(turn) < 0.5f
                if (showingFront) {
                    Text("1", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = accent)
                } else {
                    // Back of the sheet: blank (drawn mirrored back so nothing reads reversed).
                    Text(stringResource(R.string.dx_flip_blank), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.graphicsLayer { rotationY = 180f })
                }
            }
        }
        Text(
            stringResource(when (step) { 1 -> R.string.dx_flip_anim_1; 2 -> R.string.dx_flip_anim_2; else -> R.string.dx_flip_anim_3 }),
            style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp),
        )
        Text(stringResource(if (paused) R.string.dx_flip_anim_paused else R.string.dx_flip_anim_tap),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
