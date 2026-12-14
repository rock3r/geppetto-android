// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * The session's controls: a small handle at the top edge, which opens a strip of buttons. The
 * handle can be dragged along the edge, so it does not cover what the user needs on the Mac.
 */
@Composable
fun ControlStrip(
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    keyboardOpen: Boolean,
    onKeyboard: () -> Unit,
    onShortcuts: () -> Unit,
    onFiles: () -> Unit,
    trackpad: Boolean,
    onTrackpad: (Boolean) -> Unit,
    externalScreenName: String?,
    showOnExternal: Boolean,
    onShowOnExternal: (Boolean) -> Unit,
    zoomed: Boolean,
    onFit: () -> Unit,
    onScreenshot: () -> Unit,
    recording: Boolean,
    onRecord: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var shift by rememberSaveable { mutableFloatStateOf(0f) }
    var width by remember { mutableStateOf(0) }
    var ownWidth by remember { mutableStateOf(0) }
    Box(modifier.fillMaxWidth().onSizeChanged { width = it.width }) {
        val limit = ((width - ownWidth) / 2f).coerceAtLeast(0f)
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .offset { IntOffset(shift.coerceIn(-limit, limit).roundToInt(), 0) }
                .onSizeChanged { ownWidth = it.width }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { change, amount ->
                        change.consume()
                        shift = (shift + amount).coerceIn(-limit, limit)
                    }
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (open) {
                Surface(
                    // On a narrow screen the buttons scroll sideways rather than run off the edge.
                    // Disconnect stays outside the scrolling part, so it is always visible.
                    modifier = Modifier.widthIn(max = with(LocalDensity.current) { width.toDp() }),
                    shape = RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 3.dp,
                ) {
                    Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TextButton(
                            onClick = onKeyboard,
                            modifier = Modifier.semantics { stateDescription = if (keyboardOpen) "Open" else "Closed" },
                        ) { Text(if (keyboardOpen) "Hide keyboard" else "Keyboard") }
                        TextButton(onClick = onShortcuts) { Text("Shortcuts") }
                        TextButton(onClick = onFiles) { Text("Files") }
                        // Says the mode the touch is in now; a tap switches to the other one.
                        TextButton(
                            onClick = { onTrackpad(!trackpad) },
                            modifier = Modifier.semantics { stateDescription = if (trackpad) "Trackpad mode" else "Direct mode" },
                        ) { Text(if (trackpad) "Trackpad" else "Direct") }
                        if (externalScreenName != null) {
                            TextButton(
                                onClick = { onShowOnExternal(!showOnExternal) },
                                modifier = Modifier.semantics {
                                    stateDescription = if (showOnExternal) "Showing on $externalScreenName" else "Showing on this phone"
                                },
                            ) { Text(if (showOnExternal) "Show on phone" else "Show on external screen") }
                        }
                        if (zoomed) TextButton(onClick = onFit) { Text("Fit") }
                        TextButton(onClick = onScreenshot) { Text("Screenshot") }
                        TextButton(onClick = onRecord) { Text(if (recording) "Stop recording" else "Record") }
                    }
                    TextButton(onClick = onDisconnect) { Text("Disconnect") }
                    }
                }
            }
            Surface(
                onClick = { onOpenChange(!open) },
                shape = RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (open) 1f else 0.8f),
                modifier = Modifier
                    .sizeIn(minWidth = 64.dp, minHeight = 48.dp)
                    .semantics { contentDescription = if (open) "Hide session controls" else "Show session controls" },
            ) {
                Box(Modifier.size(width = 64.dp, height = 32.dp), contentAlignment = Alignment.Center) {
                    Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = null)
                }
            }
        }
    }
}

/**
 * The keys a phone keyboard lacks, shown above it: Esc, Tab, the Mac's modifiers, the arrows, and
 * a second set with the F-keys and the navigation keys.
 */
@Composable
fun ExtraKeysRow(keyboard: KeyboardInput, modifier: Modifier = Modifier) {
    var more by rememberSaveable { mutableStateOf(false) }
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!more) {
                KeyButton("esc", "Escape") { keyboard.tap(KeyboardInput.ESCAPE) }
                KeyButton("tab", "Tab") { keyboard.tap(KeyboardInput.TAB) }
                for (modifierKey in KeyboardInput.Modifier.entries) ModifierButton(keyboard, modifierKey)
                KeyButton("←", "Left arrow") { keyboard.tap(KeyboardInput.LEFT) }
                KeyButton("↑", "Up arrow") { keyboard.tap(KeyboardInput.UP) }
                KeyButton("↓", "Down arrow") { keyboard.tap(KeyboardInput.DOWN) }
                KeyButton("→", "Right arrow") { keyboard.tap(KeyboardInput.RIGHT) }
            } else {
                for (number in 1..12) KeyButton("F$number", "F$number") { keyboard.tap(KeyboardInput.F1 + number - 1) }
                KeyButton("⌦", "Delete forward") { keyboard.tap(KeyboardInput.DELETE) }
                KeyButton("home", "Home") { keyboard.tap(KeyboardInput.HOME) }
                KeyButton("end", "End") { keyboard.tap(KeyboardInput.END) }
                KeyButton("pg↑", "Page up") { keyboard.tap(KeyboardInput.PAGE_UP) }
                KeyButton("pg↓", "Page down") { keyboard.tap(KeyboardInput.PAGE_DOWN) }
                for (modifierKey in KeyboardInput.Modifier.entries) ModifierButton(keyboard, modifierKey)
            }
            KeyButton(if (more) "abc" else "fn…", if (more) "Show the main keys" else "Show F-keys and navigation keys") { more = !more }
        }
    }
}

@Composable
private fun KeyButton(label: String, description: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = description },
    ) {
        Box(Modifier.height(48.dp).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun ModifierButton(keyboard: KeyboardInput, key: KeyboardInput.Modifier) {
    val latch = keyboard.latch(key)
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = { keyboard.toggle(key) },
        shape = RoundedCornerShape(8.dp),
        color = when (latch) {
            KeyboardInput.Latch.Off -> colors.surfaceContainerHighest
            KeyboardInput.Latch.Once -> colors.secondaryContainer
            KeyboardInput.Latch.Locked -> colors.primary
        },
        contentColor = when (latch) {
            KeyboardInput.Latch.Off -> colors.onSurface
            KeyboardInput.Latch.Once -> colors.onSecondaryContainer
            KeyboardInput.Latch.Locked -> colors.onPrimary
        },
        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics {
            contentDescription = key.description
            role = Role.Switch
            stateDescription = when (latch) {
                KeyboardInput.Latch.Off -> "Off"
                KeyboardInput.Latch.Once -> "On for the next key"
                KeyboardInput.Latch.Locked -> "Locked on"
            }
        },
    ) {
        Box(Modifier.height(48.dp).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Text(key.label, style = MaterialTheme.typography.titleMedium)
        }
    }
}

