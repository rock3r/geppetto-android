// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import android.app.Presentation
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.sebastiano.geppetto.app.session.RemoteSession
import dev.sebastiano.geppetto.app.session.SessionState
import kotlin.math.roundToInt

/** A screen connected to the phone (by cable or wirelessly) that can show the Mac. */
data class ExternalScreen(val displayId: Int, val name: String, val widthPixels: Int, val heightPixels: Int)

/** The first screen other than the phone's own that an app may show content on, or null. */
@Composable
fun rememberExternalScreen(): ExternalScreen? {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(DisplayManager::class.java) }
    var screen by remember { mutableStateOf(firstExternal(manager)) }
    DisposableEffect(manager) {
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {
                screen = firstExternal(manager)
            }

            override fun onDisplayRemoved(displayId: Int) {
                screen = firstExternal(manager)
            }

            override fun onDisplayChanged(displayId: Int) {
                screen = firstExternal(manager)
            }
        }
        manager.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        onDispose { manager.unregisterDisplayListener(listener) }
    }
    return screen
}

private fun firstExternal(manager: DisplayManager): ExternalScreen? {
    val display = manager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
        .firstOrNull { it.displayId != Display.DEFAULT_DISPLAY && it.state != Display.STATE_OFF } ?: return null
    val mode = display.mode
    return ExternalScreen(display.displayId, display.name, mode.physicalWidth, mode.physicalHeight)
}

/**
 * The display to ask the Mac for when it shows on [screen]: the screen's own size. A screen of at
 * least 2560 pixels on its long side gets a Retina (2x) display; a smaller one gets 1x, so text on
 * a 1080p television is not tiny. [decoderFits] works as in [displayRequestFor].
 */
fun externalDisplayRequest(screen: ExternalScreen, decoderFits: (Int, Int) -> Boolean): DisplayRequest {
    val width = maxOf(screen.widthPixels, 2)
    val height = maxOf(screen.heightPixels, 2)
    val scale = if (maxOf(width, height) >= 2560) 2 else 1
    var points = (width / scale).even() to (height / scale).even()
    while (!decoderFits(points.first * scale, points.second * scale) && maxOf(points.first, points.second) > MIN_LONG) {
        points = (points.first * 0.9).toInt().even() to (points.second * 0.9).toInt().even()
    }
    return DisplayRequest(points.first, points.second, scale)
}

private fun Int.even(): Int = this and 1.inv()

/**
 * Shows the Mac's picture, and its pointer, on [screen] with an Android Presentation, for as long
 * as this is in the composition. [surface] then points at the external picture, so screenshots
 * and the loupe copy from it. [onGone] is called when the screen goes away.
 */
@Composable
fun ExternalPicture(
    screen: ExternalScreen,
    session: RemoteSession,
    streaming: SessionState.Streaming?,
    surface: PictureSurface,
    onGone: () -> Unit,
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val currentOnGone by rememberUpdatedState(onGone)
    val currentSession by rememberUpdatedState(session)
    val streamSize = remember { mutableStateOf<Pair<Int, Int>?>(null) }
    LaunchedEffect(streaming?.width, streaming?.height) {
        streamSize.value = streaming?.let { it.width to it.height }
    }
    DisposableEffect(screen.displayId) {
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(screen.displayId)
        if (display == null) {
            currentOnGone()
            return@DisposableEffect onDispose { }
        }
        val presentation = ExternalPresentation(context, display)
        val content = ComposeView(presentation.context).apply {
            // Compose needs the owners the activity's own views have; a Presentation has its own window.
            setViewTreeLifecycleOwner(hostView.findViewTreeLifecycleOwner())
            setViewTreeViewModelStoreOwner(hostView.findViewTreeViewModelStoreOwner())
            setViewTreeSavedStateRegistryOwner(hostView.findViewTreeSavedStateRegistryOwner())
            setContent { ExternalContent({ currentSession }, streamSize.value, surface) }
        }
        presentation.setContentView(content)
        presentation.setOnDismissListener { if (!presentation.closing) currentOnGone() }
        try {
            presentation.show()
        } catch (_: WindowManager.InvalidDisplayException) {
            currentOnGone()
        }
        onDispose {
            presentation.closing = true
            presentation.dismiss()
        }
    }
}

private class ExternalPresentation(context: Context, display: Display) : Presentation(context, display) {
    /** True when Geppetto dismisses it, rather than the screen going away. */
    var closing = false
}

@Composable
private fun ExternalContent(session: () -> RemoteSession, streamSize: Pair<Int, Int>?, surface: PictureSurface) {
    val viewport = remember { Viewport() }
    val cursor by session().cursor.collectAsStateWithLifecycle()
    LaunchedEffect(streamSize) {
        if (streamSize != null) viewport.content = Size(streamSize.first.toFloat(), streamSize.second.toFloat())
        viewport.fit()
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { viewport.container = Size(it.width.toFloat(), it.height.toFloat()) },
    ) {
        AndroidView(
            factory = { context ->
                SurfaceView(context).also { surface.view = it }.apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) = session().setSurface(holder.surface)
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                        override fun surfaceDestroyed(holder: SurfaceHolder) = session().clearSurface(holder.surface)
                    })
                }
            },
            update = { view -> streamSize?.let { (width, height) -> view.holder.setFixedSize(width, height) } },
            onRelease = { view -> if (surface.view === view) surface.view = null },
            modifier = Modifier.layout { measurable, constraints ->
                val shown = viewport.bounds
                val placeable = measurable.measure(
                    Constraints.fixed(shown.width.roundToInt().coerceAtLeast(1), shown.height.roundToInt().coerceAtLeast(1)),
                )
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.place(shown.left.roundToInt(), shown.top.roundToInt())
                }
            },
        )
        if (streamSize != null) PointerOverlay(cursor, viewport)
    }
}
