@file:OptIn(ExperimentalMaterial3Api::class)

package app.calm.nashub.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.calm.nashub.data.AppEntry
import app.calm.nashub.data.NasServer
import app.calm.nashub.data.Sources
import app.calm.nashub.data.urlFor

/**
 * Add an app by address, or edit one. An app on a NAS is stored as port + path so it keeps working
 * when the NAS switches between its local and remote address; "Fixed address" stores the full address instead.
 */
@Composable
fun AppEditorDialog(
    initial: AppEntry?,
    servers: List<NasServer>,
    hostFor: (NasServer) -> String,
    onSave: (AppEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    val firstNas = servers.firstOrNull()
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var nasId by remember { mutableStateOf(if (initial == null) firstNas?.id else initial.nasId) }
    var fixed by remember { mutableStateOf(initial?.url?.isNotBlank() ?: (firstNas == null)) }
    var url by remember {
        mutableStateOf(
            initial?.let { app ->
                val nas = servers.firstOrNull { it.id == app.nasId }
                app.urlFor(nas, nas?.let(hostFor))
            } ?: "http://"
        )
    }
    var port by remember { mutableStateOf(initial?.port?.toString() ?: "") }
    var path by remember { mutableStateOf(initial?.path ?: "/") }
    var https by remember { mutableStateOf(initial?.scheme == "https") }
    var desktop by remember { mutableStateOf(initial?.desktopMode ?: false) }
    var nasMenu by remember { mutableStateOf(false) }

    val nas = servers.firstOrNull { it.id == nasId }
    val relative = nas != null && !fixed
    val portNum = port.trim().toIntOrNull()?.takeIf { it in 1..65535 }
    val portOk = port.isBlank() || portNum != null
    val normalizedUrl = url.trim().let { if (it.contains("://")) it else "http://$it" }
    val urlOk = normalizedUrl.length > "http://".length + 1 && (normalizedUrl.startsWith("http://") || normalizedUrl.startsWith("https://"))
    val valid = name.isNotBlank() && if (relative) portOk else urlOk

    fun build(): AppEntry {
        val base = initial ?: AppEntry(name = "", source = Sources.MANUAL)
        return if (relative) {
            base.copy(
                name = name.trim(), nasId = nas!!.id, url = "",
                scheme = if (https) "https" else "http", port = portNum,
                path = path.trim().ifBlank { "/" }.let { if (it.startsWith("/")) it else "/$it" },
                desktopMode = desktop,
            )
        } else {
            base.copy(name = name.trim(), nasId = nas?.id, url = normalizedUrl, desktopMode = desktop)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add app" else "Edit ${initial.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())

                Text("On NAS", style = MaterialTheme.typography.labelMedium)
                Box {
                    OutlinedButton(onClick = { nasMenu = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(nas?.name ?: "None (address outside the NAS)", Modifier.weight(1f))
                        Icon(Icons.Default.ArrowDropDown, null)
                    }
                    DropdownMenu(nasMenu, { nasMenu = false }) {
                        servers.forEach { s ->
                            DropdownMenuItem(text = { Text(s.name) }, onClick = { nasId = s.id; nasMenu = false })
                        }
                        DropdownMenuItem(text = { Text("None") }, onClick = { nasId = null; fixed = true; nasMenu = false })
                    }
                }

                if (nas != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Fixed address")
                            Text(
                                "For a container with its own IP. Off: follows the NAS's local/remote address.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(fixed, { fixed = it })
                    }
                }

                if (relative) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            port, { v -> port = v.filter { it.isDigit() }.take(5) },
                            label = { Text("Port") }, placeholder = { Text("${nas!!.port}") },
                            isError = !portOk, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.width(110.dp),
                        )
                        OutlinedTextField(path, { path = it }, label = { Text("Path") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("HTTPS", Modifier.weight(1f))
                        Switch(https, { https = it })
                    }
                    Text(
                        build().urlFor(nas, nas?.let(hostFor)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    OutlinedTextField(
                        url, { url = it }, label = { Text("Address") }, placeholder = { Text("http://192.168.1.20:8096") },
                        isError = url.length > 8 && !urlOk, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Desktop site")
                        Text(
                            "For pages that only work well on a computer (e.g. QTS).",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(desktop, { desktop = it })
                }
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onSave(build()) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
