// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.debug

import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.nsd.NsdServiceInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.sebastiano.geppetto.app.data.FoundMac
import dev.sebastiano.geppetto.app.data.PointerMode
import dev.sebastiano.geppetto.app.data.SavedMac
import dev.sebastiano.geppetto.app.session.RemoteSession
import dev.sebastiano.geppetto.app.session.SessionState
import dev.sebastiano.geppetto.app.session.UnavailableSession
import dev.sebastiano.geppetto.app.shortcuts.ShortcutEdits
import dev.sebastiano.geppetto.app.shortcuts.ShortcutSet
import dev.sebastiano.geppetto.app.ui.maclist.MacDraft
import dev.sebastiano.geppetto.app.ui.maclist.MacEditorSheet
import dev.sebastiano.geppetto.app.ui.maclist.MacListScreen
import dev.sebastiano.geppetto.app.ui.maclist.MacListState
import dev.sebastiano.geppetto.app.ui.maclist.SharedFilesHint
import dev.sebastiano.geppetto.app.ui.maclist.SignInSheet
import dev.sebastiano.geppetto.app.ui.session.DisplaySize
import dev.sebastiano.geppetto.app.ui.session.SessionScreen
import dev.sebastiano.geppetto.app.ui.settings.SettingsScreen
import dev.sebastiano.geppetto.app.ui.theme.GeppettoTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Debug builds only: shows one screen with made-up Macs, so its look can be checked without a Mac.
 * `adb shell am start -S -n <package>/dev.sebastiano.geppetto.app.debug.GalleryActivity --es scene list`
 */
class GalleryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val scene = intent.getStringExtra("scene") ?: "list"
        setContent { GeppettoTheme { Scene(scene) } }
    }
}

private val studio = SavedMac(id = "1", name = "Mac Studio", host = "mac-studio.local", username = "maria")
private val macs = listOf(
    studio,
    SavedMac(id = "2", name = "Kitchen MacBook Air", host = "kitchen.local", username = "maria"),
    SavedMac(id = "3", name = "192.168.1.20", host = "192.168.1.20", port = 5901),
)

private fun found(name: String) = FoundMac(NsdServiceInfo().apply { serviceName = name })

@Composable
private fun Scene(scene: String) = when (scene) {
    "empty" -> MacList(MacListState(emptyList(), emptyList()))
    "shared" -> MacList(MacListState(macs, emptyList(), nearby = setOf("1")), SharedFilesHint(1, "Holiday plans.pdf"))
    "found" -> MacList(MacListState(emptyList(), listOf(found("Mac mini"), found("Office iMac")), resolving = "Mac mini"))
    "sign-in" -> {
        MacList(MacListState(macs, emptyList(), nearby = setOf("1")))
        SignInSheet(studio.name, studio.username, "The Mac did not accept that user name and password.", { _, _, _ -> }, {})
    }
    "edit" -> {
        MacList(MacListState(macs, emptyList(), nearby = setOf("1")))
        MacEditorSheet(MacDraft(), {}, {}, {})
    }
    "settings" -> Settings()
    "connecting" -> Session(SessionState.SigningIn)
    "ended" -> Session(SessionState.Ended("The connection to the Mac was lost.", canRetry = true))
    "someone" -> Session(SessionState.SomeoneElseSignedIn("Maria"))
    "session" -> Session(SessionState.Streaming(1920, 1080))
    // From connecting to the picture, to see the curtain go up.
    "curtain" -> {
        var state by remember { mutableStateOf<SessionState>(SessionState.StartingVideo) }
        LaunchedEffect(Unit) {
            delay(2_500)
            state = SessionState.Streaming(1920, 1080)
        }
        Session(state)
    }
    else -> MacList(MacListState(macs, listOf(found("Mac mini")), nearby = setOf("1")))
}

@Composable
private fun MacList(state: MacListState, shared: SharedFilesHint? = null) =
    MacListScreen(state, onConnect = {}, onAdd = {}, onEdit = {}, onRemove = {}, onPickFound = {}, onSettings = {}, shared = shared)

@Composable
private fun Settings() {
    var size by remember { mutableStateOf<DisplaySize>(DisplaySize.MatchPhone) }
    var clipboard by remember { mutableStateOf(true) }
    var confirm by remember { mutableStateOf(false) }
    SettingsScreen(
        confirmPasswords = confirm, canConfirm = true, onConfirmPasswordsChange = { confirm = it },
        shareClipboard = clipboard, onShareClipboardChange = { clipboard = it },
        displaySize = size, onDisplaySizeChange = { size = it },
        pairedHelpers = listOf("a" to "Mac Studio (maria)", "b" to "Kitchen MacBook Air (maria)"), onForgetHelper = {},
        onOpenLicences = {}, onBack = {},
    )
}

@Composable
private fun Session(state: SessionState) = GeppettoTheme(darkTheme = true) {
    val session = remember { PaintedSession() }
    var mode by remember { mutableStateOf(PointerMode.Direct) }
    SessionScreen(
        macName = studio.name, session = session, state = state,
        shortcuts = ShortcutSet.defaults(), shortcutEdits = ShortcutEdits(), onShortcutEditsChange = {},
        helper = null, pointerMode = mode, onPointerMode = { mode = it }, shareClipboard = false,
        sharedFiles = emptyList(), onSharedFilesHandled = {},
        externalScreen = null, showOnExternal = false, onShowOnExternal = {},
        onLeave = {}, onRetry = {}, onSignInAgain = {},
    )
}

/** A session that paints a plain blue picture where the Mac's would be. */
private class PaintedSession(private val none: RemoteSession = UnavailableSession()) : RemoteSession by none {
    override val state = MutableStateFlow<SessionState>(SessionState.Streaming(1920, 1080))

    private val handler = Handler(Looper.getMainLooper())

    // Paints again and again, as a real stream does: the surface gets its final size only after the first picture.
    override fun setSurface(surface: Surface?) {
        handler.removeCallbacksAndMessages(null)
        if (surface != null) paint(surface)
    }

    override fun clearSurface(surface: Surface) = handler.removeCallbacksAndMessages(null)

    private fun paint(surface: Surface) {
        if (!surface.isValid) return
        val canvas = surface.lockCanvas(null)
        val height = canvas.height.toFloat()
        val paint = Paint().apply { shader = LinearGradient(0f, 0f, 0f, height, Color.rgb(90, 150, 220), Color.rgb(20, 40, 90), Shader.TileMode.CLAMP) }
        canvas.drawRect(0f, 0f, canvas.width.toFloat(), height, paint)
        surface.unlockCanvasAndPost(canvas)
        handler.postDelayed({ paint(surface) }, 100)
    }
}
