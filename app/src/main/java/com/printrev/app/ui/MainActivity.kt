package com.printrev.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.printrev.app.R

enum class Tab { QUEUE, SCAN, PRINTERS, TOOLS, SETTINGS }

/** Full-screen pages opened on top of the tabs. */
sealed class Page {
    data class JobSettings(val itemId: String?) : Page()
    object Duplex : Page()
    object Color : Page()
    object History : Page()
    object Templates : Page()
    data class Editor(val itemId: String) : Page()
}

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()
    private val scanVm: com.printrev.app.scan.ScanViewModel by viewModels()

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        if (savedInstanceState == null) handleShare(intent)
        setContent {
            val s by vm.settings.collectAsStateWithLifecycle()
            PrintRevTheme(s.theme) { App(vm, scanVm) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    /** Files shared from other apps go straight into the queue (copied, since share access is temporary). */
    @Suppress("DEPRECATION")
    private fun handleShare(intent: Intent?) {
        intent ?: return
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(
                if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM),
            )
            Intent.ACTION_SEND_MULTIPLE ->
                (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)) ?: emptyList()
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            else -> emptyList()
        }
        if (uris.isNotEmpty()) vm.addUris(uris, copy = true)
        else if (intent.action == Intent.ACTION_SEND) {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let { text ->
                val f = java.io.File(cacheDir, "shared_text_${System.currentTimeMillis()}.txt").apply { writeText(text) }
                vm.addUris(listOf(Uri.fromFile(f)), copy = true)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(vm: AppViewModel, scanVm: com.printrev.app.scan.ScanViewModel) {
    var tab by rememberSaveable { mutableStateOf(Tab.QUEUE) }
    var page by remember { mutableStateOf<Page?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val message by vm.message.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val duplex by vm.duplex.collectAsStateWithLifecycle()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(ctx.messageText(it.key, it.detail)); vm.consumeMessage() }
    }
    // A two-sided job in progress always comes back to its wizard.
    LaunchedEffect(duplex.active) { if (duplex.active && page == null) page = Page.Duplex }

    BackHandler(enabled = page != null) { page = null }

    // Pages slide in from the reading end (right in Arabic) and fade back to the tabs.
    AnimatedContent(
        targetState = page,
        contentKey = { it?.javaClass?.name ?: "tabs" },
        transitionSpec = {
            val dir = if (rtl) -1 else 1
            if (targetState != null && initialState == null) (slideInHorizontally(tween(260)) { dir * it / 6 } + fadeIn(tween(220))) togetherWith fadeOut(tween(120))
            else fadeIn(tween(220)) togetherWith (slideOutHorizontally(tween(220)) { dir * it / 6 } + fadeOut(tween(180)))
        },
        label = "pages",
    ) { p ->
        when (p) {
            is Page.JobSettings -> JobSettingsScreen(vm, p.itemId) { page = null }
            Page.Duplex -> DuplexScreen(vm) { page = null }
            Page.Color -> ColorScreen(vm) { page = null }
            Page.History -> HistoryScreen(vm) { page = null }
            Page.Templates -> TemplatesScreen(vm) { page = null }
            is Page.Editor -> EditorScreen(vm, p.itemId) { page = null }
            null -> Scaffold(
                snackbarHost = { SnackbarHost(snackbar) },
                bottomBar = {
                    NavigationBar(containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainer) {
                        NavItem(tab == Tab.QUEUE, Icons.Filled.Layers, Icons.Outlined.Layers, stringResource(R.string.tab_queue)) { tab = Tab.QUEUE }
                        NavItem(tab == Tab.SCAN, Icons.Filled.DocumentScanner, Icons.Outlined.DocumentScanner, stringResource(R.string.tab_scan)) { tab = Tab.SCAN }
                        NavItem(tab == Tab.PRINTERS, Icons.Filled.Print, Icons.Outlined.Print, stringResource(R.string.tab_printers)) { tab = Tab.PRINTERS }
                        NavItem(tab == Tab.TOOLS, Icons.Filled.Build, Icons.Outlined.Build, stringResource(R.string.tab_tools)) { tab = Tab.TOOLS }
                        NavItem(tab == Tab.SETTINGS, Icons.Filled.Settings, Icons.Outlined.Settings, stringResource(R.string.tab_settings)) { tab = Tab.SETTINGS }
                    }
                },
            ) { pad ->
                val m = Modifier.padding(pad)
                Crossfade(targetState = tab, animationSpec = tween(200), label = "tabs") { t ->
                    when (t) {
                        Tab.QUEUE -> QueueScreen(vm, m, openSettings = { page = Page.JobSettings(it) }, openDuplex = { page = Page.Duplex }, openScan = { tab = Tab.SCAN }, openEditor = { page = Page.Editor(it) })
                        Tab.SCAN -> ScanScreen(vm, scanVm, m, openDuplex = { page = Page.Duplex }, openPrinters = { tab = Tab.PRINTERS })
                        Tab.PRINTERS -> PrintersScreen(vm, m)
                        Tab.TOOLS -> ToolsScreen(vm, m, openDuplex = { page = Page.Duplex }, openColor = { page = Page.Color }, openHistory = { page = Page.History }, openScan = { tab = Tab.SCAN }, openTemplates = { page = Page.Templates })
                        Tab.SETTINGS -> SettingsScreen(vm, m)
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.NavItem(selected: Boolean, on: ImageVector, off: ImageVector, label: String, onClick: () -> Unit) {
    NavigationBarItem(
        selected = selected, onClick = onClick,
        icon = { Icon(if (selected) on else off, contentDescription = null) },
        label = { Text(label, maxLines = 1) },
    )
}

/** Large title at the top of each tab, with optional subtitle and action icons. */
@Composable
fun TabHeader(title: String, subtitle: String? = null, edge: androidx.compose.ui.unit.Dp = 20.dp, actions: @Composable RowScope.() -> Unit = {}) {
    // [edge] is the start inset; screens whose list already has side padding pass less, so every title lines up 20 dp from the edge.
    androidx.compose.foundation.layout.Row(
        Modifier.padding(start = edge, end = (edge - 12.dp).coerceAtLeast(0.dp), top = 12.dp, bottom = 8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text(title, style = androidx.compose.material3.MaterialTheme.typography.headlineMedium)
            if (subtitle != null) Text(subtitle, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        actions()
    }
}
