package com.printrev.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.printrev.app.R
import com.printrev.app.render.Templates
import com.printrev.core.model.MediaSize
import com.printrev.core.model.PaperSizes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val templatePapers = listOf(PaperSizes.A4, PaperSizes.LETTER, PaperSizes.A5)

@Composable
private fun templateName(kind: String) = stringResource(when (kind) {
    Templates.LINED -> R.string.tpl_lined
    Templates.CHECKLIST -> R.string.tpl_checklist
    Templates.WEEKLY -> R.string.tpl_weekly
    Templates.HANDWRITING -> R.string.tpl_handwriting
    Templates.GRAPH -> R.string.tpl_graph
    Templates.DOTS -> R.string.tpl_dots
    Templates.ISOMETRIC -> R.string.tpl_iso
    Templates.RULER_FRAME -> R.string.tpl_ruler
    Templates.MUSIC -> R.string.tpl_music
    else -> R.string.tpl_cornell
})

/** Draws a template page into a small bitmap off the main thread. */
@Composable
private fun templateBitmap(kind: String, paper: MediaSize, spacing: Double, rtl: Boolean, widthPx: Int) =
    produceState<Bitmap?>(null, kind, paper, spacing, rtl, widthPx) {
        value = withContext(Dispatchers.Default) {
            val h = Templates.previewHeight(widthPx, paper.widthMm, paper.heightMm)
            Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888).also { b ->
                val c = Canvas(b); c.drawColor(android.graphics.Color.WHITE)
                Templates.draw(c, kind, widthPx, h, paper.widthMm, paper.heightMm, spacing, rtl)
            }
        }
    }

@Composable
fun TemplatesScreen(vm: AppViewModel, onClose: () -> Unit) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var kind by rememberSaveable { mutableStateOf(Templates.LINED) }
    var paperIdx by rememberSaveable { mutableIntStateOf(0) }
    var spacing by rememberSaveable(kind) { mutableStateOf(Templates.spacings(kind).firstOrNull() ?: 0.0) }
    var pages by rememberSaveable { mutableIntStateOf(1) }
    val paper = templatePapers[paperIdx]

    SubPage(stringResource(R.string.tpl_title), onClose, bottomBar = {
        // The add button stays in reach while the options scroll.
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Button(onClick = { vm.addTemplate(kind, paper, spacing, pages, rtl); onClose() },
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp).height(52.dp)) {
                Icon(Icons.Filled.Add, null); Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.tpl_add) + " · " + templateName(kind) + " × " + pages)
            }
        }
    }) {
        // Large preview of the chosen page.
        val big by templateBitmap(kind, paper, spacing, rtl, 900)
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            Crossfade(big, label = "tpl") { b ->
                Box(Modifier.fillMaxWidth(0.5f).aspectRatio((paper.widthMm / paper.heightMm).toFloat())
                    .shadow(6.dp, MaterialTheme.shapes.extraSmall).background(androidx.compose.ui.graphics.Color.White)) {
                    if (b != null) Image(b.asImageBitmap(), templateName(kind), Modifier.fillMaxWidth())
                }
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
            items(Templates.all) { k ->
                val thumb by templateBitmap(k, PaperSizes.A4, Templates.spacings(k).firstOrNull() ?: 0.0, rtl, 180)
                val selected = k == kind
                Surface(
                    onClick = { kind = k }, shape = MaterialTheme.shapes.medium,
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                ) {
                    Column(Modifier.padding(8.dp).width(76.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.width(60.dp).aspectRatio(210f / 297f).clip(MaterialTheme.shapes.extraSmall)
                            .background(androidx.compose.ui.graphics.Color.White)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.extraSmall)) {
                            thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxWidth()) }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(templateName(k), style = MaterialTheme.typography.labelMedium, maxLines = 2, textAlign = TextAlign.Center)
                    }
                }
            }
        }

        val spacings = Templates.spacings(kind)
        if (spacings.isNotEmpty()) {
            SectionTitle(stringResource(R.string.tpl_spacing))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                spacings.sorted().forEach { s ->
                    FilterChip(selected = s == spacing, onClick = { spacing = s },
                        label = { Text(stringResource(R.string.tpl_mm, if (s % 1.0 == 0.0) s.toInt().toString() else s.toString())) })
                }
            }
        }

        SectionTitle(stringResource(R.string.tpl_paper))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            templatePapers.forEachIndexed { i, p -> FilterChip(selected = i == paperIdx, onClick = { paperIdx = i }, label = { Text(paperLabel(p)) }) }
        }

        SectionTitle(stringResource(R.string.tpl_pages))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(1, 5, 10, 20).forEach { n -> FilterChip(selected = pages == n, onClick = { pages = n }, label = { Text(n.toString()) }) }
        }

        Note(stringResource(R.string.tpl_note))
    }
}
