// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.shortcuts.KeyCombo
import dev.sebastiano.geppetto.app.shortcuts.MacAction
import dev.sebastiano.geppetto.app.shortcuts.MacModifier
import dev.sebastiano.geppetto.app.shortcuts.ShortcutEdits
import dev.sebastiano.geppetto.app.shortcuts.ShortcutKey
import dev.sebastiano.geppetto.app.shortcuts.ShortcutSet
import dev.sebastiano.geppetto.app.shortcuts.comboOf
import dev.sebastiano.geppetto.app.ui.closeOnEscape

/**
 * The Mac's system actions. Picking one sends its key combination to the Mac and closes the sheet,
 * so the user sees what it did. Edit lets the user hide actions and change their keys; the changes
 * are kept for this Mac only.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShortcutsSheet(
    shortcuts: ShortcutSet?,
    edits: ShortcutEdits,
    onEditsChange: (ShortcutEdits) -> Unit,
    helper: HelperSheetState?,
    onPick: (KeyCombo) -> Unit,
    onDismiss: () -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var changing by remember { mutableStateOf<MacAction?>(null) }
    // The sheet has its own window, where the navigation bar shows even while the session hides the
    // bars, and then reports no size for it: keep the rows above the bar's full size. The sheet opens
    // all the way, so no action starts out of sight.
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.closeOnEscape(onDismiss),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        contentWindowInsets = { WindowInsets.navigationBarsIgnoringVisibility.only(WindowInsetsSides.Bottom) },
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.shortcuts_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            if (shortcuts != null) TextButton(onClick = { editing = !editing }) { Text(if (editing) stringResource(R.string.done) else stringResource(R.string.edit)) }
        }
        if (shortcuts == null) {
            Row(Modifier.padding(24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator()
                Text(stringResource(R.string.shortcuts_reading), style = MaterialTheme.typography.bodyLarge)
            }
            return@ModalBottomSheet
        }
        val note = if (editing) {
            stringResource(R.string.shortcuts_edit_hint)
        } else {
            shortcuts.note?.text()
        }
        note?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
        }
        if (editing) {
            LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                items(MacAction.entries.toList(), key = { it.name }) { action ->
                    val combo = edits.comboFor(action, shortcuts)
                    val name = action.label.text()
                    val show = stringResource(R.string.shortcuts_show, name)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.shortcuts_change, name)) { changing = action }
                            .padding(start = 12.dp, end = 24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = action !in edits.hidden,
                            onCheckedChange = { onEditsChange(edits.hiding(action, !it)) },
                            modifier = Modifier.semantics { contentDescription = show },
                        )
                        Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        if (combo == null) {
                            Text(stringResource(R.string.shortcuts_not_set), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            if (action in edits.combos) {
                                Text(
                                    stringResource(R.string.shortcuts_yours),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(end = 8.dp),
                                )
                            }
                            KeyCaps(combo)
                        }
                    }
                }
                if (!edits.isEmpty) {
                    item {
                        TextButton(onClick = { onEditsChange(ShortcutEdits()) }, modifier = Modifier.padding(horizontal = 12.dp)) {
                            Text(stringResource(R.string.shortcuts_undo))
                        }
                    }
                }
            }
        } else {
            val offered = edits.applyTo(shortcuts)
            if (offered.isEmpty()) {
                Text(
                    stringResource(R.string.shortcuts_none),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(24.dp),
                )
            }
            LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                if (helper != null) {
                    item(key = "desktops") {
                        DesktopsSection(helper, comboFor = { edits.comboFor(it, shortcuts) }) {
                            onPick(it)
                            onDismiss()
                        }
                    }
                }
                items(offered, key = { it.first.name }) { (action, combo) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.shortcuts_send, combo.words())) {
                                onPick(combo)
                                onDismiss()
                            }
                            .padding(horizontal = 24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(action.label.text(), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        KeyCaps(combo, Modifier.padding(start = 16.dp))
                    }
                }
            }
        }
    }
    val action = changing
    if (action != null && shortcuts != null) {
        ComboDialog(
            action = action,
            current = edits.comboFor(action, shortcuts),
            isCustom = action in edits.combos,
            onSave = {
                onEditsChange(edits.withCombo(action, it))
                changing = null
            },
            onUseMacs = {
                onEditsChange(edits.withCombo(action, null))
                changing = null
            },
            onDismiss = { changing = null },
        )
    }
}

/** The words on a key. Only the space bar has any that depend on the language. */
@Composable
private fun keyLabel(label: String) = if (label == ShortcutKey.SPACE) stringResource(R.string.key_space) else label

/** The combination the way macOS writes it. */
@Composable
private fun KeyCombo.words() = MacModifier.entries.filter { it in modifiers }.joinToString("") { it.symbol } + keyLabel(label)

@get:StringRes
private val MacModifier.title: Int
    get() = when (this) {
        MacModifier.Control -> R.string.key_control
        MacModifier.Option -> R.string.key_option
        MacModifier.Shift -> R.string.key_shift
        MacModifier.Command -> R.string.key_command
    }

/** A key combination, drawn as the keys to press. */
@Composable
private fun KeyCaps(combo: KeyCombo, modifier: Modifier = Modifier) {
    val keys = MacModifier.entries.filter { it in combo.modifiers }.map { it.symbol } + keyLabel(combo.label)
    val words = combo.words()
    Row(modifier.clearAndSetSemantics { contentDescription = words }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (label in keys) {
            Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                Box(Modifier.sizeIn(minWidth = 34.dp, minHeight = 34.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                    Text(label, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

/** Picks the modifiers and the key for one action. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ComboDialog(
    action: MacAction,
    current: KeyCombo?,
    isCustom: Boolean,
    onSave: (KeyCombo) -> Unit,
    onUseMacs: () -> Unit,
    onDismiss: () -> Unit,
) {
    var modifiers by remember { mutableStateOf(current?.modifiers ?: emptySet()) }
    var key by remember {
        mutableStateOf(
            current?.let { combo ->
                ShortcutKey.named.firstOrNull { it.label == combo.label } ?: combo.label.singleOrNull()?.let(ShortcutKey::character)
            },
        )
    }
    var typed by remember { mutableStateOf(key?.takeIf { it !in ShortcutKey.named }?.label ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(action.label.text()) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(key?.let { stringResource(R.string.shortcuts_keys, comboOf(it, modifiers).words()) } ?: stringResource(R.string.shortcuts_no_key), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.shortcuts_modifiers), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (modifier in MacModifier.entries) {
                        FilterChip(
                            selected = modifier in modifiers,
                            onClick = { modifiers = if (modifier in modifiers) modifiers - modifier else modifiers + modifier },
                            label = { Text("${modifier.symbol} ${stringResource(modifier.title)}") },
                        )
                    }
                }
                Text(stringResource(R.string.shortcuts_key), style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(
                    value = typed,
                    onValueChange = { text ->
                        typed = text.takeLast(1)
                        typed.singleOrNull()?.let(ShortcutKey::character)?.let { key = it }
                    },
                    label = { Text(stringResource(R.string.shortcuts_character)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.shortcuts_named_key), style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (named in ShortcutKey.named) {
                        val description = named.description?.text() ?: keyLabel(named.label)
                        FilterChip(
                            selected = key == named,
                            onClick = {
                                key = named
                                typed = ""
                            },
                            label = { Text(keyLabel(named.label)) },
                            modifier = Modifier.semantics { contentDescription = description },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { key?.let { onSave(comboOf(it, modifiers)) } }, enabled = key != null) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            Row {
                if (isCustom) TextButton(onClick = onUseMacs) { Text(stringResource(R.string.shortcuts_use_macs)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}
