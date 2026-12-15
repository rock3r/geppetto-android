// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.maclist

import dev.sebastiano.geppetto.app.ui.session.DisplaySize
import androidx.compose.runtime.remember
import dev.sebastiano.geppetto.app.BuildConfig
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.AlertDialog
import dev.sebastiano.geppetto.app.ui.closeOnEscape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

/** Adds or edits a Mac. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MacEditorSheet(
    draft: MacDraft,
    onChange: (MacDraft) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = Modifier.closeOnEscape(onDismiss), sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).imePadding().navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (draft.id == null) "Add a Mac" else "Edit Mac", style = MaterialTheme.typography.headlineSmall)
            OutlinedTextField(
                value = draft.host,
                onValueChange = { onChange(draft.copy(host = it)) },
                label = { Text("Address") },
                supportingText = { Text("Host name or IP address, for example mac-studio.local") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = draft.name,
                onValueChange = { onChange(draft.copy(name = it)) },
                label = { Text("Name (optional)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = draft.username,
                onValueChange = { onChange(draft.copy(username = it)) },
                label = { Text("User name on the Mac (optional)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = draft.port,
                onValueChange = { value -> onChange(draft.copy(port = value.filter(Char::isDigit).take(5))) },
                label = { Text("Port") },
                isError = draft.portNumber == null,
                supportingText = { Text(if (draft.portNumber == null) "Enter a port from 1 to 65535" else "Screen Sharing uses 5900") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (draft.isValid) onSave() }),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Button(onClick = onSave, enabled = draft.isValid) { Text("Save") }
            }
        }
    }
}

/** Asks for the Mac account's password before connecting. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignInSheet(
    macName: String,
    initialUsername: String,
    /** Why the previous attempt failed, if it did. */
    problem: String?,
    onSignIn: (username: String, password: String, remember: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var username by rememberSaveable { mutableStateOf(initialUsername) }
    // The password is deliberately not saveable: it must not be written into the saved instance state.
    var password by androidx.compose.runtime.remember { mutableStateOf("") }
    var remember by rememberSaveable { mutableStateOf(false) }
    val canSignIn = username.isNotBlank() && password.isNotEmpty()
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = Modifier.closeOnEscape(onDismiss), sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).imePadding().navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Sign in to $macName", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Use the name and password of an account on the Mac.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (problem != null) {
                Text(problem, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text("User name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (canSignIn) onSignIn(username.trim(), password, remember) }),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("Remember the password", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Kept on this phone only, encrypted with a key from Android's keystore. It is never backed up.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = remember, onCheckedChange = { remember = it })
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Button(onClick = { onSignIn(username.trim(), password, remember) }, enabled = canSignIn) { Text("Connect") }
            }
        }
    }
}

/** App settings. For now, only whether saved passwords need a fingerprint, face or screen-lock check. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    confirmPasswords: Boolean,
    /** False when the phone has no fingerprint, face or screen lock to confirm with. */
    canConfirm: Boolean,
    onConfirmPasswordsChange: (Boolean) -> Unit,
    shareClipboard: Boolean,
    onShareClipboardChange: (Boolean) -> Unit,
    displaySize: DisplaySize,
    onDisplaySizeChange: (DisplaySize) -> Unit,
    /** Macs whose Geppetto Helper this phone is paired with: (helper ID, description). */
    pairedHelpers: List<Pair<String, String>>,
    onForgetHelper: (String) -> Unit,
    onOpenLicences: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = Modifier.closeOnEscape(onDismiss), sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Settings", style = MaterialTheme.typography.headlineSmall)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("Confirm before using a saved password", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        when {
                            !canConfirm -> "Set up a fingerprint, face or screen lock on this phone to use this."
                            else -> "Asks for your fingerprint, face or screen lock each time. Changing this forgets saved passwords."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = confirmPasswords, onCheckedChange = onConfirmPasswordsChange, enabled = canConfirm || confirmPasswords)
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("Share the clipboard", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Text and pictures you copy on the Mac arrive on this phone, and what you copy here goes to the Mac. Passwords copied here are never sent.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = shareClipboard, onCheckedChange = onShareClipboardChange)
            }
            DisplaySizeSection(displaySize, onDisplaySizeChange)
            Text("Geppetto Helper", style = MaterialTheme.typography.titleMedium)
            if (pairedHelpers.isEmpty()) {
                Text(
                    "Not paired with any Mac. Pair from the Shortcuts sheet during a session.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            for ((id, description) in pairedHelpers) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(description, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onForgetHelper(id) }) { Text("Forget") }
                }
            }
            AboutSection(onOpenLicences)
        }
    }
}

/** The app's version, who its code comes from, and the licence texts. */
@Composable
private fun AboutSection(onOpenLicences: () -> Unit) {
    val context = LocalContext.current
    var showing by rememberSaveable { mutableStateOf<String?>(null) }
    Text("About", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
    Text(
        "Geppetto ${BuildConfig.VERSION_NAME}, under the Apache License 2.0. Parts of it are a Kotlin port of " +
            "Marionette by Turing Software.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onOpenLicences) { Text("Open-source licences") }
        TextButton(onClick = { showing = "LICENSE" }) { Text("Geppetto's licence") }
    }
    val name = showing ?: return
    val text = remember(name) {
        runCatching { context.assets.open("legal/$name").bufferedReader().use { it.readText() } }.getOrDefault("")
    }
    AlertDialog(
        onDismissRequest = { showing = null },
        confirmButton = { TextButton(onClick = { showing = null }) { Text("Close") } },
        title = { Text("Apache License 2.0") },
        text = { Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.verticalScroll(rememberScrollState())) },
    )
}

