// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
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
            Text("Mac shortcuts", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            if (shortcuts != null) TextButton(onClick = { editing = !editing }) { Text(if (editing) "Done" else "Edit") }
        }
        if (shortcuts == null) {
            Row(Modifier.padding(24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator()
                Text("Reading this Mac's shortcut settings…", style = MaterialTheme.typography.bodyLarge)
            }
            return@ModalBottomSheet
        }
        val note = if (editing) {
            "Untick an action to hide it. Tap an action to change its keys. Changes are kept for this Mac on this phone."
        } else {
            shortcuts.note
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
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clickable(role = Role.Button, onClickLabel = "Change the keys for ${action.label}") { changing = action }
                            .padding(start = 12.dp, end = 24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = action !in edits.hidden,
                            onCheckedChange = { onEditsChange(edits.hiding(action, !it)) },
                            modifier = Modifier.semantics { contentDescription = "Show ${action.label}" },
                        )
                        Text(action.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        if (combo == null) {
                            Text("Not set", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            if (action in edits.combos) {
                                Text(
                                    "Yours",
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
                            Text("Undo all my changes")
                        }
                    }
                }
            }
        } else {
            val offered = edits.applyTo(shortcuts)
            if (offered.isEmpty()) {
                Text(
                    "No actions to show. Tap Edit to show some, or to give them keys.",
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
                            .clickable(role = Role.Button, onClickLabel = "Send ${combo.text} to the Mac") {
                                onPick(combo)
                                onDismiss()
                            }
                            .padding(horizontal = 24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(action.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        KeyCaps(combo, Modifier.padding(start = 16.dp))
                    }
                }
                if (helper != null) item(key = "helper") { HelperPanel(helper) }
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

/** A key combination, drawn as the keys to press. */
@Composable
private fun KeyCaps(combo: KeyCombo, modifier: Modifier = Modifier) {
    val keys = MacModifier.entries.filter { it in combo.modifiers }.map { it.symbol } + combo.label
    Row(modifier.clearAndSetSemantics { contentDescription = combo.text }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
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
        title = { Text(action.label) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Keys: " + (key?.let { comboOf(it, modifiers).text } ?: "choose a key"), style = MaterialTheme.typography.titleMedium)
                Text("Modifiers", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (modifier in MacModifier.entries) {
                        FilterChip(
                            selected = modifier in modifiers,
                            onClick = { modifiers = if (modifier in modifiers) modifiers - modifier else modifiers + modifier },
                            label = { Text("${modifier.symbol} ${modifier.name}") },
                        )
                    }
                }
                Text("Key", style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(
                    value = typed,
                    onValueChange = { text ->
                        typed = text.takeLast(1)
                        typed.singleOrNull()?.let(ShortcutKey::character)?.let { key = it }
                    },
                    label = { Text("A letter, digit or sign") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Or a named key:", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (named in ShortcutKey.named) {
                        FilterChip(
                            selected = key == named,
                            onClick = {
                                key = named
                                typed = ""
                            },
                            label = { Text(named.label) },
                            modifier = Modifier.semantics { contentDescription = named.description },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { key?.let { onSave(comboOf(it, modifiers)) } }, enabled = key != null) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (isCustom) TextButton(onClick = onUseMacs) { Text("Use the Mac's") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
