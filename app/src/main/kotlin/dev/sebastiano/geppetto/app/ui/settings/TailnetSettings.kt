// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.data.TailnetKeyKind
import dev.sebastiano.geppetto.app.data.TailnetProblem
import dev.sebastiano.geppetto.app.data.TailnetState
import dev.sebastiano.geppetto.app.ui.closeOnEscape
import dev.sebastiano.geppetto.app.ui.maclist.SheetButtons
import dev.sebastiano.geppetto.app.ui.maclist.words
import kotlinx.coroutines.launch

/** The key that lets Geppetto list the Macs of the user's tailnet: add, replace and forget it. */
@Composable
internal fun TailnetSettings(tailnet: TailnetState, onKey: suspend (String) -> TailnetProblem?, onForget: () -> Unit) {
    var adding by rememberSaveable { mutableStateOf(false) }
    if (adding) TailnetKeySheet(onKey, onDismiss = { adding = false })
    val title = stringResource(R.string.settings_tailscale)
    val problem = tailnet.problem
    val add = @Composable { LinkRow(stringResource(if (tailnet.hasKey) R.string.settings_tailscale_new else R.string.settings_tailscale_add)) { adding = true } }
    if (!tailnet.hasKey) {
        SettingsGroup(title, { Note(stringResource(problem?.words ?: R.string.settings_tailscale_text)) }, add)
        return
    }
    val state = @Composable {
        Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(problem?.words ?: R.string.settings_tailscale_on), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            ForgetButton(stringResource(R.string.settings_forget_key_title), stringResource(R.string.settings_forget_key_text), onForget)
        }
    }
    if (problem == null || problem == TailnetProblem.NoAnswer) SettingsGroup(title, state) else SettingsGroup(title, state, add)
}

/** Asks for the client secret, and tries it before it is kept. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TailnetKeySheet(onKey: suspend (String) -> TailnetProblem?, onDismiss: () -> Unit) {
    // Not saveable, like a password: it must not be written into the saved instance state.
    var key by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<TailnetProblem?>(null) }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val uris = LocalUriHandler.current
    val kind = TailnetKeyKind.of(key)
    val canSave = kind == TailnetKeyKind.OAuthClient && !checking
    fun save() {
        checking = true
        scope.launch {
            problem = onKey(key)
            checking = false
            if (problem == null) onDismiss()
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = Modifier.closeOnEscape(onDismiss), sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).imePadding().navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.tailnet_key_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.tailnet_key_text), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.tailnet_key_privacy), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // A phone without a browser cannot open it.
            TextButton(onClick = { runCatching { uris.openUri(GUIDE) } }) { Text(stringResource(R.string.tailnet_key_guide)) }
            val wrong = if (kind == TailnetKeyKind.OtherKey) R.string.tailnet_key_other else problem?.wordsForNewKey
            OutlinedTextField(
                value = key,
                // Copied text can have spaces and line breaks around the key, or in it.
                onValueChange = { text -> key = text.filterNot(Char::isWhitespace); problem = null },
                label = { Text(stringResource(R.string.tailnet_key_label)) },
                supportingText = { Text(stringResource(wrong ?: R.string.tailnet_key_hint)) },
                isError = wrong != null,
                enabled = !checking,
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (canSave) save() }),
                modifier = Modifier.fillMaxWidth(),
            )
            if (checking) {
                val words = stringResource(R.string.tailnet_key_checking)
                LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = words })
            }
            SheetButtons(stringResource(R.string.save), onAction = ::save, enabled = canSave, onCancel = onDismiss)
        }
    }
}

/** What to tell the user about a key that was just typed. */
private val TailnetProblem.wordsForNewKey: Int
    @StringRes get() = when (this) {
        TailnetProblem.KeyRefused -> R.string.tailnet_key_refused
        TailnetProblem.NotAllowed -> R.string.tailnet_not_allowed
        TailnetProblem.NoAnswer -> R.string.tailnet_key_offline
        TailnetProblem.NotSaved, TailnetProblem.KeyLost -> R.string.tailnet_key_not_saved
    }

private const val GUIDE = "https://github.com/rock3r/geppetto-android/blob/main/docs/USER-GUIDE.md#list-your-macs-from-tailscale"
