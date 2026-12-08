@file:OptIn(ExperimentalMaterial3Api::class)

package app.calm.nashub.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.calm.nashub.MainViewModel
import app.calm.nashub.data.AppState
import app.calm.nashub.data.NasServer

@Composable
fun ServersScreen(
    vm: MainViewModel,
    state: AppState,
    onAdd: () -> Unit,
    onEdit: (NasServer) -> Unit,
    onOpenQts: (NasServer) -> Unit,
    modifier: Modifier = Modifier,
) {
    val status by vm.status.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf<NasServer?>(null) }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Servers") },
                actions = { IconButton(onClick = { vm.refresh() }) { Icon(Icons.Default.Refresh, "Check again") } },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(text = { Text("Add NAS") }, icon = { Icon(Icons.Default.Add, null) }, onClick = onAdd)
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.servers.isEmpty()) {
                item {
                    EmptyState(Icons.Default.Dns, "No NAS yet", "Add your QNAP with its address on your home network.") {
                        Button(onClick = onAdd) { Text("Add NAS") }
                    }
                }
            }
            items(state.servers, key = { it.id }) { nas ->
                val st = status[nas.id]
                val count = state.apps.count { it.nasId == nas.id }
                var menu by remember { mutableStateOf(false) }
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StatusDot(reachColor(st?.reach), 12.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(nas.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    reachLabel(st?.reach) + (st?.host?.takeIf { it.isNotBlank() }?.let { " via $it" } ?: ""),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                                DropdownMenu(menu, { menu = false }) {
                                    DropdownMenuItem(text = { Text("Edit") }, leadingIcon = { Icon(Icons.Default.Edit, null) },
                                        onClick = { menu = false; onEdit(nas) })
                                    DropdownMenuItem(text = { Text("Scan for web apps") }, leadingIcon = { Icon(Icons.Default.Search, null) },
                                        onClick = { menu = false; vm.scan(nas.id) })
                                    DropdownMenuItem(text = { Text("Remove") }, leadingIcon = { Icon(Icons.Default.Delete, null) },
                                        onClick = { menu = false; deleting = nas })
                                }
                            }
                        }
                        Spacer(Modifier.padding(4.dp))
                        Text(
                            "Local: ${nas.lanHost}:${nas.port}" + (if (nas.remoteHost.isNotBlank()) "   ·   Remote: ${nas.remoteHost}" else ""),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            buildString {
                                append(if (nas.username.isBlank()) "Not signed in" else "User ${nas.username}")
                                append(" · $count apps")
                                st?.cpuPercent?.let { append(" · CPU $it%") }
                                st?.ramPercent?.let { append(" · RAM $it%") }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.padding(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { vm.discover(nas.id) }, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
                                Text("Find apps")
                            }
                            SmallButton("Open QTS", { onOpenQts(nas) })
                        }
                    }
                }
            }
            item {
                Text(
                    "Find apps signs in to QTS and reads the App Center and Container Station. Scan for web apps only " +
                        "knocks on the usual ports, without signing in. Passwords are stored encrypted on this device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(4.dp),
                )
            }
        }
    }

    deleting?.let { nas ->
        val count = state.apps.count { it.nasId == nas.id }
        ConfirmDialog(
            title = "Remove ${nas.name}?",
            text = if (count > 0) "Its $count apps are removed too." else "Its saved password is removed too.",
            confirm = "Remove",
            onConfirm = {
                vm.deleteServer(nas, withApps = true)
                deleting = null
            },
            onDismiss = { deleting = null },
        )
    }
}

/** Add or edit a NAS. [password] in onSave: null = unchanged, "" = remove. */
@Composable
fun NasDialog(
    initial: NasServer?,
    hasPassword: Boolean,
    onSave: (NasServer, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var lan by remember { mutableStateOf(initial?.lanHost ?: "") }
    var remote by remember { mutableStateOf(initial?.remoteHost ?: "") }
    var port by remember { mutableStateOf((initial?.port ?: 8080).toString()) }
    var https by remember { mutableStateOf(initial?.https ?: false) }
    var user by remember { mutableStateOf(initial?.username ?: "") }
    var pass by remember { mutableStateOf("") }

    val portNum = port.toIntOrNull()?.takeIf { it in 1..65535 }
    val lanClean = cleanHost(lan)
    val valid = name.isNotBlank() && lanClean.isNotBlank() && portNum != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add NAS" else "Edit ${initial.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, placeholder = { Text("HOME") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    lan, { lan = it }, label = { Text("Local address") }, placeholder = { Text("192.168.1.20") },
                    supportingText = { Text("IP or name on your home/office network") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    remote, { remote = it }, label = { Text("Remote address (optional)") },
                    supportingText = { Text("ZeroTier/VPN/DDNS address, used automatically when the local one doesn't answer") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    port, { v -> port = v.filter { it.isDigit() }.take(5) }, label = { Text("QTS port") },
                    supportingText = { Text("Control Panel → General Settings (often 8080 or 443)") },
                    isError = portNum == null, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("QTS uses HTTPS", Modifier.weight(1f))
                    Switch(https, { https = it })
                }
                OutlinedTextField(user, { user = it }, label = { Text("QTS user name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                PasswordField(pass, { pass = it }, "Password", placeholder = if (hasPassword) "Unchanged" else null)
                Text(
                    "An administrator account is needed for Container Station (finding and starting containers).",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    val nas = (initial ?: NasServer(name = "", lanHost = "")).copy(
                        name = name.trim(), lanHost = lanClean, remoteHost = cleanHost(remote),
                        port = portNum ?: 8080, https = https, username = user.trim(),
                    )
                    onSave(nas, pass.takeIf { it.isNotEmpty() })
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** "http://10.20.30.40:7676/" → "10.20.30.40" (the port has its own field). */
fun cleanHost(input: String): String =
    input.trim().substringAfter("://").substringBefore('/').let { h ->
        if (h.startsWith("[")) h.substringBefore(']').removePrefix("[") else h.substringBefore(':')
    }
