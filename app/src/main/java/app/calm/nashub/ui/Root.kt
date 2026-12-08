@file:OptIn(ExperimentalMaterial3Api::class)

package app.calm.nashub.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.calm.nashub.MainActivity
import app.calm.nashub.Prompt
import app.calm.nashub.Shortcuts
import app.calm.nashub.WebDialog
import app.calm.nashub.data.AppEntry
import app.calm.nashub.data.AppState
import app.calm.nashub.data.Discovery
import app.calm.nashub.data.NasServer
import app.calm.nashub.web.QtsScripts

enum class Screen { HOME, TABS, SERVERS, SETTINGS, BROWSER }

@Composable
fun Root(activity: MainActivity) {
    val vm = activity.vm
    val state by vm.state.collectAsStateWithLifecycle()
    NasHubTheme(state.settings) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            if (activity.locked) {
                LockScreen { activity.unlock() }
            } else {
                Shell(activity, state)
            }
        }
    }
}

@Composable
private fun LockScreen(onUnlock: () -> Unit) {
    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Default.Lock, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text("NAS Hub is locked", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(20.dp))
        Button(onClick = onUnlock) { Text("Unlock") }
    }
}

@Composable
private fun Shell(activity: MainActivity, state: AppState) {
    val vm = activity.vm
    val tabs = activity.tabs
    val clipboard = LocalClipboardManager.current
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    var editing by remember { mutableStateOf<AppEntry?>(null) }
    var addingApp by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<AppEntry?>(null) }
    var editingNas by remember { mutableStateOf<NasServer?>(null) }
    var addingNas by remember { mutableStateOf(false) }
    val discovery by vm.discovery.collectAsStateWithLifecycle()
    val prompt by vm.prompt.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()

    // The process can be killed in the background: the pages are gone then, so don't show an empty browser.
    val current = when {
        screen == Screen.BROWSER && tabs.active == null -> Screen.HOME
        screen == Screen.TABS && wide -> Screen.HOME
        else -> screen
    }

    val open: (AppEntry, Boolean) -> Unit = { app, split ->
        tabs.open(
            app.id, vm.urlFor(app), app.desktopMode, app.textZoom, state.settings.maxTabs,
            asSplit = split && wide, startScript = QtsScripts.startScriptFor(app),
        )
        vm.recordOpen(app.id)
        screen = Screen.BROWSER
    }
    val pin: (AppEntry) -> Unit = { app ->
        if (!Shortcuts.pin(activity, app, vm.icons.file(app))) vm.toast("Your home screen doesn't support adding shortcuts")
    }
    val tileActions = TileActions(
        open = open,
        edit = { editing = it },
        remove = { removing = it },
        pin = pin,
        openInBrowser = { activity.openInBrowser(vm.urlFor(it)) },
        copyAddress = {
            clipboard.setText(AnnotatedString(vm.urlFor(it)))
            vm.toast("Address copied")
        },
    )

    // Home-screen shortcut.
    LaunchedEffect(activity.pendingOpen, state.apps) {
        val id = activity.pendingOpen ?: return@LaunchedEffect
        activity.pendingOpen = null
        state.apps.firstOrNull { it.id == id }?.let { open(it, false) } ?: vm.toast("That app isn't in NAS Hub any more")
    }

    // The NAS switched between its local and remote address: move open pages along.
    LaunchedEffect(status) {
        tabs.tabs.forEach { t -> state.apps.firstOrNull { it.id == t.appId }?.let { tabs.rebase(it.id, vm.urlFor(it)) } }
    }

    val openIds = tabs.tabs.map { it.appId }.toSet()

    val content: @Composable (Modifier) -> Unit = { modifier ->
        when (current) {
            Screen.BROWSER -> BrowserArea(activity, state, wide, onHome = { screen = Screen.HOME }, onOpen = open, onPin = pin, modifier = modifier)
            Screen.TABS -> OpenAppsScreen(activity, state, onShow = { screen = Screen.BROWSER }, modifier = modifier)
            Screen.SERVERS -> ServersScreen(
                vm, state,
                onAdd = { addingNas = true },
                onEdit = { editingNas = it },
                onOpenQts = { nas ->
                    val qts = state.apps.firstOrNull { it.nasId == nas.id && it.qpkg == Discovery.QTS_DESKTOP }
                        ?: AppEntry(id = "qts_${nas.id}", name = "${nas.name} QTS", nasId = nas.id, path = "/", qpkg = Discovery.QTS_DESKTOP)
                    val saved = state.apps.any { it.id == qts.id }
                    if (saved) {
                        open(qts, false)
                    } else {
                        // Not a tile: open it once, in desktop mode (QTS is made for big screens).
                        tabs.open(qts.id, vm.urlFor(qts), true, 100, state.settings.maxTabs)
                        screen = Screen.BROWSER
                    }
                    Unit
                },
                modifier = modifier,
            )
            Screen.SETTINGS -> SettingsScreen(activity, state, modifier)
            Screen.HOME -> HomeScreen(
                vm, state, openIds, wide, tileActions,
                onAddManual = { addingApp = true },
                onAddServer = { addingNas = true },
                modifier = modifier,
            )
        }
    }

    if (wide) {
        Row(Modifier.fillMaxSize()) {
            SideRail(activity, state, current, onSelect = { screen = it })
            content(
                Modifier.weight(1f).fillMaxHeight().windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        if (current == Screen.BROWSER) WindowInsetsSides.Top + WindowInsetsSides.End + WindowInsetsSides.Bottom
                        else WindowInsetsSides.End + WindowInsetsSides.Bottom
                    )
                )
            )
        }
    } else if (current == Screen.BROWSER) {
        content(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing))
    } else {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(current == Screen.HOME, { screen = Screen.HOME }, { Icon(Icons.Default.Apps, null) }, label = { Text("Apps") })
                    NavigationBarItem(
                        current == Screen.TABS, { screen = Screen.TABS },
                        {
                            BadgedBox(badge = { if (tabs.tabs.isNotEmpty()) Badge { Text("${tabs.tabs.size}") } }) {
                                Icon(Icons.Default.Tab, null)
                            }
                        },
                        label = { Text("Open") },
                    )
                    NavigationBarItem(current == Screen.SERVERS, { screen = Screen.SERVERS }, { Icon(Icons.Default.Dns, null) }, label = { Text("Servers") })
                    NavigationBarItem(current == Screen.SETTINGS, { screen = Screen.SETTINGS }, { Icon(Icons.Default.Settings, null) }, label = { Text("Settings") })
                }
            },
        ) { padding ->
            content(Modifier.fillMaxSize().padding(padding))
        }
    }

    // ---- dialogs
    DiscoveryDialog(vm, state, discovery)

    if (addingNas || editingNas != null) {
        val initial = editingNas
        NasDialog(
            initial = initial,
            hasPassword = initial?.let { vm.hasPassword(it.id) } ?: false,
            onSave = { nas, pwd ->
                vm.saveServer(nas, pwd)
                val isNew = initial == null
                addingNas = false
                editingNas = null
                if (isNew && nas.username.isNotBlank() && pwd != null) vm.discover(nas.id)
            },
            onDismiss = {
                addingNas = false
                editingNas = null
            },
        )
    }

    if (addingApp || editing != null) {
        val initial = editing
        AppEditorDialog(
            initial = initial,
            servers = state.servers,
            hostFor = { vm.hostFor(it) },
            onSave = { app ->
                if (initial == null) vm.addApp(app) else {
                    vm.saveApp(app)
                    tabs.forApp(app.id)?.let { t -> tabs.rebase(app.id, vm.urlFor(app)); t.homeUrl = vm.urlFor(app) }
                }
                addingApp = false
                editing = null
            },
            onDismiss = {
                addingApp = false
                editing = null
            },
        )
    }

    removing?.let { app ->
        ConfirmDialog(
            "Remove ${app.name}?", "Only the tile is removed; nothing changes on the NAS.", "Remove",
            onConfirm = {
                tabs.closeApp(app.id)
                Shortcuts.remove(activity, app)
                vm.deleteApp(app)
                removing = null
            },
            onDismiss = { removing = null },
        )
    }

    when (val p = prompt) {
        is Prompt.TrustCertificate -> CertificateDialog(
            p.host, p.fingerprint, "isn't issued by a known authority (normal for a NAS's own certificate)",
            onTrust = p.onTrust, onCancel = { vm.dismissPrompt() },
        )
        is Prompt.VerificationCode -> CodeDialog(p.nasName, onCode = p.onCode, onCancel = { vm.dismissPrompt() })
        is Prompt.Password -> NasPasswordDialog(p.nas.name, p.nas.username, onPassword = p.onPassword, onCancel = { vm.dismissPrompt() })
        null -> Unit
    }

    when (val d = activity.webDialog) {
        is WebDialog.Certificate -> CertificateDialog(d.host, d.fingerprint, d.problem, d.onTrust, d.onCancel)
        is WebDialog.Login -> WebLoginDialog(d.host, d.realm, d.failed, d.onLogin, d.onCancel)
        null -> Unit
    }
}

/** Tablet: navigation plus the open apps, always visible on the left. */
@Composable
private fun SideRail(activity: MainActivity, state: AppState, screen: Screen, onSelect: (Screen) -> Unit) {
    val tabs = activity.tabs
    val vm = activity.vm
    NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        NavigationRailItem(screen == Screen.HOME, { onSelect(Screen.HOME) }, { Icon(Icons.Default.Apps, null) }, label = { Text("Apps") })
        NavigationRailItem(screen == Screen.SERVERS, { onSelect(Screen.SERVERS) }, { Icon(Icons.Default.Dns, null) }, label = { Text("Servers") })
        NavigationRailItem(screen == Screen.SETTINGS, { onSelect(Screen.SETTINGS) }, { Icon(Icons.Default.Settings, null) }, label = { Text("Settings") })
        if (tabs.tabs.isNotEmpty()) {
            HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).size(width = 48.dp, height = 1.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                tabs.tabs.forEach { t ->
                    val app = state.apps.firstOrNull { it.id == t.appId }
                    val showing = screen == Screen.BROWSER && (tabs.activeId == t.id || tabs.splitId == t.id)
                    NavigationRailItem(
                        selected = showing,
                        onClick = {
                            tabs.show(t.id)
                            onSelect(Screen.BROWSER)
                        },
                        icon = {
                            if (app != null) AppIcon(app, vm.icons.file(app), 30.dp) else Icon(Icons.Default.Tab, null)
                        },
                        label = { Text(app?.name ?: t.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        alwaysShowLabel = true,
                    )
                }
            }
        }
    }
}

/** Phone: the apps that are open in the background. */
@Composable
private fun OpenAppsScreen(activity: MainActivity, state: AppState, onShow: () -> Unit, modifier: Modifier) {
    val tabs = activity.tabs
    val vm = activity.vm
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Open apps") },
                actions = { if (tabs.tabs.isNotEmpty()) TextButton(onClick = { tabs.closeAll() }) { Text("Close all") } },
            )
        },
    ) { padding ->
        if (tabs.tabs.isEmpty()) {
            EmptyState(Icons.Default.Tab, "Nothing open", "Apps you open stay here, ready where you left them.", Modifier.padding(padding))
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(vertical = 8.dp)) {
                items(tabs.tabs.toList(), key = { it.id }) { t ->
                    val app = state.apps.firstOrNull { it.id == t.appId }
                    ListItem(
                        headlineContent = { Text(app?.name ?: t.title.ifBlank { "Page" }) },
                        supportingContent = { Text(t.title.ifBlank { t.url }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingContent = { if (app != null) AppIcon(app, vm.icons.file(app), 40.dp) },
                        trailingContent = { IconButton(onClick = { tabs.close(t.id) }) { Icon(Icons.Default.Close, "Close") } },
                        modifier = Modifier.clickable {
                            tabs.show(t.id)
                            onShow()
                        },
                    )
                }
            }
        }
    }
}
