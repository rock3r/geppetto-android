// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.marionette.app.ui.session

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.sebastiano.marionette.app.session.RemoteSession
import dev.sebastiano.marionette.app.session.SessionState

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
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(keyboardFocus)
            .focusable()
            .onKeyEvent { event -> HardwareKeys.send(session, event) },
    ) {
        val streaming = state as? SessionState.Streaming
        if (streaming != null) {
            RemoteSurface(session, streaming, Modifier.align(Alignment.Center))
        } else {
            // Keep a surface ready while connecting, so the first picture has somewhere to go.
            RemoteSurface(session, null, Modifier.align(Alignment.Center))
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
            is SessionState.Streaming -> SessionControls(onLeave, Modifier.align(Alignment.TopEnd).safeDrawingPadding())
        }
    }
    DisposableEffect(Unit) {
        keyboardFocus.requestFocus()
        onDispose { }
    }
}

@Composable
private fun RemoteSurface(session: RemoteSession, streaming: SessionState.Streaming?, modifier: Modifier) {
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    val ratio = streaming?.let { it.width.toFloat() / it.height } ?: (16f / 10f)
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val surfaceModifier = if (maxWidth / maxHeight > ratio) Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = true) else Modifier.aspectRatio(ratio)
        AndroidView(
            factory = { context ->
                SurfaceView(context).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) = session.setSurface(holder.surface)
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                        override fun surfaceDestroyed(holder: SurfaceHolder) = session.setSurface(null)
                    })
                }
            },
            modifier = modifier
                .then(surfaceModifier)
                .onSizeChanged { viewSize = it }
                .pointerInput(session, streaming) {
                    if (streaming != null) {
                        touchInput(session) { x, y ->
                            val width = viewSize.width.coerceAtLeast(1)
                            val height = viewSize.height.coerceAtLeast(1)
                            Pair(
                                (x / width * streaming.width).toInt().coerceIn(0, streaming.width - 1),
                                (y / height * streaming.height).toInt().coerceIn(0, streaming.height - 1),
                            )
                        }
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
private fun SessionControls(onLeave: () -> Unit, modifier: Modifier) {
    Row(modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
