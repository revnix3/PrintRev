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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.systemBars
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.printrev.app.system.AppActions
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.printrev.app.R

enum class Tab { QUEUE, SCAN, PRINTERS, TOOLS, SETTINGS }

/** In-app action: open the Printers tab (after a USB printer was plugged in). */
const val ACTION_OPEN_PRINTERS = "com.printrev.app.action.OPEN_PRINTERS"

/** Full-screen pages opened on top of the tabs. */
sealed class Page {
    data class JobSettings(val itemId: String?) : Page()
    object Duplex : Page()
    object Color : Page()
    object History : Page()
    object Templates : Page()
    object InkTanks : Page()
    data class Files(val tool: FileTool) : Page()
    data class Translate(val uri: String? = null) : Page()
    data class Reader(val uri: String? = null, val back: Page? = null) : Page()
    data class EditDone(val itemId: String) : Page()
    data class Editor(val itemId: String) : Page()

    companion object {
        /** Keeps the open page through a rotation or when Android reclaims the app in the background. */
        val Saver = androidx.compose.runtime.saveable.Saver<androidx.compose.runtime.MutableState<Page?>, String>(
            save = { s -> when (val p = s.value) {
                null -> "-"
                Duplex -> "duplex"; Color -> "color"; History -> "history"; Templates -> "templates"; InkTanks -> "tanks"
                is Files -> "files|" + p.tool.name
                is JobSettings -> "job|" + p.itemId.orEmpty()
                is Translate -> "translate|" + p.uri.orEmpty()
                is Reader -> "reader|" + p.uri.orEmpty()
                is EditDone -> "done|" + p.itemId
                is Editor -> "editor|" + p.itemId
            } },
            restore = { v ->
                val arg = v.substringAfter('|', "").ifEmpty { null }
                mutableStateOf(when (v.substringBefore('|')) {
                    "duplex" -> Duplex; "color" -> Color; "history" -> History; "templates" -> Templates; "tanks" -> InkTanks; "files" -> arg?.let { a -> FileTool.entries.firstOrNull { it.name == a } }?.let { Files(it) }
                    "job" -> JobSettings(arg); "translate" -> Translate(arg); "reader" -> Reader(arg)
                    "done" -> arg?.let { EditDone(it) }; "editor" -> arg?.let { Editor(it) }
                    else -> null
                })
            },
        )
    }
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
            PrintRevTheme(s.theme) { App(vm, scanVm, leaves = s.theme.leaves, motif = motifFor(s.theme.palette, s.theme.motif)) }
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
        // Quick-settings tiles, the widget and notifications open the app at a given place.
        if (intent.action in AppActions.ALL) { vm.requestAction(intent.action!!); return }
        if (intent.action == android.hardware.usb.UsbManager.ACTION_USB_DEVICE_ATTACHED) { vm.usbAttached(); return }
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(
                if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM),
            )
            Intent.ACTION_SEND_MULTIPLE ->
                (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)) ?: emptyList()
            // "Open with PrintRev" is for reading: the file opens in the reader and is not queued.
            Intent.ACTION_VIEW -> { intent.data?.let { vm.openInReader(it) }; return }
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
fun App(vm: AppViewModel, scanVm: com.printrev.app.scan.ScanViewModel, leaves: Boolean = true, motif: Motif = Motif.FEATHER) {
    // Tabs sit side by side: swipe between them, or tap the bar.
    val pager = rememberPagerState { Tab.entries.size }
    val scope = rememberCoroutineScope()
    val tab = Tab.entries[pager.currentPage]
    fun goTo(t: Tab) { scope.launch { pager.animateScrollToPage(t.ordinal) } }
    var page by rememberSaveable(saver = Page.Saver) { mutableStateOf<Page?>(null) }
    var autoCamera by remember { mutableStateOf(false) }
    var nozzleHint by remember { mutableStateOf(false) }
    val action by vm.pendingAction.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.addUris(uris, copy = false)
    }
    val snackbar = remember { SnackbarHostState() }
    val message by vm.message.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val duplex by vm.duplex.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    val activeJobs = queue.items.count { it.status != com.printrev.core.model.JobStatus.DONE && it.status != com.printrev.core.model.JobStatus.CANCELLED }
    val needsAttention = queue.items.any { it.status == com.printrev.core.model.JobStatus.NEEDS_USER || it.status == com.printrev.core.model.JobStatus.FAILED }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(ctx.messageText(it.key, it.detail)); vm.consumeMessage() }
    }
    // A two-sided job in progress always comes back to its wizard.
    LaunchedEffect(duplex.active) { if (duplex.active && page == null) page = Page.Duplex }

    BackHandler(enabled = page != null) { page = null }

    val toRead by vm.toRead.collectAsStateWithLifecycle()
    LaunchedEffect(toRead) { toRead?.let { page = Page.Reader(it); vm.consumeRead() } }

    val appSettings by vm.settings.collectAsStateWithLifecycle()
    if (appSettings.whatsNewSeen < com.printrev.app.BuildConfig.VERSION_CODE) WhatsNewDialog {
        vm.updateAppSettings { it.copy(whatsNewSeen = com.printrev.app.BuildConfig.VERSION_CODE) }
    }

    LaunchedEffect(action) {
        val a = action ?: return@LaunchedEffect
        // requestScrollToPage works even while a full-screen page hides the tabs.
        when (a) {
            AppActions.PICK_FILES -> { page = null; pager.requestScrollToPage(Tab.QUEUE.ordinal); picker.launch(arrayOf("application/pdf", "image/*", "text/plain", "text/html")) }
            AppActions.SCAN_DOC -> { page = null; pager.requestScrollToPage(Tab.SCAN.ordinal); autoCamera = true }
            AppActions.OPEN_QUEUE -> { if (page !is Page.Duplex) page = null; pager.requestScrollToPage(Tab.QUEUE.ordinal) }
            AppActions.OPEN_DUPLEX -> page = Page.Duplex
            AppActions.NOZZLE_CHECK -> { page = null; nozzleHint = true; pager.requestScrollToPage(Tab.TOOLS.ordinal) }
            ACTION_OPEN_PRINTERS -> { page = null; pager.requestScrollToPage(Tab.PRINTERS.ordinal) }
        }
        vm.consumeAction()
    }

    // Pages slide in from the reading end (right in Arabic) and fade back to the tabs.
    Box(Modifier.fillMaxSize()) {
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
            Page.InkTanks -> InkTanksScreen(vm) { page = null }
            is Page.Files -> FilesScreen(vm, p.tool) { page = null }
            is Page.Translate -> TranslateScreen(vm, p.uri?.let(android.net.Uri::parse), onClose = { page = null },
                openReader = { u -> page = Page.Reader(u.toString(), back = p) })
            is Page.Reader -> com.printrev.app.reader.ReaderScreen(vm, p.uri, onClose = { page = p.back },
                openTranslate = { u -> page = Page.Translate(u.toString()) })
            is Page.Editor -> EditorScreen(vm, p.itemId) { page = if (vm.isLoose(p.itemId)) Page.EditDone(p.itemId) else null }
            is Page.EditDone -> EditDoneScreen(vm, p.itemId, onClose = { vm.dropLoose(p.itemId); page = null }, editAgain = { page = Page.Editor(p.itemId) })
            null -> androidx.compose.foundation.layout.BoxWithConstraints(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
            ) {
                // Phones get the bottom bar; tablets, foldables and landscape get a side rail,
                // and every tab keeps a readable width instead of stretching edge to edge.
                val wide = maxWidth >= 600.dp
                if (leaves) LeafBackdrop(Modifier.fillMaxSize(), motif)
                val items = listOf(
                    NavSpec(Tab.QUEUE, Icons.Filled.Layers, Icons.Outlined.Layers, R.string.tab_queue, activeJobs, needsAttention),
                    NavSpec(Tab.SCAN, Icons.Filled.DocumentScanner, Icons.Outlined.DocumentScanner, R.string.tab_scan),
                    NavSpec(Tab.PRINTERS, Icons.Filled.Print, Icons.Outlined.Print, R.string.tab_printers),
                    NavSpec(Tab.TOOLS, Icons.Filled.Build, Icons.Outlined.Build, R.string.tab_tools),
                    NavSpec(Tab.SETTINGS, Icons.Filled.Settings, Icons.Outlined.Settings, R.string.tab_settings),
                )
                Row(Modifier.fillMaxSize()) {
                    if (wide) NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
                        modifier = Modifier.fillMaxHeight(),
                        windowInsets = androidx.compose.foundation.layout.WindowInsets.Companion.systemBars,
                    ) {
                        Spacer(Modifier.weight(1f))
                        items.forEach { n ->
                            NavigationRailItem(
                                selected = tab == n.tab, onClick = { goTo(n.tab) },
                                icon = { NavIcon(tab == n.tab, n) }, label = { Text(stringResource(n.label), maxLines = 1) },
                            )
                        }
                        Spacer(Modifier.weight(1f))
                    }
                    Scaffold(
                        modifier = Modifier.weight(1f),
                        containerColor = Color.Transparent,
                        bottomBar = {
                            if (!wide) NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f)) {
                                items.forEach { n ->
                                    NavigationBarItem(
                                        selected = tab == n.tab, onClick = { goTo(n.tab) },
                                        icon = { NavIcon(tab == n.tab, n) }, label = { Text(stringResource(n.label), maxLines = 1) },
                                    )
                                }
                            }
                        },
                    ) { pad ->
                        HorizontalPager(pager, Modifier.padding(pad).consumeWindowInsets(pad), beyondViewportPageCount = 0, key = { Tab.entries[it].name }) { i ->
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                val m = Modifier.widthIn(max = 720.dp).fillMaxSize()
                                when (Tab.entries[i]) {
                                    Tab.QUEUE -> QueueScreen(vm, m, openSettings = { page = Page.JobSettings(it) }, openDuplex = { page = Page.Duplex },
                                        openScan = { goTo(Tab.SCAN) }, openEditor = { page = Page.Editor(it) }, openPrinters = { goTo(Tab.PRINTERS) })
                                    Tab.SCAN -> ScanScreen(vm, scanVm, m, openDuplex = { page = Page.Duplex }, openPrinters = { goTo(Tab.PRINTERS) },
                                        autoCamera = autoCamera, onAutoCameraDone = { autoCamera = false })
                                    Tab.PRINTERS -> PrintersScreen(vm, m)
                                    Tab.TOOLS -> ToolsScreen(vm, m, openDuplex = { page = Page.Duplex }, openColor = { page = Page.Color }, openHistory = { page = Page.History }, openTemplates = { page = Page.Templates }, highlightNozzle = nozzleHint, openInkTanks = { page = Page.InkTanks }, openEditor = { page = Page.Editor(it) }, openFiles = { page = Page.Files(it) }, openTranslate = { page = Page.Translate() }, openReader = { page = Page.Reader() })
                                    Tab.SETTINGS -> SettingsScreen(vm, m)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    // Above every page, so a message from a tool is seen where it happened; clear of the bottom bars.
    SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 84.dp))
    }
}

private class NavSpec(val tab: Tab, val on: ImageVector, val off: ImageVector, val label: Int, val badge: Int = 0, val badgeError: Boolean = false)

@Composable
private fun NavIcon(selected: Boolean, n: NavSpec) {
    if (n.badge > 0) {
        BadgedBox(badge = {
            Badge(
                containerColor = if (n.badgeError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                contentColor = if (n.badgeError) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
            ) { Text(if (n.badge > 99) "99+" else n.badge.toString()) }
        }) { Icon(if (selected) n.on else n.off, contentDescription = null) }
    } else {
        Icon(if (selected) n.on else n.off, contentDescription = null)
    }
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
