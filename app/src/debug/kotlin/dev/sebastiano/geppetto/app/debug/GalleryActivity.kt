// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.debug

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.net.nsd.NsdServiceInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.audio.SoundPlayer
import dev.sebastiano.geppetto.app.data.FoundMac
import dev.sebastiano.geppetto.app.data.PointerMode
import dev.sebastiano.geppetto.app.data.SavedMac
import dev.sebastiano.geppetto.app.data.TailnetMac
import dev.sebastiano.geppetto.app.data.TailnetOffer
import dev.sebastiano.geppetto.app.data.TailnetProblem
import dev.sebastiano.geppetto.app.data.TailnetState
import dev.sebastiano.geppetto.app.graph
import dev.sebastiano.geppetto.app.helper.HelperBundle
import dev.sebastiano.geppetto.app.helper.HelperConnection
import dev.sebastiano.geppetto.app.helper.HelperDiscovery
import dev.sebastiano.geppetto.app.helper.HelperException
import dev.sebastiano.geppetto.app.helper.HelperLink
import dev.sebastiano.geppetto.app.helper.HelperPairingStore
import dev.sebastiano.geppetto.app.helper.HelperSetup
import dev.sebastiano.geppetto.app.helper.HelperStatus
import dev.sebastiano.geppetto.app.helper.ResolvedHelper
import dev.sebastiano.geppetto.app.report.ProblemReport
import dev.sebastiano.geppetto.app.report.ReportCollector
import dev.sebastiano.geppetto.app.session.PointerButton
import dev.sebastiano.geppetto.app.session.RemoteSession
import dev.sebastiano.geppetto.app.session.SessionState
import dev.sebastiano.geppetto.app.session.UnavailableSession
import dev.sebastiano.geppetto.app.shortcuts.ShortcutEdits
import dev.sebastiano.geppetto.app.shortcuts.ShortcutSet
import dev.sebastiano.geppetto.app.ui.UiText
import dev.sebastiano.geppetto.app.ui.maclist.MacDraft
import dev.sebastiano.geppetto.app.ui.maclist.MacEditorSheet
import dev.sebastiano.geppetto.app.ui.maclist.MacListScreen
import dev.sebastiano.geppetto.app.ui.maclist.MacListState
import dev.sebastiano.geppetto.app.ui.maclist.Reach
import dev.sebastiano.geppetto.app.ui.maclist.SharedFilesHint
import dev.sebastiano.geppetto.app.ui.maclist.SignInSheet
import dev.sebastiano.geppetto.app.ui.maclist.TailnetSection
import dev.sebastiano.geppetto.app.ui.report.ReportScreen
import dev.sebastiano.geppetto.app.ui.session.DisplaySize
import dev.sebastiano.geppetto.app.ui.session.HelperIsland
import dev.sebastiano.geppetto.app.ui.session.KeyboardInput
import dev.sebastiano.geppetto.app.ui.session.SessionScreen
import dev.sebastiano.geppetto.app.ui.session.TypedText
import dev.sebastiano.geppetto.app.ui.settings.SettingsScreen
import dev.sebastiano.geppetto.app.ui.settings.TailnetKeySheet
import dev.sebastiano.geppetto.app.ui.theme.GeppettoTheme
import java.io.DataInputStream
import java.io.File
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

private val studio = SavedMac(id = "1", name = "Mac Studio", host = "mac-studio.local", username = "maria", model = "Mac13,1")
private val macs = listOf(
    studio,
    SavedMac(id = "2", name = "Kitchen MacBook Air", host = "kitchen.local", username = "maria", model = "Mac14,2"),
    SavedMac(id = "3", name = "192.168.1.20", host = "192.168.1.20", port = 5901),
)

private fun offer(name: String, online: Boolean, saved: SavedMac? = null) = TailnetOffer(TailnetMac(name, name, "100.64.0.1", emptySet(), setOf(name), online), saved)

private fun found(name: String) = FoundMac(NsdServiceInfo().apply { serviceName = name })

@Composable
private fun Scene(scene: String) = when (scene) {
    "empty" -> MacList(MacListState(emptyList(), emptyList()))
    "shared" -> MacList(MacListState(macs, emptyList(), reach = mapOf("1" to Reach.ThisNetwork)), SharedFilesHint(1, "Holiday plans.pdf"))
    "vpn" -> MacList(MacListState(macs, emptyList(), reach = mapOf("1" to Reach.Tailscale, "2" to Reach.Vpn)))
    "found" -> MacList(MacListState(emptyList(), listOf(found("Mac mini"), found("Office iMac"), found("Render tower"), found("Old Mac")), resolving = "Mac mini", models = mapOf("Old Mac" to "MacBookPro16,1", "Mac mini" to "Mac16,10", "Office iMac" to "Mac16,3", "Render tower" to "Mac14,8")))
    "sign-in" -> {
        MacList(MacListState(macs, emptyList(), reach = mapOf("1" to Reach.ThisNetwork)))
        SignInSheet(studio.name, studio.username, "The Mac did not accept that user name and password.", { _, _, _ -> }, {})
    }
    "add" -> {
        MacList(MacListState(macs, emptyList(), reach = mapOf("1" to Reach.ThisNetwork)))
        MacEditorSheet(MacDraft(), {}, {}, {}, onScan = {})
    }
    "edit" -> {
        MacList(MacListState(macs, emptyList(), reach = mapOf("1" to Reach.ThisNetwork)))
        MacEditorSheet(MacDraft.of(studio.copy(vpnHost = "mac-studio.example.ts.net")), {}, {}, {})
    }
    "settings" -> Settings()
    "settings-tailnet" -> Settings(TailnetState(hasKey = true, problem = TailnetProblem.KeyRefused))
    "tailnet-key" -> TailnetKeySheet(onKey = { null }, onDismiss = {})
    "tailnet" -> MacList(MacListState(macs.take(1), emptyList(), tailnet = TailnetSection(listOf(offer("office-imac", online = true), offer("mac-studio", online = true, studio), offer("old-macbook", online = false)), phoneIsOn = false)))
    "tailnet-on" -> MacList(MacListState(macs.take(1), emptyList(), reach = mapOf("1" to Reach.ThisNetwork), tailnet = TailnetSection(listOf(offer("mac-studio", online = true, studio), offer("office-imac", online = true), offer("old-macbook", online = false)), phoneIsOn = true)))
    "tailnet-refused" -> MacList(MacListState(macs, emptyList(), tailnet = TailnetSection(problem = TailnetProblem.KeyRefused)))
    // The real report of this phone.
    "report" -> {
        val context = LocalContext.current.applicationContext
        val report by produceState<ProblemReport?>(null) { value = ReportCollector(context, context.graph).collect() }
        ReportScreen(report, onBack = {})
    }
    "connecting" -> Session(SessionState.SigningIn)
    "reconnecting" -> Session(SessionState.Connecting, reconnecting = true)
    "ended" -> Session(SessionState.Ended(UiText(R.string.ended_connection_lost), canRetry = true))
    "unsupported" -> Session(SessionState.Ended(UiText(R.string.ended_no_high_performance), canRetry = false))
    "decoder-failed" -> Session(SessionState.Ended(UiText(R.string.ended_decoder_failed), canRetry = true, offerReport = true))
    "someone" -> Session(SessionState.SomeoneElseSignedIn("Maria"))
    "sound" -> ToneTest()
    // The pill around the camera: connected, then disconnected, then connected again.
    "island" -> {
        var status by remember { mutableStateOf<HelperStatus>(HelperStatus.NotFound) }
        LaunchedEffect(Unit) {
            while (true) {
                delay(2_000)
                status = HelperStatus.Connected(studio.name, true, "0.3.0")
                delay(7_000)
                status = HelperStatus.Failed(UiText(R.string.helper_disconnected))
                delay(5_000)
            }
        }
        Box(Modifier.fillMaxSize()) {
            val desktop = rememberDesktop()
            Session(SessionState.Streaming(desktop.width, desktop.height), desktop = desktop)
            GeppettoTheme(darkTheme = true) { HelperIsland(status, quiet = false, controlsOpen = false, onClick = {}) }
        }
    }
    // The helper was connected before the picture arrived.
    "island-early" -> Box(Modifier.fillMaxSize()) {
        Session(SessionState.Streaming(1920, 1080))
        GeppettoTheme(darkTheme = true) {
            HelperIsland(HelperStatus.Connected(studio.name, true, "0.3.0"), quiet = false, controlsOpen = false, onClick = {})
        }
    }
    "session" -> Session(SessionState.Streaming(1920, 1080))
    // A real helper that Bonjour does not reach, as over a VPN. On the computer that runs the emulator:
    // GeppettoHelper --headless --state-dir DIR --port 43799 --pair-code 123456
    "helper-tunnel" -> {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val link = remember {
            HelperLink(
                HelperPairingStore(File(context.cacheDir, "tunnel-${System.nanoTime()}.json")), HelperDiscovery(context), scope,
                macName = "Berlin", macHost = { "10.0.2.2" }, userName = (context as? android.app.Activity)?.intent?.getStringExtra("user"),
                // Not the usual port, which a helper in use on that computer has.
                ports = listOf(43799),
            )
        }
        val setup = remember {
            HelperSetup(
                link, null, scope, mayOffer = { true }, stopOffering = {}, mayAskToPair = { true }, stopAskingToPair = {}, uploadApp = { app, _ -> app.name }, upload = { file, _ -> file.name },
                // There is no session to copy it: whoever runs this puts the file into DIR/Requests.
                requestCode = { android.util.Log.i("GalleryHelper", "request a code") },
            ).also {
                link.start()
                it.start()
            }
        }
        Session(SessionState.Streaming(1920, 1080), setup, helper = link)
    }
    // For the pictures in the README: a drawing of a Mac's desktop in the shape of the phone.
    "demo" -> {
        val desktop = rememberDesktop()
        Session(SessionState.Streaming(desktop.width, desktop.height), desktop = desktop)
    }
    "helper-offer", "helper-copy", "helper-open", "helper-pair", "helper-no-code", "helper-ask", "helper-update", "helper-refused" -> {
            val desktop = rememberDesktop()
            val picture = remember { if (scene == "helper-ask") desktopWithCode(desktop) else desktop }
            Session(SessionState.Streaming(picture.width, picture.height), rememberHelperSetup(scene), desktop = picture)
        }
    // From connecting to the picture, to see the curtain go up.
    "curtain" -> {
        var state by remember { mutableStateOf<SessionState>(SessionState.StartingVideo) }
        LaunchedEffect(Unit) {
            delay(2_500)
            state = SessionState.Streaming(1920, 1080)
        }
        Session(state)
    }
    else -> MacList(MacListState(macs, listOf(found("Mac mini")), models = mapOf("Mac mini" to "Mac16,10"), reach = mapOf("1" to Reach.ThisNetwork)))
}

@Composable
private fun MacList(state: MacListState, shared: SharedFilesHint? = null) =
    MacListScreen(state, onConnect = {}, onAdd = {}, onEdit = {}, onRemove = {}, onPickFound = {}, onPickTailnet = {}, onSettings = {}, shared = shared)

/** A drawing of a Mac's desktop, in the shape of the phone. */
@Composable
private fun rememberDesktop(): Bitmap {
    val context = LocalContext.current
    return remember {
        val portrait = context.resources.displayMetrics.run { heightPixels > widthPixels }
        context.assets.open("desktop-${if (portrait) "portrait" else "landscape"}.webp").use(BitmapFactory::decodeStream)
    }
}

@Composable
private fun Settings(tailnet: TailnetState = TailnetState()) {
    var size by remember { mutableStateOf<DisplaySize>(DisplaySize.MatchPhone) }
    var clipboard by remember { mutableStateOf(true) }
    var sound by remember { mutableStateOf(true) }
    var autocorrect by remember { mutableStateOf(true) }
    var confirm by remember { mutableStateOf(false) }
    var helpers by remember { mutableStateOf(listOf("a" to "Mac Studio (maria)", "b" to "Kitchen MacBook Air (maria)")) }
    SettingsScreen(
        confirmPasswords = confirm, canConfirm = true, onConfirmPasswordsChange = { confirm = it },
        shareClipboard = clipboard, onShareClipboardChange = { clipboard = it },
        playSound = sound, onPlaySoundChange = { sound = it },
        autocorrect = autocorrect, onAutocorrectChange = { autocorrect = it },
        displaySize = size, onDisplaySizeChange = { size = it },
        pairedHelpers = helpers, onForgetHelper = { id -> helpers = helpers.filterNot { it.first == id } },
        tailnet = tailnet, onTailnetKey = { TailnetProblem.KeyRefused }, onForgetTailnet = {},
        onOpenLicences = {}, onReport = {}, onBack = {},
    )
}

@Composable
private fun Session(state: SessionState, setup: HelperSetup? = null, desktop: Bitmap? = null, helper: HelperLink? = null, reconnecting: Boolean = false) = GeppettoTheme(darkTheme = true) {
    val session = remember { PaintedSession(desktop) }
    var mode by remember { mutableStateOf(PointerMode.Direct) }
    SessionScreen(
        macName = studio.name, session = session, state = state,
        shortcuts = ShortcutSet.defaults(), shortcutEdits = ShortcutEdits(), onShortcutEditsChange = {},
        helper = helper, pointerMode = mode, onPointerMode = { mode = it }, shareClipboard = false,
        sharedFiles = emptyList(), onSharedFilesHandled = {},
        externalScreen = null, showOnExternal = false, onShowOnExternal = {},
        onLeave = {}, onRetry = {}, onSignInAgain = {}, helperSetup = setup, reconnecting = reconnecting,
    )
}

/**
 * Plays three seconds of sound that Apple's encoder made in the Mac's format (440 Hz left, 880 Hz
 * right), with the timing of a stream, and logs the loudness and pitch that the decoder gave back.
 */
@Composable
private fun ToneTest() {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        val channels = List(2) { mutableListOf<Short>() }
        val player = SoundPlayer { pcm ->
            val samples = pcm.asShortBuffer()
            synchronized(channels) { while (samples.hasRemaining()) for (channel in channels) channel += samples.get() }
        }
        val file = DataInputStream(context.assets.open("tone.eld"))
        withContext(Dispatchers.IO) {
            var timestamp = 0u
            while (file.available() > 0) {
                val packet = ByteArray(file.readUnsignedShort()).also(file::readFully)
                player.play(packet, timestamp)
                timestamp += 480u
                delay(10)
            }
            delay(500)
        }
        player.close()
        synchronized(channels) {
            for ((name, all) in listOf("left", "right").zip(channels)) {
                // Without the first second, where the encoder and the decoder warm up.
                val samples = all.drop(48_000)
                val rises = samples.zipWithNext().count { (a, b) -> a < 0 && b >= 0 }
                Log.i("ToneTest", "$name: ${all.size} samples, peak ${samples.maxOrNull()}, ${rises * 48_000L / samples.size.coerceAtLeast(1)} Hz")
            }
        }
    }
}

private fun sampleApp(): ByteArray = java.io.ByteArrayOutputStream().also { out ->
    java.util.zip.ZipOutputStream(out).use { it.putNextEntry(java.util.zip.ZipEntry("Geppetto Helper.app/")) }
}.toByteArray()

/** A Mac's picture with the QR code of the helper that wants to pair, for Geppetto to read. */
private fun desktopWithCode(desktop: Bitmap): Bitmap {
    val text = """{"geppetto":1,"name":"Mac Studio","user":"maria","id":"id","code":"271828","addresses":[{"address":"192.0.2.1","vpn":false}]}"""
    val code = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, 440, 440)
    val left = (desktop.width - 440) / 2
    val top = desktop.height / 3
    return desktop.copy(Bitmap.Config.ARGB_8888, true).apply {
        for (y in 0 until 440) for (x in 0 until 440) setPixel(left + x, top + y, if (code[x, y]) Color.BLACK else Color.WHITE)
    }
}

/** The real install steps, against a helper that is not there. */
@Composable
private fun rememberHelperSetup(scene: String): HelperSetup {
    val scope = rememberCoroutineScope()
    return remember {
        val status = when (scene) {
            "helper-update", "helper-refused" -> HelperStatus.Connected(studio.name, true, "0.2.0", updatesItself = true)
            else -> HelperStatus.NotFound
        }
        val link = object : HelperConnection {
            override val status = MutableStateFlow<HelperStatus>(status)
            override suspend fun update(zip: ByteArray, progress: (Float) -> Unit) =
                throw HelperException.Remote("update-refused", "the new helper is not signed by the same developer")
            override fun retry() = Unit
                override suspend fun lookNow(): UiText? = null
        }
        HelperSetup(
            link, HelperBundle("0.3.0", ::sampleApp), scope, mayOffer = { true }, stopOffering = {}, mayAskToPair = { true }, stopAskingToPair = {},
            uploadApp = { app, progress ->
                progress(0.4f)
                if (scene == "helper-copy") awaitCancellation()
                app.name
            },
            upload = { file, _ -> file.name },
            requestCode = {
                delay(1_000)
                (link.status.value as? HelperStatus.CanPair)?.let { link.status.value = it.copy(showsCode = true) }
            },
            offerAfter = 100.milliseconds,
        ).also {
            it.start()
            scope.launch {
                delay(500)
                if (scene in setOf("helper-copy", "helper-open", "helper-pair")) it.install()
                if (scene == "helper-refused") it.update()
                delay(500)
                if (scene in setOf("helper-pair", "helper-no-code", "helper-ask")) {
                    link.status.value = HelperStatus.CanPair(ResolvedHelper("192.0.2.1", 1, studio.name, "maria", "id"), showsCode = scene == "helper-pair", takesRequests = scene == "helper-ask")
                }
            }
        }
    }
}

/** A session that paints [desktop], or a plain blue picture, where the Mac's would be. */
private class PaintedSession(private val desktop: Bitmap?, private val none: RemoteSession = UnavailableSession()) : RemoteSession by none {
    // `adb logcat -s GalleryPointer` shows what the gestures ask of the Mac.
    override fun movePointer(x: Int, y: Int) = log("move", x, y)
    override fun pressPointer(button: PointerButton, x: Int, y: Int) = log("press $button", x, y)
    override fun releasePointer(button: PointerButton, x: Int, y: Int) = log("release $button", x, y)
    private fun log(what: String, x: Int, y: Int) {
        android.util.Log.d("GalleryPointer", "$what $x,$y")
    }

    override val state = MutableStateFlow<SessionState>(SessionState.Streaming(1920, 1080))

    private val handler = Handler(Looper.getMainLooper())

    /** Stands for the Mac's text field, so that typing can be tried without a Mac. */
    private var typed = ""

    override fun type(text: String) {
        Log.d("PaintedSession", "type '$text'")
        typed += text
    }

    override fun key(keysym: Int, down: Boolean, isRepeat: Boolean) {
        if (!down) return
        Log.d("PaintedSession", "key ${keysym.toString(16)}")
        if (keysym == KeyboardInput.BACKSPACE && typed.isNotEmpty()) typed = typed.substring(0, TypedText.previousCharacter(typed, typed.length))
    }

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
        if (desktop != null) {
            canvas.drawBitmap(desktop, null, Rect(0, 0, canvas.width, canvas.height), Paint(Paint.FILTER_BITMAP_FLAG))
            // Under the last line of the note, in the drawing's own size.
            val x = if (canvas.height > canvas.width) 90f else 200f
            canvas.drawText(typed, x, NOTE_END, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(34, 34, 34); textSize = 37f })
        } else {
            canvas.drawText(typed, 40f, height / 3, Paint().apply { color = Color.WHITE; textSize = 48f })
        }
        surface.unlockCanvasAndPost(canvas)
        handler.postDelayed({ paint(surface) }, 100)
    }

    private companion object {
        const val NOTE_END = 760f
    }
}
