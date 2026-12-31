// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import android.os.Build
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.data.PointerMode
import dev.sebastiano.geppetto.app.helper.HelperDisplay
import dev.sebastiano.geppetto.app.helper.HelperFocus
import dev.sebastiano.geppetto.app.helper.HelperLink
import dev.sebastiano.geppetto.app.helper.HelperRect
import dev.sebastiano.geppetto.app.helper.HelperSetup
import dev.sebastiano.geppetto.app.helper.HelperStatus
import dev.sebastiano.geppetto.app.session.PointerButton
import dev.sebastiano.geppetto.app.session.RemoteSession
import dev.sebastiano.geppetto.app.session.SessionState
import dev.sebastiano.geppetto.app.shortcuts.MacAction
import dev.sebastiano.geppetto.app.shortcuts.ShortcutEdits
import dev.sebastiano.geppetto.app.shortcuts.ShortcutSet
import dev.sebastiano.geppetto.app.ui.UiText
import dev.sebastiano.geppetto.app.ui.stage.Puppet
import dev.sebastiano.geppetto.app.ui.stage.Stage
import dev.sebastiano.geppetto.session.engine.PicturePause
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The Mac's screen. The connection state is shown here, on this screen, from the first frame after
 * the user taps a Mac (the user is never kept waiting on the list).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SessionScreen(
    macName: String,
    session: RemoteSession,
    state: SessionState,
    shortcuts: ShortcutSet?,
    shortcutEdits: ShortcutEdits,
    onShortcutEditsChange: (ShortcutEdits) -> Unit,
    helper: HelperLink?,
    pointerMode: PointerMode,
    onPointerMode: (PointerMode) -> Unit,
    shareClipboard: Boolean,
    sharedFiles: List<android.net.Uri>,
    onSharedFilesHandled: () -> Unit,
    externalScreen: ExternalScreen?,
    showOnExternal: Boolean,
    onShowOnExternal: (Boolean) -> Unit,
    onLeave: () -> Unit,
    onRetry: () -> Unit,
    onSignInAgain: () -> Unit,
    helperSetup: HelperSetup? = null,
    /** The phone's keyboard corrects and suggests words. */
    autocorrect: Boolean = true,
    onReport: () -> Unit = {},
    /** The connection was lost, and Geppetto tries to get it back. */
    reconnecting: Boolean = false,
) {
    val streaming = state is SessionState.Streaming
    ImmersiveWhileStreaming(streaming)
    KeyboardCaptureWhileStreaming(streaming)
    if (streaming) ClipboardSync(session, shareClipboard)
    val viewport = remember { Viewport() }
    val surface = remember { PictureSurface() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recording = remember { ScreenRecording(context.applicationContext) }
    fun stopRecording(why: UiText? = null) {
        val saved = recording.stop()
        val text = when {
            saved == null -> UiText(R.string.recording_nothing)
            why != null -> UiText(R.string.recording_saved_because, why, saved)
            else -> UiText(R.string.recording_saved, saved)
        }
        Toast.makeText(context, text.text(context), Toast.LENGTH_LONG).show()
    }
    // A recording ends with the stream, and when the Mac's picture changes size (one MP4 track has one size).
    LaunchedEffect(streaming, session) {
        if (!streaming && recording.isRecording) stopRecording(UiText(R.string.recording_session_stopped))
    }
    LaunchedEffect(recording.isRecording) {
        while (recording.isRecording) {
            delay(500)
            if (recording.needsStop) stopRecording(UiText(R.string.recording_size_changed))
        }
    }
    DisposableEffect(Unit) { onDispose { if (recording.isRecording) recording.stop() } }
    // In the background the stream pauses, and Android may end the app before it comes back: an
    // unfinished file can't be played. Save the recording now.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (recording.isRecording) stopRecording(UiText(R.string.recording_background))
    }
    val pointer = remember { PointerState(pointerMode) }
    // With the picture on another screen, this one is a trackpad: there is nothing here to point at.
    LaunchedEffect(pointerMode, showOnExternal) { pointer.mode = if (showOnExternal) PointerMode.Trackpad else pointerMode }
    val currentSession by rememberUpdatedState(session)
    val keyboard = remember { KeyboardInput { currentSession } }
    val ime = rememberImeController()
    val imeOpen = WindowInsets.isImeVisible
    val currentImeOpen by rememberUpdatedState(imeOpen)
    val helperStatus = helper?.status?.collectAsStateWithLifecycle()?.value ?: HelperStatus.NotFound
    val setupStep = helperSetup?.step?.collectAsStateWithLifecycle()?.value
    // The card has a field for the code only when the user has to type it. Until then, the keyboard is for the Mac.
    var typingCode by remember { mutableStateOf(false) }
    val helperFocus = helper?.focus?.collectAsStateWithLifecycle()?.value
    val helperDisplays = helper?.displays?.collectAsStateWithLifecycle()?.value.orEmpty()
    val helperSpaces = helper?.spaces?.collectAsStateWithLifecycle()?.value.orEmpty()
    // The helper says when a text field on the Mac has focus: open the phone's keyboard for it, and
    // close it again afterwards only if Geppetto opened it.
    var keyboardOpenedForField by remember { mutableStateOf(false) }
    LaunchedEffect(streaming, helperFocus?.textInput) {
        if (!streaming || helperFocus == null) return@LaunchedEffect
        if (helperFocus.textInput) {
            if (!imeOpen) {
                ime.show()
                keyboardOpenedForField = true
            }
        } else if (keyboardOpenedForField) {
            ime.hide()
            keyboardOpenedForField = false
        }
    }
    LaunchedEffect(imeOpen) { if (!imeOpen) keyboardOpenedForField = false }
    // A field that already has the focus does not get it again, so the helper says nothing when the user closes
    // the keyboard and then taps the field to type more. The same goes for a tap on another field: the focus was
    // on text, and still is, but the helper tells of the new field a moment after the tap.
    val currentFocus by rememberUpdatedState(helperFocus)
    LaunchedEffect(pointer.lastClick) {
        val click = pointer.lastClick ?: return@LaunchedEffect
        val picture = state as? SessionState.Streaming ?: return@LaunchedEffect
        withTimeoutOrNull(FOCUS_AFTER_CLICK_MILLIS) {
            snapshotFlow { currentFocus }.first { isClickInField(click.position, it, helperDisplays, picture.width, picture.height) }
        } ?: return@LaunchedEffect
        if (!currentImeOpen) {
            ime.show()
            keyboardOpenedForField = true
        }
    }
    // The keyboard was open for the code. Without this it stays, and types on the Mac.
    if (typingCode) DisposableEffect(Unit) { onDispose { ime.hide() } }
    // Keep the field being typed into in sight: the one the helper reports, or else the place the
    // pointer was put last. The keyboard slides in over the picture, so follow it while it moves.
    // After a resize the helper reports the new displays a little later, so wait for those too.
    LaunchedEffect(helperFocus, helperDisplays, state, imeOpen) {
        val streamingState = state as? SessionState.Streaming ?: return@LaunchedEffect
        val field = helperFocus?.takeIf { it.textInput }?.frame
            ?.let { focusRectInStream(it, helperDisplays, streamingState.width, streamingState.height) }
        val target = field ?: pointer.position?.takeIf { imeOpen }?.let { Rect(it, Size.Zero) } ?: return@LaunchedEffect
        // A new picture size resets the pan (and comes after this starts), so follow that too.
        snapshotFlow { viewport.obscuredBottom to viewport.content }.collect { viewport.reveal(target, FIELD_MARGIN) }
    }
    var controlsOpen by rememberSaveable { mutableStateOf(false) }
    // The hardware keyboard works on Geppetto's own controls now, and not on the Mac.
    var keyboardOnControls by remember { mutableStateOf(false) }
    LaunchedEffect(controlsOpen) { if (!controlsOpen) keyboardOnControls = false }
    var shortcutsOpen by rememberSaveable { mutableStateOf(false) }
    var filesOpen by rememberSaveable { mutableStateOf(false) }
    var helperOpen by rememberSaveable { mutableStateOf(false) }
    val transfers = remember { FileTransferController(context.applicationContext, scope) }
    // Files shared from another app: the Files sheet opens to offer them once the Mac is on screen.
    LaunchedEffect(streaming, sharedFiles) { if (streaming && sharedFiles.isNotEmpty()) filesOpen = true }
    val codeRequest = helperSetup?.codeRequest?.collectAsStateWithLifecycle()?.value ?: HelperSetup.CodeRequest()
    val pairing = PairActions(
        onPair = { code -> if (helper == null) UiText(R.string.helper_unavailable) else helper.pair(code) },
        codeRequest = codeRequest,
        onShowCode = { helperSetup?.showCode() == true },
        onReadCode = { id -> helper?.readCode(id) { surface.view?.let { readQrCode(it) } } },
    )
    val helperSheet = HelperSheetState(
        status = helperStatus,
        displays = helperDisplays,
        spaces = helperSpaces,
        pairing = pairing,
        onRetry = { helper?.retry() },
        onLook = { if (helper != null) helper.lookNow() else UiText(R.string.helper_unavailable) },
        onInstall = helperSetup?.takeIf { it.bundledVersion != null && session.canTransferFiles }?.let {
            {
                helperOpen = false
                it.install()
            }
        },
        onUpdate = helperSetup?.takeIf { it.canUpdate(helperStatus) }?.let {
            {
                helperOpen = false
                it.update()
            }
        },
    )
    LightStatusIcons()
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // Holds the window's focus, so a hardware keyboard always reaches the Mac, and is what the
        // phone's keyboard types into. Keys typed before the picture shows would reach the Mac
        // later, wherever its focus is then, so they are dropped.
        ImeBridge(
            controller = ime,
            keyboard = keyboard,
            onHardwareKey = { event ->
                if (streaming && HardwareKeys.opensControls(event)) {
                    // The Mac has Control and Shift down, and their release goes to the controls.
                    currentSession.releaseAll()
                    controlsOpen = true
                    keyboardOnControls = true
                    true
                } else {
                    (streaming && HardwareKeys.send(currentSession, KeyEvent(event))).also { if (it && HardwareKeys.movesCursor(event)) keyboard.cursorMoved() }
                }
            },
            modifier = Modifier.size(1.dp),
            // Without a picture, the keyboard is for the buttons on the screen.
            holdFocus = streaming && !typingCode && !keyboardOnControls,
            typingStyle = typingStyle(autocorrect, helperFocus, (helperStatus as? HelperStatus.Connected)?.isSessionUsers == true),
        )
        Box(Modifier.fillMaxSize()) {
            // One surface for the whole visit, ready while connecting, so the first picture has
            // somewhere to go and is not lost when streaming starts. A new session (after a retry)
            // gets a new one. With the phone's keyboard open, the picture sits above it.
            key(session) {
                RemoteSurface(
                    macName,
                    session,
                    state as? SessionState.Streaming,
                    viewport,
                    pointer,
                    surface,
                    showPicture = !showOnExternal,
                    onTouch = {
                        controlsOpen = false
                        keyboard.cursorMoved()
                    },
                    onOpenControls = { controlsOpen = true },
                    onSwipe = { action ->
                        // Hidden actions still work by gesture: hiding only tidies the sheet.
                        shortcutEdits.comboFor(action, shortcuts ?: ShortcutSet.defaults())?.send(session)
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            // The keyboard and its key row cover the bottom of the picture without shrinking it.
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .onSizeChanged { viewport.obscuredBottom = it.height.toFloat() },
            ) {
                if (streaming && imeOpen && !typingCode) ExtraKeysRow(keyboard)
                Spacer(Modifier.windowInsetsPadding(WindowInsets.ime.only(WindowInsetsSides.Bottom)))
            }
        }
        if (showOnExternal && externalScreen != null) {
            key(session) {
                ExternalPicture(externalScreen, session, state as? SessionState.Streaming, surface, onGone = { onShowOnExternal(false) })
            }
            Text(
                stringResource(R.string.external_hint, externalScreen.name),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
            )
        }
        PicturePauseOverlay(session, visible = streaming && !showOnExternal)
        when (state) {
            is SessionState.SomeoneElseSignedIn -> AlertDialog(
                onDismissRequest = onLeave,
                // As wide as Material allows: with large text in landscape, a narrow one has no room for its buttons.
                modifier = Modifier.widthIn(max = 560.dp).padding(horizontal = 24.dp),
                properties = DialogProperties(usePlatformDefaultWidth = false),
                title = { Text(stringResource(R.string.someone_title, state.consoleUser)) },
                text = { Text(stringResource(R.string.someone_text, state.consoleUser)) },
                confirmButton = { Button(onClick = session::logInAsSelf) { Text(stringResource(R.string.someone_own_session)) } },
                dismissButton = { TextButton(onClick = onLeave) { Text(stringResource(R.string.action_cancel)) } },
            )
            is SessionState.Streaming -> ControlStrip(
                open = controlsOpen,
                onOpenChange = { controlsOpen = it },
                takesFocus = keyboardOnControls,
                keyboardOpen = imeOpen,
                onKeyboard = { if (imeOpen) ime.hide() else ime.show() },
                onShortcuts = {
                    controlsOpen = false
                    shortcutsOpen = true
                },
                onFiles = {
                    controlsOpen = false
                    filesOpen = true
                },
                onHelper = {
                    controlsOpen = false
                    helperOpen = true
                },
                helperState = stringResource(helperStatus.summary()),
                helperNeedsUser = helperSheet.needsUser(),
                trackpad = pointerMode == PointerMode.Trackpad || showOnExternal,
                onTrackpad = { on -> if (!showOnExternal) onPointerMode(if (on) PointerMode.Trackpad else PointerMode.Direct) },
                externalScreenName = externalScreen?.name,
                showOnExternal = showOnExternal,
                onShowOnExternal = {
                    controlsOpen = false
                    onShowOnExternal(it)
                },
                zoomed = viewport.isZoomed,
                onFit = viewport::fit,
                onScreenshot = {
                    controlsOpen = false
                    val view = surface.view
                    if (view != null) scope.launch {
                        val saved = saveScreenshot(context, view, macName)
                        val text = if (saved != null) UiText(R.string.screenshot_saved, saved) else UiText(R.string.screenshot_failed)
                        Toast.makeText(context, text.text(context), Toast.LENGTH_SHORT).show()
                    }
                },
                recording = recording.isRecording,
                onRecord = {
                    controlsOpen = false
                    if (recording.isRecording) {
                        stopRecording()
                    } else if (!recording.start(session, macName)) {
                        Toast.makeText(context, UiText(R.string.recording_failed).text(context), Toast.LENGTH_SHORT).show()
                    }
                },
                onDisconnect = onLeave,
                modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)),
            )
            else -> Unit
        }
        // Over the controls: they appear as the curtain goes up, not on top of it.
        SessionStage(macName, stageSceneFor(state, reconnecting), onLeave, onRetry, onSignInAgain, onReport)
        // While recording, a red button in the corner says so and stops it.
        if (recording.isRecording) {
            val stop = stringResource(R.string.recording_stop_description)
            Surface(
                onClick = { stopRecording() },
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                    .padding(8.dp)
                    .sizeIn(minHeight = 48.dp)
                    .semantics { contentDescription = stop },
            ) {
                Box(Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.recording_stop), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        // A transfer goes on with the sheet closed; this shows how far it has got and opens the sheet.
        val transfer = transfers.status as? FileTransferController.Status.Running
        if (transfer != null && !filesOpen) {
            val total = transfer.progress?.total
            val percent = if (total != null && total > 0) transfer.progress.transferred * 100 / total else null
            val title = transfer.title.text()
            val description = if (percent != null) stringResource(R.string.transfer_description_percent, title, percent) else stringResource(R.string.transfer_description, title)
            Surface(
                onClick = { filesOpen = true },
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                    .padding(8.dp)
                    .sizeIn(minHeight = 48.dp)
                    .semantics { contentDescription = description },
            ) {
                Box(Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                    Text(if (percent != null) stringResource(R.string.files_percent, percent) else stringResource(R.string.files), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        if (streaming && setupStep != null && !shortcutsOpen && !filesOpen && !helperOpen) {
            HelperSetupCard(
                macName,
                setupStep,
                HelperSetupActions(
                    onInstall = helperSetup::install,
                    onUpdate = helperSetup::update,
                    pairing = pairing,
                    onCodeField = { typingCode = it },
                    onDismiss = helperSetup::dismiss,
                    onNeverOffer = helperSetup::neverOffer,
                ),
                Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp),
            )
        }
        if (streaming) {
            HelperIsland(
                helperStatus,
                quiet = setupStep is HelperSetup.Step.Working || helperOpen,
                controlsOpen = controlsOpen,
                onClick = {
                    controlsOpen = false
                    helperOpen = true
                },
            )
        }
        if (streaming && helperOpen) HelperSheet(helperSheet, onDismiss = { helperOpen = false })
        if (streaming && filesOpen) {
            FilesSheet(
                session,
                transfers,
                home = session.remoteHome,
                shared = sharedFiles,
                onSharedHandled = onSharedFilesHandled,
                onDismiss = { filesOpen = false },
            )
        }
        if (streaming && shortcutsOpen) {
            ShortcutsSheet(
                shortcuts,
                shortcutEdits,
                onShortcutEditsChange,
                helper = helperSheet,
                onPick = {
                    it.send(currentSession)
                    keyboard.cursorMoved()
                }, onDismiss = { shortcutsOpen = false })
        }
    }
    // A key or button held when the app leaves the screen would never be let go: its release
    // goes to whatever the phone shows next.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { session.releaseAll() }
}

@Composable
private fun RemoteSurface(
    macName: String,
    session: RemoteSession,
    streaming: SessionState.Streaming?,
    viewport: Viewport,
    pointer: PointerState,
    surface: PictureSurface,
    showPicture: Boolean,
    onTouch: () -> Unit,
    onOpenControls: () -> Unit,
    onSwipe: (MacAction) -> Unit,
    modifier: Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val currentOnSwipe by rememberUpdatedState(onSwipe)
    val cursor by session.cursor.collectAsStateWithLifecycle()
    val streamWidth = streaming?.width ?: 0
    val streamHeight = streaming?.height ?: 0
    // A new picture size (after a rotation) starts zoomed out.
    LaunchedEffect(streamWidth, streamHeight) {
        if (streamWidth > 0 && streamHeight > 0) viewport.content = Size(streamWidth.toFloat(), streamHeight.toFloat())
        viewport.fit()
    }
    val description = stringResource(R.string.picture_description, macName)
    val openControls = stringResource(R.string.controls_show)
    val click = stringResource(R.string.picture_click)
    val secondaryClick = stringResource(R.string.picture_secondary_click)
    fun clickAtPointer(button: PointerButton): Boolean {
        val point = pointer.position ?: Offset(streamWidth / 2f, streamHeight / 2f)
        session.pressPointer(button, point.x.toInt(), point.y.toInt())
        session.releasePointer(button, point.x.toInt(), point.y.toInt())
        return true
    }
    Box(
        modifier
            .fillMaxSize()
            // The picture is video, so a screen reader gets its name and what it can do there.
            .semantics {
                if (streamWidth > 0) {
                    contentDescription = description
                    onClick(click) { clickAtPointer(PointerButton.Primary) }
                    customActions = listOf(
                        CustomAccessibilityAction(openControls) {
                            onOpenControls()
                            true
                        },
                        CustomAccessibilityAction(secondaryClick) { clickAtPointer(PointerButton.Secondary) },
                    )
                }
            }
            .clipToBounds()
            .onSizeChanged { viewport.container = Size(it.width.toFloat(), it.height.toFloat()) }
            // Any touch on the Mac's screen closes the controls; the touch itself still goes to the Mac.
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    onTouch()
                }
            }
            .pointerInput(session, streamWidth, streamHeight) {
                if (streamWidth > 0 && streamHeight > 0) {
                    mouseInput(session, isOnPicture = { viewport.bounds.contains(it) }) { x, y ->
                        val point = viewport.toContent(Offset(x, y))
                        Pair(
                            point.x.toInt().coerceIn(0, streamWidth - 1),
                            point.y.toInt().coerceIn(0, streamHeight - 1),
                        )
                    }
                }
            }
            .pointerInput(session, streamWidth, streamHeight) {
                if (streamWidth > 0 && streamHeight > 0) {
                    touchInput(
                        session,
                        pointer,
                        viewport,
                        IntSize(streamWidth, streamHeight),
                        onSwipe = { currentOnSwipe(it) },
                        onPreciseStart = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                    )
                }
            },
    ) {
        if (showPicture) AndroidView(
            factory = { context ->
                SurfaceView(context).also { surface.view = it }.apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) = session.setSurface(holder.surface)
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                        override fun surfaceDestroyed(holder: SurfaceHolder) = session.clearSurface(holder.surface)
                    })
                }
            },
            // The buffer keeps the picture's own size; the display hardware scales it to the view.
            update = { view -> if (streamWidth > 0 && streamHeight > 0) view.holder.setFixedSize(streamWidth, streamHeight) },
            modifier = Modifier.layout { measurable, constraints ->
                val shown = viewport.bounds
                val width = shown.width.roundToInt().coerceAtLeast(1)
                val height = shown.height.roundToInt().coerceAtLeast(1)
                val placeable = measurable.measure(Constraints.fixed(width, height))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.place(shown.left.roundToInt(), shown.top.roundToInt())
                }
            },
        )
        if (streaming != null) {
            PointerOverlay(cursor, viewport, isPrecise = pointer.precise)
            Loupe(pointer, cursor, viewport, surface)
        }
    }
}

/**
 * While the Mac makes a display of a new size, the stream stops and the last picture stays. Dim it,
 * and say what is happening. A change that ends quickly shows nothing.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PicturePauseOverlay(session: RemoteSession, visible: Boolean) {
    val pause by session.picturePause.collectAsStateWithLifecycle()
    var shown by remember { mutableStateOf(false) }
    // The last reason stays while the overlay fades out.
    var reason by remember { mutableStateOf(PicturePause.RESIZE) }
    LaunchedEffect(pause, visible) {
        val now = pause
        if (now != null && visible) {
            if (!shown) delay(250)
            reason = now
            shown = true
        } else {
            shown = false
        }
    }
    AnimatedVisibility(shown, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
            },
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 3.dp,
            ) {
                Row(
                    Modifier.padding(start = 12.dp, end = 24.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LoadingIndicator(Modifier.size(40.dp))
                    val message = when (reason) {
                        PicturePause.RESIZE -> stringResource(R.string.pause_resizing)
                        PicturePause.RESTART -> stringResource(R.string.pause_restarting)
                    }
                    Text(message, style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
}

/** What the screen says while there is no picture from the Mac. */
internal data class StageScene(
    val message: UiText,
    val ended: SessionState.Ended? = null,
    /** Geppetto is busy, and the user only has to wait. */
    val working: Boolean = ended == null,
)

internal fun stageSceneFor(state: SessionState, reconnecting: Boolean = false): StageScene? = when (state) {
    is SessionState.Streaming -> null
    is SessionState.SomeoneElseSignedIn -> StageScene(UiText(R.string.stage_waiting_for_choice), working = false)
    else if reconnecting -> StageScene(UiText(R.string.stage_reconnecting))
    SessionState.Connecting -> StageScene(UiText(R.string.stage_connecting))
    SessionState.SigningIn -> StageScene(UiText(R.string.stage_signing_in))
    SessionState.StartingVideo -> StageScene(UiText(R.string.stage_starting_video))
    is SessionState.Ended -> StageScene(state.reason, state)
}

/**
 * The Mac on its strings while Geppetto connects, or dropped once the session has ended. When the
 * picture arrives the whole stage goes up like a curtain.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SessionStage(macName: String, scene: StageScene?, onLeave: () -> Unit, onRetry: () -> Unit, onSignInAgain: () -> Unit, onReport: () -> Unit) {
    val motion = MaterialTheme.motionScheme
    AnimatedContent(
        scene,
        modifier = Modifier.fillMaxSize(),
        // The words change in place; only the start and the end of a session change the scene.
        contentKey = { it?.let { scene -> scene.ended != null } },
        transitionSpec = {
            val change = if (targetState == null) {
                EnterTransition.None togetherWith slideOutVertically(motion.slowSpatialSpec()) { -it }
            } else {
                fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.defaultEffectsSpec())
            }
            // Always the whole screen: a size animation would clip the stage on its way out.
            change using null
        },
        label = "stage",
    ) { shown ->
        if (shown == null) return@AnimatedContent
        val ended = shown.ended
        Stage(if (ended == null) Puppet.Moving else Puppet.Dropped) {
            Text(macName, style = MaterialTheme.typography.headlineLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // The text says the same to a screen reader.
                if (shown.working) LoadingIndicator(Modifier.size(40.dp).clearAndSetSemantics {})
                Text(
                    listOfNotNull(shown.message.text(), ended?.hint?.text()).joinToString(" "),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val tall = Modifier.heightIn(min = 56.dp)
                when {
                    ended == null -> OutlinedButton(onClick = onLeave, shapes = ButtonDefaults.shapes(), modifier = tall) { Text(stringResource(R.string.action_cancel)) }
                    ended.offerReport -> {
                        Button(onClick = onReport, shapes = ButtonDefaults.shapes(), modifier = tall) { Text(stringResource(R.string.report_problem)) }
                        if (ended.canRetry) OutlinedButton(onClick = onRetry, shapes = ButtonDefaults.shapes(), modifier = tall) { Text(stringResource(R.string.action_try_again)) }
                        TextButton(onClick = onLeave, shapes = ButtonDefaults.shapes(), modifier = tall) { Text(stringResource(R.string.action_back_to_macs)) }
                    }
                    else -> {
                        when {
                            ended.credentialsRejected -> Button(onClick = onSignInAgain, shapes = ButtonDefaults.shapes(), modifier = tall) { Text(stringResource(R.string.action_sign_in_again)) }
                            ended.canRetry -> Button(onClick = onRetry, shapes = ButtonDefaults.shapes(), modifier = tall) { Text(stringResource(R.string.action_try_again)) }
                        }
                        OutlinedButton(onClick = onLeave, shapes = ButtonDefaults.shapes(), modifier = tall) { Text(stringResource(R.string.action_back_to_macs)) }
                        if (!ended.credentialsRejected) TextButton(onClick = onReport, shapes = ButtonDefaults.shapes(), modifier = tall) { Text(stringResource(R.string.report_problem)) }
                    }
                }
            }
        }
    }
}

/** The session is dark in every theme, so the clock and the other status icons are light over it. */
@Composable
private fun LightStatusIcons() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? android.app.Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val status = controller?.isAppearanceLightStatusBars
        val navigation = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            if (status != null) controller.isAppearanceLightStatusBars = status
            if (navigation != null) controller.isAppearanceLightNavigationBars = navigation
        }
    }
}

/** Hides the system bars while the Mac's screen is showing; a swipe from the edge brings them back. */
@Composable
private fun ImmersiveWhileStreaming(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(enabled) {
        val window = (view.context as? android.app.Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (enabled && controller != null) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

/**
 * While the session streams, a hardware keyboard's shortcuts go to the Mac. Command is Meta on an
 * Android keyboard, and Android keeps Meta shortcuts for itself: Meta+S takes a screenshot, and
 * Meta+A opens Circle to Search. From Android 17 a window can take those keys first. Android still
 * keeps Home, Power and a few others, and a long press of Escape gives the keys back to Android.
 */
@Composable
private fun KeyboardCaptureWhileStreaming(enabled: Boolean) {
    if (Build.VERSION.SDK_INT < 37) return
    val view = LocalView.current
    DisposableEffect(enabled) {
        val window = (view.context as? android.app.Activity)?.window
        fun capture(on: Boolean) {
            val attributes = window?.attributes ?: return
            try {
                attributes.setKeyboardCaptureEnabled(on)
                window.attributes = attributes
            } catch (_: Exception) {
                // The phone turned the feature off: its shortcuts stay with Android.
            }
        }
        if (enabled) capture(true)
        onDispose { if (enabled) capture(false) }
    }
}

/**
 * Where the centre of a field the helper reported is in the stream's pixels. The helper gives Mac
 * points across all displays; the stream shows one display, which is the one whose pixel size
 * matches the stream, or else the one that holds the field.
 */
internal fun focusPointInStream(frame: HelperRect, displays: List<HelperDisplay>, streamWidth: Int, streamHeight: Int): Offset? =
    focusRectInStream(frame, displays, streamWidth, streamHeight)?.center

/** Where a field the helper reported is in the stream's pixels; see [focusPointInStream]. */
internal fun focusRectInStream(frame: HelperRect, displays: List<HelperDisplay>, streamWidth: Int, streamHeight: Int): Rect? {
    val centreX = frame.x + frame.width / 2
    val centreY = frame.y + frame.height / 2
    fun holds(display: HelperDisplay) = centreX >= display.frame.x && centreX < display.frame.x + display.frame.width &&
        centreY >= display.frame.y && centreY < display.frame.y + display.frame.height
    val display = displays.firstOrNull { it.pixelWidth == streamWidth && it.pixelHeight == streamHeight && holds(it) }
        ?: displays.firstOrNull(::holds)
        ?: return null
    if (display.frame.width <= 0 || display.frame.height <= 0) return null
    val scaleX = streamWidth / display.frame.width
    val scaleY = streamHeight / display.frame.height
    val left = (frame.x - display.frame.x) * scaleX
    val top = (frame.y - display.frame.y) * scaleY
    return Rect(left.toFloat(), top.toFloat(), (left + frame.width * scaleX).toFloat(), (top + frame.height * scaleY).toFloat())
}

/** Whether a click at [click], in the stream's pixels, is in the text field that has the focus on the Mac. */
internal fun isClickInField(click: Offset, focus: HelperFocus?, displays: List<HelperDisplay>, streamWidth: Int, streamHeight: Int): Boolean {
    val frame = focus?.takeIf { it.textInput }?.frame ?: return false
    // Many apps draw a box that is a little larger than the field in it.
    val box = HelperRect(frame.x - FIELD_EDGE, frame.y - FIELD_EDGE, frame.width + 2 * FIELD_EDGE, frame.height + 2 * FIELD_EDGE)
    return focusRectInStream(box, displays, streamWidth, streamHeight)?.contains(click) == true
}

/** How far outside a field's frame a click still counts, in the Mac's points. */
private const val FIELD_EDGE = 8.0

/** How long after a click the helper may take to tell which field has the focus. */
private const val FOCUS_AFTER_CLICK_MILLIS = 1500L

/** How much room to keep around a focused field when the zoomed picture follows it, in pixels. */
private const val FIELD_MARGIN = 160f
