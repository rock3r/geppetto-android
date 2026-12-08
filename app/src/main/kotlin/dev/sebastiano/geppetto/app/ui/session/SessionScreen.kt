// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlin.math.roundToInt
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.layout
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.sebastiano.geppetto.app.session.RemoteSession
import dev.sebastiano.geppetto.app.session.SessionState

/**
 * The Mac's screen. The connection state is shown here, on this screen, from the first frame after
 * the user taps a Mac (the user is never kept waiting on the list).
 */
@Composable
fun SessionScreen(
    macName: String,
    session: RemoteSession,
    state: SessionState,
    onLeave: () -> Unit,
    onRetry: () -> Unit,
    onSignInAgain: () -> Unit,
) {
    ImmersiveWhileStreaming(state is SessionState.Streaming)
    val keyboardFocus = remember { FocusRequester() }
    val viewport = remember { Viewport() }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(keyboardFocus)
            .focusable()
            // Keys typed before the picture shows would reach the Mac later, wherever its focus is then.
            .onKeyEvent { event -> state is SessionState.Streaming && HardwareKeys.send(session, event) },
    ) {
        // One surface for the whole visit, ready while connecting, so the first picture has somewhere
        // to go and is not lost when streaming starts. A new session (after a retry) gets a new one.
        key(session) {
            RemoteSurface(session, state as? SessionState.Streaming, viewport, Modifier.align(Alignment.Center))
        }
        when (state) {
            SessionState.Connecting -> ProgressCard(macName, "Connecting…", Modifier.align(Alignment.Center), onLeave)
            SessionState.SigningIn -> ProgressCard(macName, "Signing in… A Mac that was asleep can take a few seconds to answer.", Modifier.align(Alignment.Center), onLeave)
            SessionState.StartingVideo -> ProgressCard(macName, "Signed in. Waiting for the screen…", Modifier.align(Alignment.Center), onLeave)
            is SessionState.SomeoneElseSignedIn -> AlertDialog(
                onDismissRequest = onLeave,
                title = { Text("${state.consoleUser} is using this Mac") },
                text = { Text("You can open a session of your own. ${state.consoleUser} stays signed in and does not see your screen.") },
                confirmButton = { Button(onClick = session::logInAsSelf) { Text("Use my own session") } },
                dismissButton = { TextButton(onClick = onLeave) { Text("Cancel") } },
            )
            is SessionState.Ended -> EndedCard(macName, state, Modifier.align(Alignment.Center), onLeave, onRetry, onSignInAgain)
            is SessionState.Streaming -> SessionControls(onLeave, viewport, Modifier.align(Alignment.TopEnd).safeDrawingPadding())
        }
    }
    DisposableEffect(Unit) {
        keyboardFocus.requestFocus()
        onDispose { }
    }
    // A key or button held when the app leaves the screen would never be let go: its release
    // goes to whatever the phone shows next.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { session.releaseAll() }
}

@Composable
private fun RemoteSurface(session: RemoteSession, streaming: SessionState.Streaming?, viewport: Viewport, modifier: Modifier) {
    val streamWidth = streaming?.width ?: 0
    val streamHeight = streaming?.height ?: 0
    // A new picture size (after a rotation) starts zoomed out.
    LaunchedEffect(streamWidth, streamHeight) {
        if (streamWidth > 0 && streamHeight > 0) viewport.content = Size(streamWidth.toFloat(), streamHeight.toFloat())
        viewport.fit()
    }
    Box(
        modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { viewport.container = Size(it.width.toFloat(), it.height.toFloat()) }
            .pointerInput(session, streamWidth, streamHeight) {
                if (streamWidth > 0 && streamHeight > 0) {
                    touchInput(session, onView = viewport::transform, isOnPicture = { viewport.bounds.contains(it) }) { x, y ->
                        val point = viewport.toContent(Offset(x, y))
                        Pair(
                            point.x.toInt().coerceIn(0, streamWidth - 1),
                            point.y.toInt().coerceIn(0, streamHeight - 1),
                        )
                    }
                }
            },
    ) {
        AndroidView(
            factory = { context ->
                SurfaceView(context).apply {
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
    }
}

@Composable
private fun ProgressCard(macName: String, message: String, modifier: Modifier, onLeave: () -> Unit) {
    Card(modifier.padding(24.dp).widthIn(max = 420.dp)) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(macName, style = MaterialTheme.typography.titleLarge)
            // The text says what is happening; the bar only adds that something is happening.
            Text(message, style = MaterialTheme.typography.bodyLarge)
            LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedButton(onClick = onLeave, modifier = Modifier.align(Alignment.End)) { Text("Cancel") }
        }
    }
}

@Composable
private fun EndedCard(
    macName: String,
    state: SessionState.Ended,
    modifier: Modifier,
    onLeave: () -> Unit,
    onRetry: () -> Unit,
    onSignInAgain: () -> Unit,
) {
    Card(modifier.padding(24.dp).widthIn(max = 420.dp)) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(macName, style = MaterialTheme.typography.titleLarge)
            Text(state.reason, style = MaterialTheme.typography.bodyLarge)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(onClick = onLeave) { Text("Back to Macs") }
                when {
                    state.credentialsRejected -> Button(onClick = onSignInAgain) { Text("Sign in again") }
                    state.canRetry -> Button(onClick = onRetry) { Text("Try again") }
                }
            }
        }
    }
}

@Composable
private fun SessionControls(onLeave: () -> Unit, viewport: Viewport, modifier: Modifier) {
    Row(modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (viewport.isZoomed) FilledTonalButton(onClick = viewport::fit) { Text("Fit") }
        FilledTonalButton(onClick = onLeave) { Text("Disconnect") }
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
