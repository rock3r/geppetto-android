// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.sebastiano.geppetto.app.BuildConfig
import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.data.TailnetProblem
import dev.sebastiano.geppetto.app.data.TailnetState
import dev.sebastiano.geppetto.app.ui.session.DisplaySize

/** The app's settings, in groups. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(
    confirmPasswords: Boolean,
    /** False when the phone has no fingerprint, face or screen lock to confirm with. */
    canConfirm: Boolean,
    onConfirmPasswordsChange: (Boolean) -> Unit,
    shareClipboard: Boolean,
    onShareClipboardChange: (Boolean) -> Unit,
    playSound: Boolean,
    onPlaySoundChange: (Boolean) -> Unit,
    autocorrect: Boolean,
    onAutocorrectChange: (Boolean) -> Unit,
    displaySize: DisplaySize,
    onDisplaySizeChange: (DisplaySize) -> Unit,
    /** Macs whose Geppetto Helper this phone is paired with: (helper ID, description). */
    pairedHelpers: List<Pair<String, String>>,
    onForgetHelper: (String) -> Unit,
    tailnet: TailnetState,
    /** Tries a new key and keeps it if it works. Returns what is wrong otherwise. */
    onTailnetKey: suspend (String) -> TailnetProblem?,
    onForgetTailnet: () -> Unit,
    onOpenLicences: () -> Unit,
    onReport: () -> Unit,
    onBack: () -> Unit,
) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var showLicence by rememberSaveable { mutableStateOf(false) }
    if (showLicence) LicenceDialog(onDismiss = { showLicence = false })
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back)) }
                },
                scrollBehavior = scroll,
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        // On a wide window the settings keep a readable width instead of stretching.
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 16.dp).padding(top = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                SettingsGroup(stringResource(R.string.settings_display), { DisplaySizeSection(displaySize, onDisplaySizeChange) })
                SettingsGroup(
                    stringResource(R.string.settings_sound),
                    {
                        SwitchRow(
                            title = stringResource(R.string.settings_play_sound),
                            detail = stringResource(R.string.settings_play_sound_detail),
                            checked = playSound,
                            onChange = onPlaySoundChange,
                        )
                    },
                )
                SettingsGroup(
                    stringResource(R.string.settings_keyboard),
                    {
                        SwitchRow(
                            title = stringResource(R.string.settings_autocorrect),
                            detail = stringResource(R.string.settings_autocorrect_detail),
                            checked = autocorrect,
                            onChange = onAutocorrectChange,
                        )
                    },
                )
                SettingsGroup(
                    stringResource(R.string.settings_sharing),
                    {
                        SwitchRow(
                            title = stringResource(R.string.settings_clipboard),
                            detail = stringResource(R.string.settings_clipboard_detail),
                            checked = shareClipboard,
                            onChange = onShareClipboardChange,
                        )
                    },
                    {
                        SwitchRow(
                            title = stringResource(R.string.settings_confirm),
                            detail = if (canConfirm) {
                                stringResource(R.string.settings_confirm_detail)
                            } else {
                                stringResource(R.string.settings_confirm_no_lock)
                            },
                            checked = confirmPasswords,
                            onChange = onConfirmPasswordsChange,
                            enabled = canConfirm || confirmPasswords,
                        )
                    },
                )
                if (pairedHelpers.isEmpty()) {
                    SettingsGroup(stringResource(R.string.geppetto_helper), { Note(stringResource(R.string.settings_no_helpers)) })
                } else {
                    SettingsGroup(
                        stringResource(R.string.geppetto_helper),
                        *pairedHelpers.map { (id, description) -> @Composable { HelperRow(description) { onForgetHelper(id) } } }.toTypedArray(),
                    )
                }
                TailnetSettings(tailnet, onTailnetKey, onForgetTailnet)
                SettingsGroup(stringResource(R.string.settings_help), { LinkRow(stringResource(R.string.report_problem), onReport) })
                SettingsGroup(
                    stringResource(R.string.settings_about),
                    {
                        Note(
                            stringResource(R.string.settings_about_text, BuildConfig.VERSION_NAME),
                        )
                    },
                    { LinkRow(stringResource(R.string.licences), onOpenLicences) },
                    { LinkRow(stringResource(R.string.settings_own_licence)) { showLicence = true } },
                )
            }
        }
    }
}

/** A title and its settings, joined into one block: round outside, nearly square where they meet. */
@Composable
internal fun SettingsGroup(title: String, vararg items: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 4.dp, bottom = 10.dp).semantics { heading() },
        )
        items.forEachIndexed { index, item ->
            val top = if (index == 0) 24.dp else 6.dp
            val bottom = if (index == items.lastIndex) 24.dp else 6.dp
            Surface(
                shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
                content = item,
            )
        }
    }
}

/** Material's own, with a ring that stays inside the roundest card a row can be in. Otherwise the card cuts its corners. */
@Composable
internal fun rowIndication() = ripple(focusRingShape = RoundedCornerShape(24.dp))

/** A setting that is on or off. The whole row switches it. */
@Composable
internal fun SwitchRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Row(
        modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange, interactionSource = null, indication = rowIndication())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun HelperRow(description: String, onForget: () -> Unit) {
    val title = stringResource(R.string.settings_forget_helper_title, description)
    Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(description, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        ForgetButton(title, stringResource(R.string.settings_forget_helper_text), onForget)
    }
}

/** Asks first: what it forgets does not come back without the Mac, or without a new key. */
@Composable
internal fun ForgetButton(title: String, text: String, onForget: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { asking = true }) { Text(stringResource(R.string.settings_forget)) }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(title) },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { asking = false; onForget() }) { Text(stringResource(R.string.settings_forget)) } },
            dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
internal fun LinkRow(title: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick, interactionSource = null, indication = rowIndication()).heightIn(min = 56.dp).padding(start = 20.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
    }
}

@Composable
internal fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
    )
}

/** Geppetto's own licence, from the copy the build puts in the app. */
@Composable
private fun LicenceDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val text = remember {
        runCatching { context.assets.open("legal/LICENSE").bufferedReader().use { it.readText() } }.getOrDefault("")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        title = { Text(stringResource(R.string.apache_licence)) },
        text = { Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.verticalScroll(rememberScrollState())) },
    )
}
