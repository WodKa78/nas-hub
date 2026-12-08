@file:OptIn(ExperimentalMaterial3Api::class)

package app.calm.nashub.ui

import android.content.Intent
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.AddToHomeScreen
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import android.net.Uri
import app.calm.nashub.MainActivity
import app.calm.nashub.data.AppEntry
import app.calm.nashub.data.AppState
import app.calm.nashub.web.Tab

/**
 * The open app(s). On a tablet a second app can sit beside the first (e.g. Sonarr next to SABnzbd).
 * Back goes back inside the web app first, then to the app grid.
 */
@Composable
fun BrowserArea(
    activity: MainActivity,
    state: AppState,
    wide: Boolean,
    onHome: () -> Unit,
    onOpen: (AppEntry, Boolean) -> Unit,
    onPin: (AppEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = activity.tabs
    val active = tabs.active ?: return
    val split = if (wide) tabs.split else null

    BackHandler {
        val t = tabs.active
        when {
            t?.error != null -> onHome()
            t != null && t.webView.canGoBack() -> t.webView.goBack()
            else -> onHome()
        }
    }

    if (split != null) {
        Row(modifier.fillMaxSize()) {
            BrowserPane(activity, state, active, wide, secondPane = false, onHome, onOpen, onPin, Modifier.weight(1f).fillMaxHeight())
            VerticalDivider()
            BrowserPane(activity, state, split, wide, secondPane = true, onHome, onOpen, onPin, Modifier.weight(1f).fillMaxHeight())
        }
    } else {
        BrowserPane(activity, state, active, wide, secondPane = false, onHome, onOpen, onPin, modifier.fillMaxSize())
    }
}

@Composable
private fun BrowserPane(
    activity: MainActivity,
    state: AppState,
    tab: Tab,
    wide: Boolean,
    secondPane: Boolean,
    onHome: () -> Unit,
    onOpen: (AppEntry, Boolean) -> Unit,
    onPin: (AppEntry) -> Unit,
    modifier: Modifier,
) {
    val vm = activity.vm
    val tabs = activity.tabs
    val app = state.apps.firstOrNull { it.id == tab.appId }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var menu by remember { mutableStateOf(false) }
    var splitMenu by remember { mutableStateOf(false) }
    var switcher by remember { mutableStateOf(false) }
    var zoomDialog by remember { mutableStateOf(false) }

    Column(modifier) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!secondPane) {
                    IconButton(onClick = onHome) { Icon(Icons.Default.Apps, "All apps") }
                }
                IconButton(onClick = { tab.webView.goBack() }, enabled = tab.canGoBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                }
                // Title: tap to switch between open apps.
                Box(Modifier.weight(1f)) {
                    Row(
                        Modifier.fillMaxWidth().clickable { switcher = true }.padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (app != null) {
                            AppIcon(app, vm.icons.file(app), 26.dp)
                            Spacer(Modifier.width(10.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                app?.name ?: tab.title.ifBlank { "Page" },
                                style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                pageLabel(tab),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    DropdownMenu(switcher, { switcher = false }) {
                        tabs.tabs.forEach { t ->
                            val a = state.apps.firstOrNull { it.id == t.appId }
                            DropdownMenuItem(
                                text = { Text(a?.name ?: t.title) },
                                leadingIcon = { if (a != null) AppIcon(a, vm.icons.file(a), 24.dp) },
                                trailingIcon = {
                                    IconButton(onClick = { switcher = false; tabs.close(t.id); if (tabs.active == null) onHome() }) {
                                        Icon(Icons.Default.Close, "Close ${a?.name ?: ""}")
                                    }
                                },
                                onClick = {
                                    switcher = false
                                    if (secondPane) {
                                        a?.let { onOpen(it, true) }
                                    } else {
                                        tabs.show(t.id)
                                    }
                                },
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("All apps") }, leadingIcon = { Icon(Icons.Default.Apps, null) },
                            onClick = { switcher = false; onHome() })
                    }
                }
                IconButton(onClick = { tab.error = null; tab.webView.reload() }) { Icon(Icons.Default.Refresh, "Reload") }
                if (wide && !secondPane) {
                    Box {
                        IconButton(onClick = { splitMenu = true }) { Icon(Icons.Default.VerticalSplit, "Open an app beside this one") }
                        DropdownMenu(splitMenu, { splitMenu = false }) {
                            Text(
                                "Open beside ${app?.name ?: "this app"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                            sortApps(state.apps, "name").filter { it.id != tab.appId }.forEach { other ->
                                DropdownMenuItem(
                                    text = { Text(other.name) },
                                    leadingIcon = { AppIcon(other, vm.icons.file(other), 24.dp) },
                                    onClick = { splitMenu = false; onOpen(other, true) },
                                )
                            }
                        }
                    }
                }
                if (secondPane) {
                    IconButton(onClick = { tabs.swapPanes() }) { Icon(Icons.Default.SwapHoriz, "Swap sides") }
                    IconButton(onClick = { tabs.closeSplit() }) { Icon(Icons.Default.Close, "Close this side") }
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text("Forward") }, enabled = tab.canGoForward,
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowForward, null) },
                            onClick = { menu = false; tab.webView.goForward() })
                        DropdownMenuItem(text = { Text("Start page of this app") }, leadingIcon = { Icon(Icons.Default.Home, null) },
                            onClick = { menu = false; tabs.goHome(tab) })
                        DropdownMenuItem(
                            text = { Text("Desktop site") },
                            leadingIcon = { Icon(Icons.Default.DesktopWindows, null) },
                            trailingIcon = { Checkbox(checked = tab.desktopMode, onCheckedChange = null) },
                            onClick = {
                                menu = false
                                val on = !tab.desktopMode
                                tabs.setDesktopMode(tab, on)
                                app?.let { vm.saveApp(it.copy(desktopMode = on)) }
                            },
                        )
                        DropdownMenuItem(text = { Text("Text size") }, leadingIcon = { Icon(Icons.Default.TextFields, null) },
                            onClick = { menu = false; zoomDialog = true })
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("Open in browser") }, leadingIcon = { Icon(Icons.Default.OpenInBrowser, null) },
                            onClick = { menu = false; activity.openInBrowser(tab.url) })
                        DropdownMenuItem(text = { Text("Copy link") }, leadingIcon = { Icon(Icons.Default.ContentCopy, null) },
                            onClick = {
                                menu = false
                                clipboard.setText(AnnotatedString(tab.url))
                                vm.toast("Link copied")
                            })
                        DropdownMenuItem(text = { Text("Share link") }, leadingIcon = { Icon(Icons.Default.Share, null) },
                            onClick = {
                                menu = false
                                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, tab.url)
                                runCatching { context.startActivity(Intent.createChooser(send, null)) }
                            })
                        if (app != null) {
                            DropdownMenuItem(text = { Text("Add to home screen") }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.AddToHomeScreen, null) },
                                onClick = { menu = false; onPin(app) })
                        }
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("Close ${app?.name ?: "app"}") }, leadingIcon = { Icon(Icons.Default.Close, null) },
                            onClick = {
                                menu = false
                                tabs.close(tab.id)
                                if (tabs.active == null) onHome()
                            })
                    }
                }
            }
        }
        if (tab.progress in 1..99) {
            LinearProgressIndicator(progress = { tab.progress / 100f }, modifier = Modifier.fillMaxWidth().height(2.dp))
        } else {
            Spacer(Modifier.height(2.dp))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            key(tab.id) {
                AndroidView(
                    factory = { _ ->
                        // The page lives on between screens; move it into this pane.
                        (tab.webView.parent as? ViewGroup)?.removeView(tab.webView)
                        tab.webView
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            tab.error?.let { err ->
                ErrorPanel(
                    message = err,
                    onRetry = {
                        tab.error = null
                        tab.webView.reload()
                    },
                    onCheck = { vm.refresh() },
                )
            }
        }
    }

    if (zoomDialog) {
        TextZoomDialog(
            initial = tab.webView.settings.textZoom,
            onPreview = { tabs.setTextZoom(tab, it) },
            onDone = { z ->
                zoomDialog = false
                tabs.setTextZoom(tab, z)
                app?.let { vm.saveApp(it.copy(textZoom = z)) }
            },
        )
    }
}

private fun pageLabel(tab: Tab): String {
    val u = runCatching { Uri.parse(tab.url) }.getOrNull()
    val hostPort = u?.encodedAuthority.orEmpty()
    val title = tab.title.takeIf { it.isNotBlank() && !it.startsWith("http") }
    return listOfNotNull(title, hostPort.ifBlank { null }).joinToString(" · ")
}

@Composable
private fun ErrorPanel(message: String, onRetry: () -> Unit, onCheck: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Default.CloudOff, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Text("This app isn't answering", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Text(
                "If you're away from home, check that the NAS's remote address is set (Servers) and your VPN/ZeroTier is on.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onRetry) { Text("Try again") }
                OutlinedButton(onClick = onCheck) { Text("Check connection") }
            }
        }
    }
}
