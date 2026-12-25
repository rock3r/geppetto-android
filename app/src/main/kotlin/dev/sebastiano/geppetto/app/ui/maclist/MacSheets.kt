// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.maclist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import dev.sebastiano.geppetto.app.ui.closeOnEscape
import dev.sebastiano.geppetto.app.ui.settings.SwitchRow
import dev.sebastiano.geppetto.app.ui.stage.StageIcons

/** Adds or edits a Mac. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MacEditorSheet(
    draft: MacDraft,
    onChange: (MacDraft) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
    /** Adds the Mac from the code that its helper shows; `null` without a camera. */
    onScan: (() -> Unit)? = null,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = Modifier.closeOnEscape(onDismiss), sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).imePadding().navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (draft.id == null) "Add a Mac" else "Edit Mac", style = MaterialTheme.typography.headlineSmall)
            if (draft.id == null && onScan != null) ScanOffer(onScan)
            OutlinedTextField(
                value = draft.host,
                onValueChange = { onChange(draft.copy(host = it)) },
                label = { Text("Address") },
                supportingText = { Text("Host name or IP address, for example mac-studio.local") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = draft.vpnHost,
                onValueChange = { onChange(draft.copy(vpnHost = it)) },
                label = { Text("VPN address (optional)") },
                supportingText = { Text("Geppetto uses this address when the first one doesn’t answer. For example, the Mac’s Tailscale name or IP address.") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = draft.name,
                onValueChange = { onChange(draft.copy(name = it)) },
                label = { Text("Name (optional)") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = draft.username,
                onValueChange = { onChange(draft.copy(username = it)) },
                label = { Text("User name on the Mac (optional)") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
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
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (draft.isValid) onSave() }),
                modifier = Modifier.fillMaxWidth(),
            )
            SheetButtons("Save", onAction = onSave, enabled = draft.isValid, onCancel = onDismiss)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ScanOffer(onScan: () -> Unit) {
    FilledTonalButton(onClick = onScan, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Icon(StageIcons.Scan, contentDescription = null)
        Text("Scan a code", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 8.dp))
    }
    Text(
        "Geppetto Helper shows the code on the Mac when you choose Pair a Phone. Without the helper, type the address.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Shows that a scanned Mac is being added, or what went wrong. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AddingDialog(adding: Adding, onDismiss: () -> Unit) {
    val problem = adding.problem
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (problem == null) "Adding ${adding.name}…" else "${adding.name} is in the list") },
        text = {
            if (problem == null) LoadingIndicator() else Text("But this phone is not paired with Geppetto Helper there. $problem")
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(if (problem == null) "Cancel" else "OK") } },
    )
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
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(problem, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                }
            }
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text("User name") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (canSignIn) onSignIn(username.trim(), password, remember) }),
                modifier = Modifier.fillMaxWidth(),
            )
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = RoundedCornerShape(20.dp)) {
                SwitchRow(
                    title = "Remember the password",
                    detail = "Kept on this phone only, encrypted with a key from Android's keystore. It is never backed up.",
                    checked = remember,
                    onChange = { remember = it },
                )
            }
            SheetButtons("Connect", onAction = { onSignIn(username.trim(), password, remember) }, enabled = canSignIn, onCancel = onDismiss)
        }
    }
}

/** The two buttons at the bottom of a sheet. The one that does the work is the big one. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SheetButtons(action: String, onAction: () -> Unit, enabled: Boolean, onCancel: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onCancel, shapes = ButtonDefaults.shapes(), modifier = Modifier.heightIn(min = 56.dp)) { Text("Cancel") }
        Button(onClick = onAction, shapes = ButtonDefaults.shapes(), enabled = enabled, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
            Text(action, style = MaterialTheme.typography.titleMedium)
        }
    }
}
