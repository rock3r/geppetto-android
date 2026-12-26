// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.ui.stage.StageIcons
import kotlin.math.roundToInt

/**
 * The session's controls: a small handle at the top edge, which opens a bar of buttons. The
 * handle can be dragged along the edge, so it does not cover what the user needs on the Mac.
 */
@Composable
fun ControlStrip(
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    /** A hardware keyboard opened the controls: the first one gets the focus, and Escape closes them. */
    takesFocus: Boolean,
    keyboardOpen: Boolean,
    onKeyboard: () -> Unit,
    onShortcuts: () -> Unit,
    onFiles: () -> Unit,
    onHelper: () -> Unit,
    /** What the helper's state is, in a word or two. */
    helperState: String,
    /** The helper waits for the user. */
    helperNeedsUser: Boolean,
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
    val motion = MaterialTheme.motionScheme
    var shift by rememberSaveable { mutableFloatStateOf(0f) }
    var width by remember { mutableStateOf(0) }
    var ownWidth by remember { mutableStateOf(0) }
    val handle = if (open) stringResource(R.string.controls_hide) else stringResource(R.string.controls_show)
    val firstControl = remember { FocusRequester() }
    val inputMode = LocalInputModeManager.current
    var escapePressed by remember(takesFocus) { mutableStateOf(false) }
    LaunchedEffect(takesFocus, open) {
        if (!takesFocus || !open) return@LaunchedEffect
        // After a touch, Android lets no button take the focus until this.
        inputMode.requestInputMode(InputMode.Keyboard)
        // The buttons come with the animation, a frame later.
        withFrameNanos {}
        firstControl.requestFocus()
    }
    Box(
        modifier.fillMaxWidth().onSizeChanged { width = it.width }.onPreviewKeyEvent { event ->
            if (!takesFocus || event.key != Key.Escape) return@onPreviewKeyEvent false
            // Not on the release of the Escape that opened the controls. And not on the press: its release would go to the Mac.
            if (event.type == KeyEventType.KeyDown) escapePressed = true
            if (event.type == KeyEventType.KeyUp && escapePressed) onOpenChange(false)
            true
        },
    ) {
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
            AnimatedVisibility(
                open,
                enter = expandVertically(motion.fastSpatialSpec(), expandFrom = Alignment.Bottom) + fadeIn(motion.fastEffectsSpec()),
                exit = shrinkVertically(motion.fastSpatialSpec(), shrinkTowards = Alignment.Bottom) + fadeOut(motion.fastEffectsSpec()),
            ) {
                Surface(
                    modifier = Modifier.padding(horizontal = 8.dp).padding(top = 8.dp),
                    shape = RoundedCornerShape(32.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    // On a narrow screen the buttons take a second row, so none of them is out of sight.
                    FlowRow(Modifier.padding(6.dp), horizontalArrangement = Arrangement.Center) {
                        StripButton(
                            StageIcons.Keyboard,
                            if (keyboardOpen) stringResource(R.string.controls_hide_keyboard) else stringResource(R.string.controls_keyboard),
                            onKeyboard,
                            Modifier.focusRequester(firstControl),
                            active = keyboardOpen,
                            state = if (keyboardOpen) stringResource(R.string.controls_open) else stringResource(R.string.controls_closed),
                        )
                        StripButton(StageIcons.Command, stringResource(R.string.controls_shortcuts), onShortcuts)
                        StripButton(StageIcons.Files, stringResource(R.string.files), onFiles)
                        StripButton(ImageVector.vectorResource(R.drawable.ic_session), stringResource(R.string.helper), onHelper, state = helperState, dot = helperNeedsUser)
                        // Says the mode the touch is in now; a tap switches to the other one.
                        StripButton(
                            if (trackpad) StageIcons.Trackpad else StageIcons.Direct,
                            if (trackpad) stringResource(R.string.controls_trackpad) else stringResource(R.string.controls_direct),
                            { onTrackpad(!trackpad) },
                            state = if (trackpad) stringResource(R.string.controls_trackpad_mode) else stringResource(R.string.controls_direct_mode),
                        )
                        if (externalScreenName != null) {
                            StripButton(
                                if (showOnExternal) StageIcons.Phone else StageIcons.Screen,
                                if (showOnExternal) stringResource(R.string.controls_show_on_phone) else stringResource(R.string.controls_show_external),
                                { onShowOnExternal(!showOnExternal) },
                                state = if (showOnExternal) stringResource(R.string.controls_showing_external, externalScreenName) else stringResource(R.string.controls_showing_phone),
                            )
                        }
                        if (zoomed) StripButton(StageIcons.Fit, stringResource(R.string.controls_fit), onFit)
                        StripButton(StageIcons.Camera, stringResource(R.string.controls_screenshot), onScreenshot)
                        StripButton(if (recording) StageIcons.Stop else StageIcons.Record, if (recording) stringResource(R.string.controls_stop_recording) else stringResource(R.string.controls_record), onRecord, active = recording)
                        StripButton(StageIcons.Close, stringResource(R.string.disconnect), onDisconnect, active = true)
                    }
                }
            }
            // The handle: a small tab at the edge, with a touch area larger than it looks.
            Box(
                Modifier
                    .sizeIn(minWidth = 72.dp, minHeight = 48.dp)
                    .clip(RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp))
                    .clickable(role = Role.Button) { onOpenChange(!open) }
                    .semantics { contentDescription = handle },
                contentAlignment = if (open) Alignment.Center else Alignment.TopCenter,
            ) {
                Surface(
                    shape = if (open) CircleShape else RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (open) 1f else 0.85f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(width = 64.dp, height = 28.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = null)
                    }
                }
            }
        }
    }
}

/** One control: an icon over its name. An [active] one is lit. */
@Composable
private fun StripButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    state: String? = null,
    /** A dot on the icon: there is something to do here. */
    dot: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    // Larger text gets wider buttons, so that the names stay in one piece.
    val wide = LocalDensity.current.fontScale.coerceIn(1f, 1.8f)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(26.dp),
        color = if (active) colors.primary else Color.Transparent,
        contentColor = if (active) colors.onPrimary else colors.onSurface,
        modifier = modifier.semantics {
            role = Role.Button
            if (state != null) stateDescription = state
        },
    ) {
        Column(
            Modifier.width(80.dp * wide).heightIn(min = 64.dp).padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            BadgedBox(badge = { if (dot) Badge(containerColor = colors.primary) }) { Icon(icon, contentDescription = null) }
            Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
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
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!more) {
                KeyButton("esc", stringResource(R.string.key_escape)) { keyboard.tap(KeyboardInput.ESCAPE) }
                KeyButton("tab", stringResource(R.string.key_tab)) { keyboard.tap(KeyboardInput.TAB) }
                for (modifierKey in KeyboardInput.Modifier.entries) ModifierButton(keyboard, modifierKey)
                KeyButton(StageIcons.Left, stringResource(R.string.key_left)) { keyboard.tap(KeyboardInput.LEFT) }
                KeyButton(StageIcons.Up, stringResource(R.string.key_up)) { keyboard.tap(KeyboardInput.UP) }
                KeyButton(StageIcons.Down, stringResource(R.string.key_down)) { keyboard.tap(KeyboardInput.DOWN) }
                KeyButton(StageIcons.Right, stringResource(R.string.key_right)) { keyboard.tap(KeyboardInput.RIGHT) }
            } else {
                for (number in 1..12) KeyButton("F$number", "F$number") { keyboard.tap(KeyboardInput.F1 + number - 1) }
                KeyButton(StageIcons.DeleteForward, stringResource(R.string.key_delete_forward)) { keyboard.tap(KeyboardInput.DELETE) }
                KeyButton("home", stringResource(R.string.key_home)) { keyboard.tap(KeyboardInput.HOME) }
                KeyButton("end", stringResource(R.string.key_end)) { keyboard.tap(KeyboardInput.END) }
                KeyButton(StageIcons.PageUp, stringResource(R.string.key_page_up)) { keyboard.tap(KeyboardInput.PAGE_UP) }
                KeyButton(StageIcons.PageDown, stringResource(R.string.key_page_down)) { keyboard.tap(KeyboardInput.PAGE_DOWN) }
                for (modifierKey in KeyboardInput.Modifier.entries) ModifierButton(keyboard, modifierKey)
            }
            KeyButton(if (more) "abc" else "fn", if (more) stringResource(R.string.keys_show_main) else stringResource(R.string.keys_show_more)) { more = !more }
        }
    }
}

@Composable
private fun KeyButton(label: String, description: String, onClick: () -> Unit) =
    KeyButton(description, onClick) { Text(label, style = MaterialTheme.typography.titleMedium) }

@Composable
private fun KeyButton(icon: ImageVector, description: String, onClick: () -> Unit) =
    KeyButton(description, onClick) { Icon(icon, contentDescription = null, Modifier.size(22.dp)) }

@Composable
private fun KeyButton(description: String, onClick: () -> Unit, face: @Composable () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = description },
    ) {
        Box(Modifier.height(48.dp).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) { face() }
    }
}

private val KeyboardInput.Modifier.icon: ImageVector
    get() = when (this) {
        KeyboardInput.Modifier.Control -> StageIcons.Control
        KeyboardInput.Modifier.Option -> StageIcons.Option
        KeyboardInput.Modifier.Command -> StageIcons.Command
        KeyboardInput.Modifier.Shift -> StageIcons.Shift
    }

@Composable
private fun ModifierButton(keyboard: KeyboardInput, key: KeyboardInput.Modifier) {
    val latch = keyboard.latch(key)
    val name = stringResource(key.description)
    val state = when (latch) {
        KeyboardInput.Latch.Off -> stringResource(R.string.latch_off)
        KeyboardInput.Latch.Once -> stringResource(R.string.latch_once)
        KeyboardInput.Latch.Locked -> stringResource(R.string.latch_locked)
    }
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = { keyboard.toggle(key) },
        shape = RoundedCornerShape(12.dp),
        color = when (latch) {
            KeyboardInput.Latch.Off -> colors.surfaceContainerHighest
            KeyboardInput.Latch.Once -> colors.tertiary
            KeyboardInput.Latch.Locked -> colors.primary
        },
        contentColor = when (latch) {
            KeyboardInput.Latch.Off -> colors.onSurface
            KeyboardInput.Latch.Once -> colors.onTertiary
            KeyboardInput.Latch.Locked -> colors.onPrimary
        },
        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics {
            contentDescription = name
            role = Role.Switch
            stateDescription = state
        },
    ) {
        Box(Modifier.height(48.dp).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Icon(key.icon, contentDescription = null, Modifier.size(22.dp))
        }
    }
}

