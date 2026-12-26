// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.session

import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.ui.UiText
import dev.sebastiano.geppetto.ard.protocol.ClipboardItem
import dev.sebastiano.geppetto.ard.protocol.DragPasteboard
import dev.sebastiano.geppetto.session.engine.PicturePause
import dev.sebastiano.geppetto.session.engine.TransferProgress
import dev.sebastiano.geppetto.session.engine.UploadFolder
import dev.sebastiano.geppetto.session.engine.UploadSource
import java.io.File
import dev.sebastiano.geppetto.ard.protocol.PasteboardTooLargeException
import kotlinx.coroutines.flow.Flow
import dev.sebastiano.geppetto.ard.core.CursorState
import android.util.Log
import android.view.Surface
import dev.sebastiano.geppetto.app.BuildConfig
import dev.sebastiano.geppetto.app.audio.SoundPlayer
import dev.sebastiano.geppetto.app.report.ReportCollector
import dev.sebastiano.geppetto.app.video.HevcRenderer
import dev.sebastiano.geppetto.session.engine.DecodeStallDetector
import dev.sebastiano.geppetto.session.engine.HighPerformanceSession
import dev.sebastiano.geppetto.session.transport.Endpoint
import kotlin.time.TimeSource
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * A [RemoteSession] in High Performance mode: [HighPerformanceSession] receives the Mac's HEVC
 * stream, and [HevcRenderer] decodes it to the session screen's surface.
 *
 * The engine runs on [Dispatchers.IO]; pictures arrive on the picture leg's own thread and go
 * straight to the renderer. A picture that reaches the surface is acknowledged to the Mac, with the
 * SSRC of the stream it came in, and the Mac may then predict refresh pictures from it. A keyframe
 * is asked for whenever the decoder cannot go on: before its first keyframe, after it failed, and
 * when it stalled. The engine sends both off the caller's thread, so the main thread may ask.
 *
 * What the engine notes goes to [log], which the user may send in a report. Its details can name the
 * person at the Mac and files, so they reach only logcat, and only in debug builds.
 */
class HighPerformanceRemoteSession(
    private val request: ConnectionRequest,
    /** Whether Android lets the app use the network while it is in the background (see `SessionService`). */
    private val keepsNetworkInBackground: () -> Boolean = { false },
    /** Whether the phone plays the Mac's sound. */
    private val playSound: StateFlow<Boolean> = MutableStateFlow(true),
    private val log: (String) -> Unit = {},
    /** Hides a name in the log from now on: the name, and what to call it. */
    private val hide: (String, String) -> Unit = { _, _ -> },
) : RemoteSession {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow<SessionState>(SessionState.Connecting)
    override val state: StateFlow<SessionState> = _state.asStateFlow()

    private val lock = Any()
    private var surface: Surface? = null

    /** Set once a surface went away and none replaced it: the app is in the background. Under [lock]. */
    private var inBackground = false

    /** Pauses the stream once the app has stayed in the background a while. Under [lock]. */
    private var pause: Job? = null
    private val stall = DecodeStallDetector()

    /** The SSRC each picture in the decoder came with, by RTP timestamp. Under [lock]. */
    private val inFlight = LinkedHashMap<Long, UInt>()
    private var pictureSize = 0 to 0

    @Volatile
    private var isClosed = false

    @Volatile
    private var recorder: StreamRecorder? = null

    private val renderer = HevcRenderer(
        onDecoded = { rtpTimestamp ->
            val ssrc = synchronized(lock) {
                stall.noteDelivered()
                inFlight.remove(rtpTimestamp)
            }
            if (ssrc != null) engine.acknowledge(ssrc, rtpTimestamp.toUInt())
        },
        onFailure = { error ->
            Log.w(TAG, "decoder failed; asking for a keyframe", error)
            log("the decoder failed; asking for a keyframe: $error")
            // The renderer let go of the failed decoder, and the pictures in it.
            forgetInFlight()
            engine.requestKeyframe()
        },
        onGaveUp = { error ->
            Log.w(TAG, "the decoder keeps failing; ending the session", error)
            log("the decoder keeps failing; ending the session: $error")
            failed = SessionState.Ended(
                UiText(R.string.ended_decoder_failed),
                canRetry = true,
                offerReport = true,
            )
            _state.value = failed!!
            close()
        },
        log = log,
    )

    private val sound = SoundPlayer(onFailure = { error, gaveUp -> log("the sound failed${if (gaveUp) " again and again; going on without it" else ""}: $error") })

    /** Set when this side ended the session; the engine's own ending does not replace it. */
    @Volatile
    private var failed: SessionState.Ended? = null

    private val engine: HighPerformanceSession = HighPerformanceSession(
        endpoint = Endpoint(request.host, request.port.toUShort()),
        username = request.username,
        password = request.password,
        options = HighPerformanceSession.Options(
            pointWidth = request.widthPoints,
            pointHeight = request.heightPoints,
            scale = request.scale,
            // '420f' only: Android's hardware HEVC decoders take 4:2:0 (no RExt on the Pixel 7 Pro),
            // until a device proves it decodes the Mac's 4:4:4.
            pixelFormats = 0x1uL,
            viewerName = "Geppetto for Android",
            requiresProof = request.requireProof,
        ),
        dispatcher = Dispatchers.IO,
        diagnostics = { text ->
            log(text)
            if (BuildConfig.DEBUG) Log.d(TAG, text)
        },
        details = if (BuildConfig.DEBUG) { text -> Log.d(ReportCollector.DETAILS_TAG, text) } else null,
        onSound = sound::play,
    ) { picture -> show(picture) }

    init {
        scope.launch {
            engine.state.collect { state -> _state.value = failed ?: map(state) }
        }
        // The app can go to the background before the first surface is there. The Mac's screen must not
        // stay dark for a session that nobody sees.
        synchronized(lock) {
            pause = scope.launch {
                delay(BACKGROUND_LIMIT)
                endInBackground()
            }
        }
        scope.launch { playSound.collect { sound.setMuted(!it) } }
        engine.start()
    }

    private fun map(state: HighPerformanceSession.State): SessionState = when (state) {
        HighPerformanceSession.State.Connecting -> SessionState.Connecting
        HighPerformanceSession.State.SigningIn -> SessionState.SigningIn
        is HighPerformanceSession.State.SomeoneElseSignedIn -> {
            hide(state.consoleUser, "person at the Mac")
            SessionState.SomeoneElseSignedIn(state.consoleUser)
        }
        HighPerformanceSession.State.StartingVideo -> SessionState.StartingVideo
        is HighPerformanceSession.State.Streaming -> SessionState.Streaming(state.width, state.height)
        is HighPerformanceSession.State.Ended -> {
            val background = synchronized(lock) { inBackground }
            // Android cuts the network of an app in the background. The connection then ends however
            // it ends, often looking as if the Mac closed it, so say what really happened.
            val reason = if (background && state.canRetry && !keepsNetworkInBackground()) BACKGROUND_CUT_REASON else state.reason.text()
            SessionState.Ended(reason, state.canRetry, state.credentialsRejected, state.connectionLost || reason == BACKGROUND_CUT_REASON, offerReport = state.reason.wantsReport)
        }
    }

    /** One picture, on the picture leg's thread. */
    private fun show(picture: HighPerformanceSession.Picture) {
        if (isClosed) return
        val hasSurface = synchronized(lock) { surface != null }
        // Nothing is decoded, or acknowledged, while there is nowhere to show it. A keyframe is
        // asked for when the surface comes back.
        if (!hasSurface) return
        val size = picture.width to picture.height
        val resized = synchronized(lock) {
            val changed = size != pictureSize
            pictureSize = size
            changed
        }
        // A new size rebuilds the decoder, and the pictures in the old one are gone.
        if (resized) forgetInFlight()
        renderer.setSize(picture.width, picture.height)
        val timestamp = picture.rtpTimestamp.toLong()
        synchronized(lock) {
            inFlight[timestamp] = picture.ssrc
            // A decoder never holds many pictures; whatever stays this long never came out.
            while (inFlight.size > MAX_IN_FLIGHT) inFlight.remove(inFlight.keys.first())
            // Counted before the decoder has it: a fast decoder can answer before feed returns.
            stall.noteSubmitted()
        }
        val fed = renderer.feed(picture.annexB, timestamp, picture.isKeyframe)
        if (fed) recorder?.write(picture.annexB, System.nanoTime(), picture.isKeyframe, picture.width, picture.height)
        if (!fed) {
            synchronized(lock) {
                inFlight.remove(timestamp)
                stall.noteRefused()
            }
            log("the decoder is waiting for a keyframe (picture ${picture.width} × ${picture.height}, keyframe: ${picture.isKeyframe})")
            engine.requestKeyframe()
            return
        }
        val stalled = synchronized(lock) {
            stall.isStalled(TimeSource.Monotonic.markNow()).also { if (it) inFlight.clear() }
        }
        if (stalled) {
            Log.w(TAG, "the decoder took pictures for a second and gave nothing back; restarting it")
            // Counts as a failure, so that a decoder that never gives a picture does not go on for ever.
            renderer.restartStalled()
        }
    }

    override fun setSurface(surface: Surface?) {
        synchronized(lock) {
            if (this.surface != null && surface == null) {
                inBackground = true
                // Nobody sees the pictures: stop the Mac encoding and sending them. A surface that
                // comes straight back (a resize) keeps the stream.
                pause?.cancel()
                pause = scope.launch {
                    delay(PAUSE_AFTER)
                    engine.pauseMedia()
                    sound.stop()
                    // The Mac keeps its screen for the session, dark, for as long as the session
                    // lasts. A phone left in a pocket must not hold it for hours.
                    delay(BACKGROUND_LIMIT - PAUSE_AFTER)
                    endInBackground()
                }
            }
            if (surface != null) {
                inBackground = false
                pause?.cancel()
                pause = null
                engine.resumeMedia()
            }
            this.surface = surface
        }
        renderer.setSurface(surface)
        forgetInFlight()
        if (surface != null) {
            log("a new surface; asking for a keyframe")
            engine.requestKeyframe()
        }
    }

    private fun endInBackground() {
        if (isClosed) return
        Log.i(TAG, "ending the session after ${BACKGROUND_LIMIT} in the background")
        log("ending the session after $BACKGROUND_LIMIT in the background")
        failed = SessionState.Ended(BACKGROUND_LIMIT_REASON, canRetry = true)
        _state.value = failed!!
        close()
    }

    override val macProvedItself: Boolean get() = engine.macProvedItself

    override val cursor: StateFlow<CursorState> get() = engine.cursor

    override val picturePause: StateFlow<PicturePause?> get() = engine.picturePause

    override fun clearSurface(surface: Surface) {
        val current = synchronized(lock) { this.surface === surface }
        if (current) setSurface(null)
    }

    override fun logInAsSelf() = engine.chooseOwnSession()

    override fun movePointer(x: Int, y: Int) = engine.movePointer(x, y)

    override fun pressPointer(button: PointerButton, x: Int, y: Int) = engine.pressPointer(button.toEngine(), x, y)

    override fun releasePointer(button: PointerButton, x: Int, y: Int) = engine.releasePointer(button.toEngine(), x, y)

    override fun scroll(dx: Float, dy: Float) = engine.scroll(dx, dy)

    override fun key(keysym: Int, down: Boolean, isRepeat: Boolean) = engine.key(keysym, down, isRepeat)

    override fun type(text: String) = engine.type(text)

    override fun requestDisplaySize(widthPoints: Int, heightPoints: Int, scale: Int) =
        engine.requestDisplaySize(widthPoints, heightPoints, scale)

    override val remoteClipboardChanges: Flow<Unit> get() = engine.pasteboardChanges

    override suspend fun remoteClipboardText(): String? =
        engine.fetchPasteboard().firstNotNullOfOrNull { it.text }

    override fun sendClipboardText(text: String) {
        try {
            engine.sendPasteboard(listOf(ClipboardItem(text)))
        } catch (_: PasteboardTooLargeException) {
            engine.note("the clipboard is too large to send to the Mac")
        }
    }

    override suspend fun remoteClipboard(): SharedClip? {
        val items = engine.fetchPasteboard()
        val text = items.firstNotNullOfOrNull { it.text }
        val html = items.firstNotNullOfOrNull { item -> item.representations[SharedClip.HTML]?.let(::decodeHtml) }
        val image = items.firstNotNullOfOrNull { item ->
            listOf(SharedClip.PNG, SharedClip.JPEG).firstNotNullOfOrNull { type -> item.representations[type]?.let { type to it } }
        }
        val clip = SharedClip(text, html, image?.second, image?.first)
        return clip.takeUnless { it.isEmpty }
    }

    override fun sendClipboard(clip: SharedClip) {
        val representations = LinkedHashMap<String, ByteArray>()
        clip.text?.takeIf { it.isNotEmpty() }?.let { representations[ClipboardItem.PLAIN_TEXT] = it.encodeToByteArray() }
        clip.html?.takeIf { it.isNotEmpty() }?.let { representations[SharedClip.HTML] = it.encodeToByteArray() }
        if (clip.image != null && clip.imageType != null) representations[clip.imageType] = clip.image
        if (representations.isEmpty()) return
        try {
            // A picture too large to send is left out and the text still goes.
            engine.sendPasteboard(listOf(ClipboardItem(representations)))
        } catch (_: PasteboardTooLargeException) {
            engine.note("the clipboard is too large to send to the Mac")
        }
    }

    override val canTransferFiles: Boolean get() = true

    // A Mac's home folders are named after the short user name. A full name ("Ada Lovelace") also
    // signs in, but is not a folder name, so no guess is made for it.
    override val remoteHome: String?
        get() = request.username.takeIf { it.isNotBlank() && it.none(Char::isWhitespace) && '/' !in it }?.let { "/Users/$it" }

    override suspend fun uploadFile(source: UploadSource, directory: String, progress: (TransferProgress) -> Unit): String =
        engine.fileTransfers.upload(source, directory, progress)

    override suspend fun uploadFolder(folder: UploadFolder, directory: String, progress: (TransferProgress) -> Unit): String =
        engine.fileTransfers.upload(folder, directory, progress)

    override suspend fun downloadFile(remotePath: String, directory: File, progress: (TransferProgress) -> Unit): File =
        engine.fileTransfers.download(remotePath, directory, progress)

    override suspend fun remoteClipboardFiles(): List<String> =
        engine.fetchPasteboard().mapNotNull { item ->
            item.representations["public.file-url"]?.let { DragPasteboard.filePath(it.decodeToString()) }
        }

    override fun startRecording(recorder: StreamRecorder): Boolean {
        if (isClosed) return false
        this.recorder = recorder
        // The file starts at a keyframe; without asking, the next one may be minutes away.
        engine.requestKeyframe()
        return true
    }

    override fun stopRecording() {
        recorder = null
    }

    override fun releaseAll() = engine.releaseAll()

    override fun close() {
        if (isClosed) return
        isClosed = true
        recorder = null
        engine.close()
        renderer.close()
        sound.close()
        // The engine's last state (Ended) is kept for the screen; nothing else follows.
        scope.launch {
            engine.awaitClosed()
            scope.cancel()
        }
    }

    /** The decoder was rebuilt: nothing in the old one will come out. */
    private fun forgetInFlight() = synchronized(lock) {
        inFlight.clear()
        stall.forgetPending()
    }

    private fun PointerButton.toEngine(): HighPerformanceSession.PointerButton =
        when (this) {
            PointerButton.Primary -> HighPerformanceSession.PointerButton.Primary
            PointerButton.Secondary -> HighPerformanceSession.PointerButton.Secondary
            PointerButton.Middle -> HighPerformanceSession.PointerButton.Middle
        }

    private companion object {
        const val TAG = "HighPerformance"
        const val MAX_IN_FLIGHT = 64
        val PAUSE_AFTER = 2.seconds
        val BACKGROUND_LIMIT = 3.minutes
        val BACKGROUND_LIMIT_REASON = UiText(R.string.ended_background_limit)
        val BACKGROUND_CUT_REASON = UiText(R.string.ended_background_cut)
    }
}

/** A Mac's `public.html` flavor: UTF-8, or UTF-16 when it starts with a byte order mark. */
internal fun decodeHtml(bytes: ByteArray): String = when {
    bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
    bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
    else -> bytes.decodeToString()
}
