@file:OptIn(ExperimentalMaterial3Api::class)

package app.calm.nashub.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
fun CertificateDialog(host: String, fingerprint: String, problem: String, onTrust: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Trust this certificate?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("The secure certificate of $host $problem.")
                Text("Only trust it if this is your own NAS on a network you know. NAS Hub remembers this exact certificate and asks again if it ever changes.")
                Text("SHA-256 fingerprint", style = MaterialTheme.typography.labelMedium)
                Text(fingerprint, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }
        },
        confirmButton = { TextButton(onClick = onTrust) { Text("Trust") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

@Composable
fun PasswordField(value: String, onChange: (String) -> Unit, label: String, placeholder: String? = null, modifier: Modifier = Modifier) {
    var show by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = if (placeholder != null) { { Text(placeholder) } } else null,
        singleLine = true,
        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { show = !show }) {
                Icon(if (show) Icons.Default.VisibilityOff else Icons.Default.Visibility, if (show) "Hide" else "Show")
            }
        },
        modifier = modifier.fillMaxWidth(),
    )
}

/** Browser-style login box (HTTP authentication), e.g. for SABnzbd or a reverse proxy. */
@Composable
fun WebLoginDialog(host: String, realm: String, failed: Boolean, onLogin: (String, String, Boolean) -> Unit, onCancel: () -> Unit) {
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var keep by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Sign in to $host") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (realm.isNotBlank()) Text(realm, style = MaterialTheme.typography.bodySmall)
                if (failed) Text("That didn't work. Try again.", color = MaterialTheme.colorScheme.error)
                OutlinedTextField(user, { user = it }, label = { Text("User name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                PasswordField(pass, { pass = it }, "Password")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(keep, { keep = it })
                    Text("Remember on this device")
                }
            }
        },
        confirmButton = { TextButton(onClick = { onLogin(user, pass, keep) }, enabled = user.isNotBlank()) { Text("Sign in") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

@Composable
fun CodeDialog(nasName: String, onCode: (String) -> Unit, onCancel: () -> Unit) {
    var code by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("2-step verification") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Enter the code from your authenticator app for $nasName. NAS Hub then stays signed in, so you won't be asked every time.")
                OutlinedTextField(
                    code, { v -> code = v.filter { it.isDigit() }.take(8) },
                    label = { Text("Code") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onCode(code) }, enabled = code.length >= 6) { Text("Continue") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

@Composable
fun NasPasswordDialog(nasName: String, user: String, onPassword: (String) -> Unit, onCancel: () -> Unit) {
    var pass by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Password for $nasName") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("QTS password of $user. It's stored encrypted on this device only.")
                PasswordField(pass, { pass = it }, "Password")
            }
        },
        confirmButton = { TextButton(onClick = { onPassword(pass) }, enabled = pass.isNotEmpty()) { Text("Sign in") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

@Composable
fun TextZoomDialog(initial: Int, onPreview: (Int) -> Unit, onDone: (Int) -> Unit) {
    var value by remember { mutableFloatStateOf(initial.toFloat()) }
    AlertDialog(
        onDismissRequest = { onDone(value.roundToInt()) },
        title = { Text("Text size") },
        text = {
            Column {
                Text("${value.roundToInt()}%", style = MaterialTheme.typography.titleMedium)
                Slider(
                    value = value,
                    onValueChange = {
                        value = (it / 10).roundToInt() * 10f
                        onPreview(value.roundToInt())
                    },
                    valueRange = 50f..200f,
                    steps = 14,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onDone(value.roundToInt()) }) { Text("Done") } },
        dismissButton = {
            TextButton(onClick = {
                value = 100f
                onPreview(100)
            }) { Text("Reset") }
        },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
