@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package app.calm.nashub.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.AddToHomeScreen
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.calm.nashub.MainViewModel
import app.calm.nashub.data.AppEntry
import app.calm.nashub.data.AppState
import app.calm.nashub.data.Health

/** What a tile can do. Implemented in [Root]. */
class TileActions(
    val open: (AppEntry, Boolean) -> Unit,
    val edit: (AppEntry) -> Unit,
    val remove: (AppEntry) -> Unit,
    val pin: (AppEntry) -> Unit,
    val openInBrowser: (AppEntry) -> Unit,
    val copyAddress: (AppEntry) -> Unit,
)

fun sortApps(apps: List<AppEntry>, sort: String): List<AppEntry> = when (sort) {
    "name" -> apps.sortedBy { it.name.lowercase() }
    "used" -> apps.sortedWith(compareByDescending<AppEntry> { it.openCount }.thenBy { it.name.lowercase() })
    else -> apps.sortedWith(compareBy<AppEntry> { it.order }.thenBy { it.name.lowercase() })
}

@Composable
fun HomeScreen(
    vm: MainViewModel,
    state: AppState,
    openAppIds: Set<String>,
    wide: Boolean,
    tile: TileActions,
    onAddManual: () -> Unit,
    onAddServer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val status by vm.status.collectAsStateWithLifecycle()
    val health by vm.health.collectAsStateWithLifecycle()
    val busy by vm.busyContainers.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var sortMenu by remember { mutableStateOf(false) }
    var addMenu by remember { mutableStateOf(false) }
    val settings = state.settings
    val sorted = remember(state.apps, settings.sort) { sortApps(state.apps, settings.sort) }
    val q = query.trim()
    val filtered = if (q.isEmpty()) sorted else sorted.filter { it.name.contains(q, true) || vm.urlFor(it).contains(q, true) }
    val large = settings.tileSize == "large"
    val ctx = TileContext(
        vm = vm, health = health, busy = busy, openAppIds = openAppIds, wide = wide,
        iconSize = if (large) 68.dp else 56.dp, canMove = q.isEmpty() && settings.sort == "manual", actions = tile,
    )

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("NAS Hub") },
                actions = {
                    IconButton(onClick = { vm.refresh() }) { Icon(Icons.Default.Refresh, "Check again") }
                    Box {
                        IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, "Sort") }
                        DropdownMenu(sortMenu, { sortMenu = false }) {
                            listOf("manual" to "Your order", "name" to "Name", "used" to "Most used").forEach { (key, label) ->
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    leadingIcon = { RadioButton(selected = settings.sort == key, onClick = null) },
                                    onClick = {
                                        vm.updateSettings { it.copy(sort = key) }
                                        sortMenu = false
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            Box {
                ExtendedFloatingActionButton(
                    text = { Text("Add") },
                    icon = { Icon(Icons.Default.Add, null) },
                    onClick = { addMenu = true },
                )
                DropdownMenu(addMenu, { addMenu = false }) {
                    state.servers.forEach { nas ->
                        DropdownMenuItem(
                            text = { Text("Find apps on ${nas.name}") },
                            leadingIcon = { Icon(Icons.Default.Explore, null) },
                            onClick = {
                                addMenu = false
                                vm.discover(nas.id)
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Add app by address") },
                        leadingIcon = { Icon(Icons.Default.Link, null) },
                        onClick = {
                            addMenu = false
                            onAddManual()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Add NAS") },
                        leadingIcon = { Icon(Icons.Default.Dns, null) },
                        onClick = {
                            addMenu = false
                            onAddServer()
                        },
                    )
                }
            }
        },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(if (large) 124.dp else 98.dp),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 96.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            item(key = "top", span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.padding(horizontal = 4.dp)) {
                    if (state.servers.isNotEmpty()) {
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            state.servers.forEach { nas -> NasChip(nas.name, status[nas.id]) { vm.refresh() } }
                        }
                    }
                    if (state.apps.size > 4) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text("Search apps") },
                            leadingIcon = { Icon(Icons.Default.Search, null) },
                            trailingIcon = {
                                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, "Clear") }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        )
                    }
                }
            }

            if (state.apps.isEmpty()) {
                item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                    if (state.servers.isEmpty()) {
                        EmptyState(
                            Icons.Default.Dns, "Add your QNAP",
                            "NAS Hub signs in to your NAS, finds its apps (App Center and Container Station) and opens them right here.",
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Button(onClick = onAddServer) { Text("Add NAS") }
                                TextButton(onClick = onAddManual) { Text("Or add an app by its address") }
                            }
                        }
                    } else {
                        EmptyState(Icons.Default.Explore, "Find your apps", "Look up what's installed on ${state.servers.first().name}.") {
                            Button(onClick = { vm.discover(state.servers.first().id) }) { Text("Find apps") }
                        }
                    }
                }
            } else if (q.isNotEmpty()) {
                tiles(filtered, "s", ctx)
                if (filtered.isEmpty()) {
                    item(key = "none", span = { GridItemSpan(maxLineSpan) }) {
                        Text("No app called \"$q\"", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else {
                val favorites = filtered.filter { it.favorite }
                if (favorites.isNotEmpty()) {
                    item(key = "h_fav", span = { GridItemSpan(maxLineSpan) }) { SectionHeader("Favourites") }
                    tiles(favorites, "f", ctx)
                }
                state.servers.forEach { nas ->
                    val list = filtered.filter { it.nasId == nas.id && !it.favorite }
                    item(key = "h_${nas.id}", span = { GridItemSpan(maxLineSpan) }) {
                        SectionHeader(nas.name) {
                            TextButton(onClick = { vm.discover(nas.id) }) { Text("Find apps") }
                        }
                    }
                    if (list.isEmpty()) {
                        item(key = "e_${nas.id}", span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                if (filtered.any { it.nasId == nas.id }) "All apps of ${nas.name} are in Favourites." else "No apps yet. Tap Find apps.",
                                Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        tiles(list, "n", ctx)
                    }
                }
                val other = filtered.filter { a -> !a.favorite && state.servers.none { it.id == a.nasId } }
                if (other.isNotEmpty()) {
                    item(key = "h_other", span = { GridItemSpan(maxLineSpan) }) { SectionHeader("Other") }
                    tiles(other, "o", ctx)
                }
            }
        }
    }
}

class TileContext(
    val vm: MainViewModel,
    val health: Map<String, Health>,
    val busy: Set<String>,
    val openAppIds: Set<String>,
    val wide: Boolean,
    val iconSize: Dp,
    val canMove: Boolean,
    val actions: TileActions,
)

private fun LazyGridScope.tiles(list: List<AppEntry>, prefix: String, ctx: TileContext) {
    items(list, key = { "${prefix}_${it.id}" }) { app ->
        AppTile(app, list, ctx)
    }
}

@Composable
private fun AppTile(app: AppEntry, section: List<AppEntry>, ctx: TileContext) {
    var menu by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val vm = ctx.vm
    val a = ctx.actions
    Box {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .combinedClickable(
                    onClick = { a.open(app, false) },
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        menu = true
                    },
                )
                .padding(vertical = 10.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box {
                AppIcon(app, vm.icons.file(app), ctx.iconSize)
                healthColor(ctx.health[app.id])?.let {
                    StatusDot(it, 13.dp, Modifier.align(Alignment.BottomEnd).offset(x = 3.dp, y = 3.dp))
                }
                if (app.id in ctx.busy) {
                    CircularProgressIndicator(Modifier.align(Alignment.Center).size(ctx.iconSize * 0.5f), strokeWidth = 3.dp)
                }
            }
            Spacer(Modifier.height(7.dp))
            Text(
                app.name,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            if (app.id in ctx.openAppIds) {
                Spacer(Modifier.height(4.dp))
                Box(Modifier.width(16.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.primary))
            }
        }
        DropdownMenu(menu, { menu = false }) {
            if (ctx.wide) {
                DropdownMenuItem(text = { Text("Open beside the current app") }, leadingIcon = { Icon(Icons.Default.VerticalSplit, null) },
                    onClick = { menu = false; a.open(app, true) })
            }
            DropdownMenuItem(
                text = { Text(if (app.favorite) "Remove from favourites" else "Add to favourites") },
                leadingIcon = { Icon(if (app.favorite) Icons.Default.StarBorder else Icons.Default.Star, null) },
                onClick = { menu = false; vm.toggleFavorite(app) },
            )
            DropdownMenuItem(text = { Text("Edit") }, leadingIcon = { Icon(Icons.Default.Edit, null) },
                onClick = { menu = false; a.edit(app) })
            if (ctx.canMove) {
                DropdownMenuItem(text = { Text("Move earlier") }, leadingIcon = { Icon(Icons.Default.ArrowUpward, null) },
                    enabled = section.firstOrNull()?.id != app.id,
                    onClick = { menu = false; vm.move(app, section, -1) })
                DropdownMenuItem(text = { Text("Move later") }, leadingIcon = { Icon(Icons.Default.ArrowDownward, null) },
                    enabled = section.lastOrNull()?.id != app.id,
                    onClick = { menu = false; vm.move(app, section, +1) })
            }
            if (app.isContainer) {
                HorizontalDivider()
                DropdownMenuItem(text = { Text("Start container") }, leadingIcon = { Icon(Icons.Default.PlayArrow, null) },
                    onClick = { menu = false; vm.containerAction(app, "start") })
                DropdownMenuItem(text = { Text("Restart container") }, leadingIcon = { Icon(Icons.Default.Replay, null) },
                    onClick = { menu = false; vm.containerAction(app, "restart") })
                DropdownMenuItem(text = { Text("Stop container") }, leadingIcon = { Icon(Icons.Default.Stop, null) },
                    onClick = { menu = false; vm.containerAction(app, "stop") })
                HorizontalDivider()
            }
            DropdownMenuItem(text = { Text("Add to home screen") }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.AddToHomeScreen, null) },
                onClick = { menu = false; a.pin(app) })
            DropdownMenuItem(text = { Text("Open in browser") }, leadingIcon = { Icon(Icons.Default.OpenInBrowser, null) },
                onClick = { menu = false; a.openInBrowser(app) })
            DropdownMenuItem(text = { Text("Copy address") }, leadingIcon = { Icon(Icons.Default.ContentCopy, null) },
                onClick = { menu = false; a.copyAddress(app) })
            DropdownMenuItem(text = { Text("Fetch icon again") }, leadingIcon = { Icon(Icons.Default.Image, null) },
                onClick = { menu = false; vm.refreshIcon(app) })
            DropdownMenuItem(text = { Text("Remove") }, leadingIcon = { Icon(Icons.Default.Delete, null) },
                onClick = { menu = false; a.remove(app) })
        }
    }
}

/** Small outlined button used on cards. */
@Composable
fun SmallButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(onClick = onClick, modifier = modifier, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) { Text(text) }
}
