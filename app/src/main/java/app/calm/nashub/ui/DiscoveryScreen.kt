@file:OptIn(ExperimentalMaterial3Api::class)

package app.calm.nashub.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.calm.nashub.DiscoveryState
import app.calm.nashub.MainViewModel
import app.calm.nashub.data.AppState
import app.calm.nashub.data.Sources

@Composable
fun DiscoveryDialog(vm: MainViewModel, state: AppState, d: DiscoveryState) {
    if (d == DiscoveryState.Idle) return
    val nasId = when (d) {
        is DiscoveryState.Running -> d.nasId
        is DiscoveryState.Results -> d.nasId
        is DiscoveryState.Failed -> d.nasId
        DiscoveryState.Idle -> ""
    }
    val nas = state.server(nasId)
    Dialog(onDismissRequest = { vm.closeDiscovery() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text("Apps on ${nas?.name ?: "NAS"}") },
                        navigationIcon = { IconButton(onClick = { vm.closeDiscovery() }) { Icon(Icons.Default.Close, "Close") } },
                    )
                },
            ) { padding ->
                Column(Modifier.fillMaxSize().padding(padding)) {
                    when (d) {
                        is DiscoveryState.Running -> Running(d)
                        is DiscoveryState.Failed -> Failed(d, onRetry = { vm.discover(nasId) }, onScan = { vm.scan(nasId) })
                        is DiscoveryState.Results -> Results(vm, state, d)
                        DiscoveryState.Idle -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun Running(d: DiscoveryState.Running) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        val pct = d.progress
        if (pct != null) {
            LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth(0.7f))
        } else {
            CircularProgressIndicator()
        }
        Spacer(Modifier.height(16.dp))
        Text(d.step, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Failed(d: DiscoveryState.Failed, onRetry: () -> Unit, onScan: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Default.ErrorOutline, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(12.dp))
        Text("Couldn't read the NAS", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(d.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onRetry) { Text("Try again") }
            OutlinedButton(onClick = onScan) { Text("Scan ports instead") }
        }
    }
}

@Composable
private fun Results(vm: MainViewModel, state: AppState, d: DiscoveryState.Results) {
    val nas = state.server(d.nasId)
    val host = nas?.let { vm.hostFor(it) }
    val selected = remember(d) {
        mutableStateMapOf<String, Boolean>().apply { d.items.forEach { put(it.key, it.preselect && !it.alreadyAdded) } }
    }
    val count = d.items.count { selected[it.key] == true && !it.alreadyAdded }
    val order = listOf(Sources.QTS, Sources.QPKG, Sources.CONTAINER, Sources.SCAN)
    val items = d.items.sortedWith(compareBy<app.calm.nashub.data.Candidate>({ it.alreadyAdded }, { order.indexOf(it.source) }, { it.name.lowercase() }))

    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
            if (d.notes.isNotEmpty()) {
                items(d.notes) { note ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Info, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.secondary)
                        Spacer(Modifier.width(8.dp))
                        Text(note, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (items.isEmpty()) {
                item {
                    Text(
                        "Nothing with a web page was found." + if (!d.scanned) " Try scanning the ports." else "",
                        Modifier.padding(24.dp),
                    )
                }
            }
            items(items, key = { it.key }) { c ->
                val checked = selected[c.key] == true
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !c.alreadyAdded) { selected[c.key] = !checked }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = checked || c.alreadyAdded, onCheckedChange = { selected[c.key] = it }, enabled = !c.alreadyAdded)
                    Column(Modifier.weight(1f).padding(start = 4.dp)) {
                        Text(c.name, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            listOf(
                                if (c.alreadyAdded) "Already added" else c.note.ifBlank { sourceLabel(c.source) },
                                c.address(nas, host).removePrefix("http://").removePrefix("https://").trimEnd('/'),
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        HorizontalDivider()
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!d.scanned) {
                TextButton(onClick = { vm.scan(d.nasId) }) { Text("Also scan ports") }
            }
            Spacer(Modifier.weight(1f))
            Button(
                enabled = count > 0,
                onClick = {
                    vm.addCandidates(d.items.filter { selected[it.key] == true && !it.alreadyAdded })
                    vm.closeDiscovery()
                },
            ) { Text(if (count == 1) "Add 1 app" else "Add $count apps") }
        }
    }
}

private fun sourceLabel(source: String) = when (source) {
    Sources.QTS -> "QTS"
    Sources.QPKG -> "App Center"
    Sources.CONTAINER -> "Container"
    Sources.SCAN -> "Port scan"
    else -> ""
}
