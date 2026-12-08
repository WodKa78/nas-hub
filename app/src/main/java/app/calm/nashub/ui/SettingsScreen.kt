@file:OptIn(ExperimentalMaterial3Api::class)

package app.calm.nashub.ui

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.calm.nashub.MainActivity
import app.calm.nashub.data.AppState
import app.calm.nashub.data.UpdateState

@Composable
fun SettingsScreen(activity: MainActivity, state: AppState, modifier: Modifier = Modifier) {
    val vm = activity.vm
    val s = state.settings
    val update by vm.update.collectAsStateWithLifecycle()
    var confirmClear by remember { mutableStateOf(false) }
    var confirmCerts by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { TopAppBar(title = { Text("Settings") }) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SectionHeader("Look")
            ChoiceRow("Theme", listOf("system" to "System", "light" to "Light", "dark" to "Dark"), s.theme) { v ->
                vm.updateSettings { it.copy(theme = v) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                SwitchRow("Colours from wallpaper", "Material You colours instead of NAS Hub's teal.", s.dynamicColor) { v ->
                    vm.updateSettings { it.copy(dynamicColor = v) }
                }
            }
            ChoiceRow("App tiles", listOf("normal" to "Normal", "large" to "Large"), s.tileSize) { v ->
                vm.updateSettings { it.copy(tileSize = v) }
            }

            SectionHeader("Open apps")
            ChoiceRow(
                "Keep open in the background",
                listOf(3, 6, 9, 12).map { it.toString() to "$it apps" },
                s.maxTabs.toString(),
            ) { v ->
                val n = v.toInt()
                vm.updateSettings { it.copy(maxTabs = n) }
                activity.tabs.trim(n)
            }
            Text(
                "Open apps keep their page (and your place in it) while you switch. More uses more memory.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SwitchRow("Online checks", "Green/red dots on tiles, NAS status, CPU and memory. Checked every 2 minutes while NAS Hub is open.", s.statusChecks) { v ->
                vm.updateSettings { it.copy(statusChecks = v) }
                if (v) vm.refresh()
            }

            SectionHeader("Privacy and security")
            val lockAvailable = activity.canUseLock()
            SwitchRow(
                "App lock",
                if (lockAvailable) "Fingerprint, face or screen lock after NAS Hub was away for a minute."
                else "Set up a screen lock on this device first.",
                s.appLock && lockAvailable,
                enabled = lockAvailable,
            ) { v -> vm.updateSettings { it.copy(appLock = v) } }
            ActionRow("Sign out of all web pages", "Closes the open apps and deletes their cookies and stored data.") { confirmClear = true }
            ActionRow("Forget trusted certificates", "NAS Hub will ask again before opening pages with a self-signed certificate.") { confirmCerts = true }

            SectionHeader("Setup")
            Text(
                "Move your NAS list and app tiles to another phone or tablet. Passwords are not included.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                OutlinedButton(onClick = { activity.exportLauncher.launch("nas-hub-setup.json") }) { Text("Save setup") }
                OutlinedButton(onClick = { activity.importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Text("Load setup") }
            }

            SectionHeader("Updates")
            Text("NAS Hub ${vm.versionName}", style = MaterialTheme.typography.bodyMedium)
            UpdateRow(update, onCheck = { vm.checkForUpdate() }, onInstall = { vm.installUpdate() })

            HorizontalDivider(Modifier.padding(vertical = 16.dp))
            Text(
                "NAS Hub opens the web pages of your QNAP's apps inside the app. It talks only to your NAS and, for updates, to GitHub.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 24.dp),
            )
        }
    }

    if (confirmClear) {
        ConfirmDialog("Sign out everywhere?", "You'll need to sign in again in each app.", "Sign out",
            onConfirm = { confirmClear = false; activity.clearWebData() }, onDismiss = { confirmClear = false })
    }
    if (confirmCerts) {
        ConfirmDialog("Forget certificates?", "Pages with their own certificate will ask again.", "Forget",
            onConfirm = { confirmCerts = false; vm.forgetCertificates(); vm.toast("Certificates forgotten") }, onDismiss = { confirmCerts = false })
    }
}

@Composable
private fun UpdateRow(update: UpdateState, onCheck: () -> Unit, onInstall: () -> Unit) {
    Column(Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when (update) {
            UpdateState.Idle, UpdateState.UpToDate -> {
                if (update == UpdateState.UpToDate) Text("You have the latest version.", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = onCheck) { Text("Check for updates") }
            }
            UpdateState.Checking -> Text("Checking…")
            is UpdateState.Available -> Button(onClick = onInstall) { Text("Update to ${update.info.versionName}") }
            is UpdateState.NeedsPermission -> {
                Text("Allow NAS Hub to install apps (Android asks once), then come back.", style = MaterialTheme.typography.bodySmall)
                Button(onClick = onInstall) { Text("Continue update") }
            }
            is UpdateState.Downloading -> {
                Text("Downloading ${update.info.versionName}… ${update.percent}%")
                LinearProgressIndicator(progress = { update.percent / 100f }, modifier = Modifier.fillMaxWidth())
            }
            UpdateState.Installing -> Text("Installing…")
            is UpdateState.Failed -> {
                Text(update.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = onCheck) { Text("Try again") }
            }
        }
    }
}

@Composable
private fun ChoiceRow(title: String, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (key, label) ->
                FilterChip(selected = selected == key, onClick = { onSelect(key) }, label = { Text(label) })
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, text: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun ActionRow(title: String, text: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
