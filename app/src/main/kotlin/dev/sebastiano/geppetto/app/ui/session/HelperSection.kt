// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.sebastiano.geppetto.app.helper.HelperDisplay
import dev.sebastiano.geppetto.app.helper.HelperDisplaySpaces
import dev.sebastiano.geppetto.app.helper.HelperSetup
import dev.sebastiano.geppetto.app.helper.HelperSpace
import dev.sebastiano.geppetto.app.helper.HelperStatus
import dev.sebastiano.geppetto.app.shortcuts.KeyCombo
import dev.sebastiano.geppetto.app.shortcuts.MacAction
import dev.sebastiano.geppetto.app.ui.closeOnEscape
import kotlinx.coroutines.launch

/** What [PairForm] can do. */
class PairActions(
    /** Pairs with a code; returns a message for the user on failure. */
    val onPair: suspend (String) -> String?,
    /** How asking the Mac for a code goes. */
    val codeRequest: HelperSetup.CodeRequest,
    /** Has the Mac show a pairing code. Returns whether it does. */
    val onShowCode: suspend () -> Boolean,
    /** Reads the code of the helper with this ID from the Mac's picture; `null` if it is not there. */
    val onReadCode: suspend (String) -> String?,
)

/** What the session's sheets show about Geppetto Helper and what it told. */
class HelperSheetState(
    val status: HelperStatus,
    val displays: List<HelperDisplay>,
    val spaces: List<HelperDisplaySpaces>,
    val pairing: PairActions,
    val onRetry: () -> Unit,
    /** Looks for the helper now; returns a message for the user if none answers. */
    val onLook: suspend () -> String?,
    /** Copies the helper to the Mac; `null` if this app came without one. */
    val onInstall: (() -> Unit)? = null,
    /** Updates the connected helper; `null` if it is up to date. */
    val onUpdate: (() -> Unit)? = null,
)

/** The desktop actions, in order: "Switch to Desktop 1" to 9. */
private val desktopActions = listOf(
    MacAction.Desktop1, MacAction.Desktop2, MacAction.Desktop3, MacAction.Desktop4, MacAction.Desktop5,
    MacAction.Desktop6, MacAction.Desktop7, MacAction.Desktop8, MacAction.Desktop9,
)

/**
 * The Mac's desktops, from the helper. Tapping one sends its "Switch to Desktop N" shortcut: the
 * helper cannot switch desktops itself without breaking the Dock (docs/HELPER.md).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopsSection(state: HelperSheetState, comboFor: (MacAction) -> KeyCombo?, onPick: (KeyCombo) -> Unit) {
    val withDesktops = state.spaces.filter { display -> display.spaces.any { it.type == HelperSpace.Type.Desktop } }
    if (withDesktops.isEmpty()) return
    var anyMissing = false
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (display in withDesktops) {
            val name = state.displays.firstOrNull { it.uuid.equals(display.display, ignoreCase = true) }?.name
            Text(
                if (withDesktops.size > 1 && name != null) "Desktops on $name" else "Desktops",
                style = MaterialTheme.typography.titleSmall,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // macOS numbers desktops across all displays for its "Switch to Desktop N" shortcuts
                // only when displays share Spaces; with separate Spaces the numbers count on the
                // display that has the pointer. Numbering per display matches the common case.
                var number = 0
                for (space in display.spaces) {
                    if (space.type == HelperSpace.Type.Desktop) number++
                    // A copy: the semantics block runs later, when number has its last value.
                    val desktop = number
                    val label = if (space.type == HelperSpace.Type.Desktop) "$desktop" else "Full screen"
                    val combo = if (space.type == HelperSpace.Type.Desktop) desktopActions.getOrNull(desktop - 1)?.let(comboFor) else null
                    if (space.type == HelperSpace.Type.Desktop && combo == null) anyMissing = true
                    FilterChip(
                        selected = space.id == display.current,
                        onClick = { combo?.let(onPick) },
                        enabled = combo != null,
                        label = { Text(label) },
                        modifier = Modifier.semantics {
                            contentDescription = if (space.type == HelperSpace.Type.Desktop) "Desktop $desktop" else "Full-screen app"
                        },
                    )
                }
            }
        }
        if (anyMissing) {
            Text(
                "To switch by tapping, turn on \"Switch to Desktop\" shortcuts in the Mac's Keyboard settings, or give them keys with Edit.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Whether the helper waits for the user: to pair, to try again or to update. */
internal fun HelperSheetState.needsUser() = status is HelperStatus.CanPair || status is HelperStatus.Failed || onUpdate != null

/** One word or two on the helper, for the button in the controls. */
internal fun HelperStatus.summary() = when (this) {
    HelperStatus.NotFound -> "Not found"
    is HelperStatus.CanPair -> if (showsCode) "Ready to pair" else "Not paired"
    is HelperStatus.Connected -> "Connected"
    is HelperStatus.Failed -> "Not connected"
}

/** Geppetto Helper's own sheet: its state, and everything the user can do about it. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HelperSheet(state: HelperSheetState, onDismiss: () -> Unit) = ModalBottomSheet(
    onDismissRequest = onDismiss,
    modifier = Modifier.closeOnEscape(onDismiss),
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    contentWindowInsets = { WindowInsets.navigationBarsIgnoringVisibility.only(WindowInsetsSides.Bottom) },
) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Geppetto Helper", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        when (val status = state.status) {
            HelperStatus.NotFound -> {
                Note(
                    "Geppetto Helper on the Mac reads its shortcuts and desktops, and opens this keyboard when you click a text field. " +
                        "To pair it, choose Pair a Phone in its menu on the Mac, or open the Geppetto Helper app again.",
                )
                LookForHelper(state.onLook)
                state.onInstall?.let { TextButton(onClick = it) { Text("Add the helper to this Mac") } }
            }
            is HelperStatus.CanPair -> PairForm(status, state.pairing, fieldWithoutCode = !status.takesRequests)
            is HelperStatus.Connected -> {
                Note(
                    if (status.focusWatched) {
                        "Connected on ${status.computerName}. The keyboard opens when you click a text field."
                    } else {
                        "Connected on ${status.computerName}. To open the keyboard by itself, choose Allow Accessibility… in Geppetto Helper's menu on the Mac."
                    },
                )
                state.onUpdate?.let { TextButton(onClick = it) { Text("Update the helper") } }
            }
            is HelperStatus.Failed -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(status.message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = state.onRetry) { Text("Try again") }
            }
        }
    }
}

@Composable
private fun LookForHelper(onLook: suspend () -> String?) {
    var problem by remember { mutableStateOf<String?>(null) }
    var looking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Button(
        onClick = {
            looking = true
            problem = null
            scope.launch {
                problem = onLook()
                looking = false
            }
        },
        enabled = !looking,
    ) { Text(if (looking) "Looking for the helper…" else "Pair with the helper") }
    problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
}

/**
 * Pairs with one tap: the Mac shows its code, and Geppetto reads it from the picture. The six digits are for a
 * helper that cannot be asked, and for when the picture did not help.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PairForm(
    status: HelperStatus.CanPair,
    actions: PairActions,
    /** Offers the field even if the Mac says that it shows no code: a helper from before 0.2.0 cannot tell. */
    fieldWithoutCode: Boolean,
    /** Whether there is a field to type the code in. */
    onField: (Boolean) -> Unit = {},
) {
    var code by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf<String?>(null) }
    var typesCode by remember { mutableStateOf(false) }
    var typedWrong by remember { mutableStateOf(false) }
    var showsCode by remember { mutableStateOf(status.showsCode) }
    // The Mac hides the code as soon as it accepts it, a moment before the helper is connected.
    LaunchedEffect(status.showsCode, working) { if (working == null) showsCode = status.showsCode }
    val scope = rememberCoroutineScope()
    suspend fun pairWith(digits: String) {
        working = "Pairing…"
        problem = actions.onPair(digits)
        // After a success this form goes away: leave it as it is until then.
        if (problem != null) {
            working = null
            code = ""
        }
    }
    fun submit() {
        if (code.length != 6 || working != null) return
        problem = null
        typedWrong = false
        scope.launch {
            pairWith(code)
            typedWrong = problem != null
        }
    }
    fun pairFromPicture() {
        if (working != null) return
        problem = null
        working = "Asking the Mac…"
        scope.launch {
            if (!status.showsCode && !actions.onShowCode()) {
                working = null
                return@launch
            }
            working = "Reading the code…"
            val digits = actions.onReadCode(status.helper.helperId)
            if (digits != null) {
                pairWith(digits)
                if (problem != null) typesCode = true
            } else {
                working = null
                typesCode = true
                problem = "Geppetto could not read the code from the picture."
            }
        }
    }
    val hasField = if (status.takesRequests) typesCode && showsCode else showsCode || fieldWithoutCode
    val currentOnField by rememberUpdatedState(onField)
    DisposableEffect(hasField) {
        currentOnField(hasField)
        onDispose { currentOnField(false) }
    }
    val user = status.helper.userName.takeIf { it.isNotBlank() }?.let { " for $it" }.orEmpty()
    val helper = "The helper on ${status.helper.computerName}$user"
    Note(
        when {
            hasField && showsCode -> "$helper is ready to pair. Type the six-digit code it shows on the Mac."
            status.takesRequests -> buildString {
                append("$helper is not paired with this phone. ")
                val failed = actions.codeRequest.problem
                if (failed != null) append("$failed Try again, or choose Pair a Phone in its menu on the Mac.")
                else append("Tap Pair: the Mac shows a code, and Geppetto reads it for you.")
            }
            else -> buildString {
                append("$helper is not paired with this phone. ")
                append("To get a code, open Geppetto Helper on the Mac again, or choose Pair a Phone in its menu.")
                append(if (fieldWithoutCode) " Then type the code here." else " Geppetto then asks for the code.")
            }
        },
    )
    problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
    if (hasField) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = code,
                // Not readOnly: that closes the keyboard, and the card jumps.
                onValueChange = { text -> if (working == null) code = text.filter(Char::isDigit).take(6) },
                label = { Text("Code") },
                singleLine = true,
                isError = typedWrong,
                // The keyboard covers the Pair button in landscape: its Done key pairs as well.
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.weight(1f),
            )
            // The field keeps 8 dp over its outline for the label. The button lines up with the outline.
            Button(onClick = ::submit, enabled = code.length == 6, modifier = Modifier.padding(top = 8.dp)) { PairLabel(working) }
        }
    } else if (status.takesRequests) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = ::pairFromPicture) { PairLabel(working) }
            if (showsCode && working == null) TextButton(onClick = { typesCode = true }) { Text("Type the code") }
        }
    }
}

@Composable
private fun PairLabel(working: String?) {
    if (working != null) {
        CircularProgressIndicator(Modifier.padding(end = 8.dp).size(18.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
    }
    Text(working ?: "Pair")
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
