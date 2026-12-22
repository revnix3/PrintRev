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
import androidx.compose.foundation.layout.heightIn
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
import com.printrev.core.model.LineStyle
import com.printrev.core.model.SignDate
import com.printrev.core.model.TemplateStyle
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.printrev.core.model.MediaSize
import com.printrev.core.model.PaperSizes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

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
private fun templateBitmap(kind: String, paper: MediaSize, spacing: Double, rtl: Boolean, widthPx: Int,
                           style: TemplateStyle = TemplateStyle(), logo: Bitmap? = null, sign: Bitmap? = null) =
    produceState<Bitmap?>(null, kind, paper, spacing, rtl, widthPx, style, logo, sign) {
        value = withContext(Dispatchers.Default) {
            val h = Templates.previewHeight(widthPx, paper.widthMm, paper.heightMm)
            Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888).also { b ->
                val c = Canvas(b); c.drawColor(android.graphics.Color.WHITE)
                Templates.draw(c, kind, widthPx, h, paper.widthMm, paper.heightMm, spacing, rtl, style, 0, logo, sign)
            }
        }
    }

/** Line colours offered for ready-made pages: soft grey (default), then inks that print well. */
private val lineColors = listOf(0, 0xFF6E6A64.toInt(), 0xFF7FA7D9.toInt(), 0xFF1E5AC8.toInt(), 0xFFE58A99.toInt(), 0xFFC8102E.toInt(),
    0xFF8CC0A0.toInt(), 0xFF9A7BC4.toInt(), 0xFFC9A36B.toInt())

@Composable
private fun loadedImage(uri: String?) = produceState<Bitmap?>(null, uri) {
    value = uri?.let { u -> withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(Uri.parse(u).path) }.getOrNull() } }
}

@Composable
fun TemplatesScreen(vm: AppViewModel, onClose: () -> Unit) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var kind by rememberSaveable { mutableStateOf(Templates.LINED) }
    var paperIdx by rememberSaveable { mutableIntStateOf(0) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    // Each kind keeps its own look and spacing.
    val style = settings.templateStyles[kind] ?: TemplateStyle()
    fun setStyle(f: (TemplateStyle) -> TemplateStyle) = vm.setTemplateStyle(kind, f(vm.settings.value.templateStyles[kind] ?: TemplateStyle()))
    val spacing = style.spacingMm.takeIf { it > 0 && it in Templates.spacings(kind) } ?: Templates.spacings(kind).firstOrNull() ?: 0.0
    var pages by rememberSaveable { mutableIntStateOf(1) }
    val paper = templatePapers[paperIdx]
    val logo by loadedImage(style.logoUri)
    val signRaw by loadedImage(style.signatureUri)
    val sign by produceState<Bitmap?>(null, signRaw, style.signInk, style.signCutOut) {
        value = signRaw?.let { r -> withContext(Dispatchers.Default) { com.printrev.app.render.StampPainter.cutOut(r, style.signInk, style.signCutOut) } }
    }
    val scope = rememberCoroutineScope()
    var picking by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val which = picking; picking = null
        if (uri != null && which != null) scope.launch {
            val kept = vm.keepTemplateImage(uri, which) ?: return@launch
            setStyle { if (which == "logo") it.copy(logoUri = kept) else it.copy(signatureUri = kept) }
        }
    }
    fun pick(which: String) { picking = which; picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    SubPage(stringResource(R.string.tpl_title), onClose, bottomBar = {
        // The add button stays in reach while the options scroll.
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Button(onClick = { vm.addTemplate(kind, paper, spacing, pages, rtl, style); onClose() },
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp).height(52.dp)) {
                Icon(Icons.Filled.Add, null); Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.tpl_add) + " · " + templateName(kind) + " × " + pages)
            }
        }
    }, pinned = {
        val big by templateBitmap(kind, paper, spacing, rtl, 900, style, logo, sign)
        val tall = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.34f).dp
        Crossfade(big, label = "tpl") { b ->
            Box(Modifier.heightIn(max = tall).aspectRatio((paper.widthMm / paper.heightMm).toFloat(), matchHeightConstraintsFirst = true)
                .shadow(6.dp, MaterialTheme.shapes.extraSmall).background(androidx.compose.ui.graphics.Color.White)) {
                if (b != null) Image(b.asImageBitmap(), templateName(kind), Modifier.fillMaxWidth())
            }
        }
    }) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
            items(Templates.all) { k ->
                val ks = settings.templateStyles[k] ?: TemplateStyle()
                val thumb by templateBitmap(k, PaperSizes.A4, ks.spacingMm.takeIf { it > 0 } ?: Templates.spacings(k).firstOrNull() ?: 0.0, rtl, 180,
                    ks.copy(header = "", footer = "", logoUri = null, signatureUri = null, signLine = false, signName = "", signRole = "", signDate = SignDate.NONE))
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
                    FilterChip(selected = s == spacing, onClick = { setStyle { it.copy(spacingMm = s) } },
                        label = { Text(stringResource(R.string.tpl_mm, if (s % 1.0 == 0.0) s.toInt().toString() else s.toString())) })
                }
            }
        }

        SectionTitle(stringResource(R.string.tpl_look))
        ColorDots(lineColors, style.color) { col -> setStyle { it.copy(color = col) } }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(R.string.tpl_w_thin to 0.6f, R.string.tpl_w_normal to 1f, R.string.tpl_w_bold to 1.8f).forEach { (l, v) ->
                FilterChip(selected = style.weight == v, onClick = { setStyle { it.copy(weight = v) } }, label = { Text(stringResource(l)) })
            }
            LineStyle.entries.forEach { ls ->
                FilterChip(selected = style.line == ls, onClick = { setStyle { it.copy(line = ls) } }, label = {
                    Text(stringResource(when (ls) { LineStyle.SOLID -> R.string.tpl_ls_solid; LineStyle.DASHED -> R.string.tpl_ls_dashed; LineStyle.DOTTED -> R.string.tpl_ls_dotted }))
                })
            }
        }

        SectionTitle(stringResource(R.string.tpl_extras))
        var header by remember(kind) { mutableStateOf(style.header) }
        var footer by remember(kind) { mutableStateOf(style.footer) }
        OutlinedTextField(header, { header = it; setStyle { s -> s.copy(header = it.take(80)) } }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.tpl_header)) }, singleLine = true)
        OutlinedTextField(footer, { footer = it; setStyle { s -> s.copy(footer = it.take(80)) } }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.tpl_footer)) }, singleLine = true)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.tpl_page_numbers), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(style.pageNumbers, { v -> setStyle { it.copy(pageNumbers = v) } })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ImageSlot(stringResource(R.string.tpl_logo), logo, Modifier.weight(1f), onPick = { pick("logo") }, onClear = { setStyle { it.copy(logoUri = null) } })
            ImageSlot(stringResource(R.string.tpl_signature), sign, Modifier.weight(1f), onPick = { pick("signature") }, onClear = { setStyle { it.copy(signatureUri = null) } })
        }
        if (style.logoUri != null) LabeledSlider(stringResource(R.string.tpl_logo_size), stringResource(R.string.tpl_mm, style.logoMm.roundToInt().toString()), style.logoMm, 10f..100f) { v -> setStyle { it.copy(logoMm = v) } }
        Note(stringResource(R.string.tpl_extras_note))
        SignatureDetails(style, ::setStyle)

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

/** How the signature looks and what is written with it. */
@Composable
private fun SignatureDetails(st: TemplateStyle, set: ((TemplateStyle) -> TemplateStyle) -> Unit) {
    SectionTitle(stringResource(R.string.sg_details))
    @Composable fun mm(v: Float) = stringResource(R.string.tpl_mm, v.roundToInt().toString())
    var name by remember { mutableStateOf(st.signName) }
    var role by remember { mutableStateOf(st.signRole) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(name, { name = it.take(60); set { s -> s.copy(signName = name) } }, Modifier.weight(1f), label = { Text(stringResource(R.string.sg_name)) }, singleLine = true)
        OutlinedTextField(role, { role = it.take(60); set { s -> s.copy(signRole = role) } }, Modifier.weight(1f), label = { Text(stringResource(R.string.sg_role)) }, singleLine = true)
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(st.signLine, { set { it.copy(signLine = !it.signLine) } }, label = { Text(stringResource(R.string.sg_line)) })
        FilterChip(st.signDate == SignDate.TODAY, { set { it.copy(signDate = if (it.signDate == SignDate.TODAY) SignDate.NONE else SignDate.TODAY) } }, label = { Text(stringResource(R.string.sg_today)) })
        FilterChip(st.signDate == SignDate.BLANK, { set { it.copy(signDate = if (it.signDate == SignDate.BLANK) SignDate.NONE else SignDate.BLANK) } }, label = { Text(stringResource(R.string.sg_blank_date)) })
    }
    if (!st.hasSignature) return
    LabeledSlider(stringResource(R.string.wm_size), mm(st.signMm), st.signMm, 15f..120f) { v -> set { it.copy(signMm = v) } }
    LabeledSlider(stringResource(R.string.sg_across), "${(st.signX * 100).roundToInt()}%", st.signX, 0f..1f) { v -> set { it.copy(signX = v) } }
    LabeledSlider(stringResource(R.string.sg_up), mm(st.signBottomMm), st.signBottomMm, 4f..240f) { v -> set { it.copy(signBottomMm = v) } }
    if (st.signatureUri != null) {
        LabeledSlider(stringResource(R.string.wm_strength), "${(st.signOpacity * 100).roundToInt()}%", st.signOpacity, 0.1f..1f) { v -> set { it.copy(signOpacity = v) } }
        Text(stringResource(R.string.sg_ink), style = MaterialTheme.typography.bodyMedium)
        ColorDots(listOf(0, 0xFF111114.toInt(), 0xFF1B3F95.toInt(), 0xFF1E5AC8.toInt(), 0xFFC8102E.toInt(), 0xFF2E7D4F.toInt()), st.signInk) { col -> set { it.copy(signInk = col) } }
        SwitchRow(stringResource(R.string.sg_cut), st.signCutOut, sub = stringResource(R.string.sg_cut_sub)) { v -> set { it.copy(signCutOut = v) } }
    }
}

/** A small tile for a logo or a signature: shows the picture, or a button to add one. */
@Composable
private fun ImageSlot(label: String, image: Bitmap?, modifier: Modifier, onPick: () -> Unit, onClear: () -> Unit) {
    Surface(onClick = onPick, modifier = modifier, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().height(56.dp).clip(MaterialTheme.shapes.small).background(Color.White), contentAlignment = Alignment.Center) {
                if (image != null) Image(image.asImageBitmap(), label, Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit)
                else Icon(Icons.Outlined.AddPhotoAlternate, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                if (image != null) IconButton(onClick = onClear, modifier = Modifier.size(32.dp)) { Icon(Icons.Outlined.Close, stringResource(R.string.remove)) }
            }
        }
    }
}
