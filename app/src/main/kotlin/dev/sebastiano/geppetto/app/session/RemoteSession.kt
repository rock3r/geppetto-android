// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.session

import dev.sebastiano.geppetto.app.ui.UiText
import dev.sebastiano.geppetto.ard.core.CursorState
import android.view.Surface
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import dev.sebastiano.geppetto.session.engine.PicturePause
import dev.sebastiano.geppetto.session.engine.TransferProgress
import dev.sebastiano.geppetto.session.engine.UploadFolder
import dev.sebastiano.geppetto.session.engine.UploadSource
import java.io.File

/** What a connection to a Mac is doing, in the words the session screen shows. */
sealed interface SessionState {
    /** Reaching the Mac and setting up encryption. */
    data object Connecting : SessionState

    /** Checking the user name and password. A Mac that just woke can take more than 10 seconds. */
    data object SigningIn : SessionState

    /** Someone else is using the Mac; the user chooses what to do. */
    data class SomeoneElseSignedIn(val consoleUser: String) : SessionState

    /** Signed in; waiting for the Mac's first picture. */
    data object StartingVideo : SessionState

    /** Pictures are arriving. */
    data class Streaming(val width: Int, val height: Int) : SessionState

    /**
     * The connection ended. [canRetry] is false when retrying cannot help, e.g. a wrong password.
     * [connectionLost] is true when the session worked and then the network failed. [offerReport] is true
     * when a bug report is the most useful thing the user can do. [hint] is one more thing to try.
     */
    data class Ended(
        val reason: UiText,
        val canRetry: Boolean,
        val credentialsRejected: Boolean = false,
        val connectionLost: Boolean = false,
        val offerReport: Boolean = false,
        val hint: UiText? = null,
    ) : SessionState
}

/** A pointer button on the Mac's mouse. */
private val NO_CURSOR: StateFlow<CursorState> = kotlinx.coroutines.flow.MutableStateFlow(CursorState(isVisible = false))

private val NO_PAUSE: StateFlow<PicturePause?> = kotlinx.coroutines.flow.MutableStateFlow(null)

enum class PointerButton { Primary, Secondary, Middle }

/** One connection to one Mac. The app owns its lifetime: [close] it when the screen goes away. */
interface RemoteSession {
    val state: StateFlow<SessionState>

    /** The Mac's pointer: where it is and what it looks like. The video does not include it. */
    val cursor: StateFlow<CursorState> get() = NO_CURSOR

    /** Why the picture stands still for a moment, or `null` while pictures arrive. */
    val picturePause: StateFlow<PicturePause?> get() = NO_PAUSE

    /** Whether the Mac signed in with SRP and encrypts the session. Known once the session is streaming. */
    val macProvedItself: Boolean

    /** Where decoded pictures are drawn, or `null` while there is no surface (the app is in the background). */
    fun setSurface(surface: Surface?)

    /** [surface] is going away. Another surface may already have taken its place; that one stays. */
    fun clearSurface(surface: Surface)

    /** The user chose a session of their own when someone else was signed in. */
    fun logInAsSelf()

    /** Moves the Mac's pointer to [x], [y] in the Mac's pixels. */
    fun movePointer(x: Int, y: Int)

    fun pressPointer(button: PointerButton, x: Int, y: Int)

    fun releasePointer(button: PointerButton, x: Int, y: Int)

    /** Scrolls by [dx], [dy] in points, as a trackpad does. */
    fun scroll(dx: Float, dy: Float)

    /** Presses or releases one X11 keysym. A key that is held needs a press with [isRepeat] each time it repeats. */
    fun key(keysym: Int, down: Boolean, isRepeat: Boolean = false)

    /** Types text the soft keyboard produced. */
    fun type(text: String)

    /** Tells the Mac the size the viewer would like, in points, after a rotation or resize. */
    fun requestDisplaySize(widthPoints: Int, heightPoints: Int, scale: Int)

    /** Emits when the Mac says its clipboard changed (sometimes again with the same contents). */
    val remoteClipboardChanges: Flow<Unit> get() = emptyFlow()

    /** The text on the Mac's clipboard, or `null` when it holds no text. */
    suspend fun remoteClipboardText(): String? = null

    /** Puts [text] on the Mac's clipboard. */
    fun sendClipboardText(text: String) = Unit

    /** What the Mac's clipboard holds in the forms Geppetto shares, or `null` when it holds none of them. */
    suspend fun remoteClipboard(): SharedClip? = remoteClipboardText()?.let { SharedClip(text = it) }

    /** Puts [clip] on the Mac's clipboard. */
    fun sendClipboard(clip: SharedClip) {
        clip.text?.let(::sendClipboardText)
    }

    /** Whether [uploadFile] and [downloadFile] work in this session. */
    val canTransferFiles: Boolean get() = false

    /**
     * Sends [source] into [directory] on the Mac (`~` allowed; the Mac creates a missing folder).
     * Returns the name the Mac saved it under. Transfers run one at a time.
     */
    suspend fun uploadFile(source: UploadSource, directory: String, progress: (TransferProgress) -> Unit): String =
        throw UnsupportedOperationException("file transfer")

    /** Sends [folder] with everything in it, such as a Mac app, like [uploadFile]. */
    suspend fun uploadFolder(folder: UploadFolder, directory: String, progress: (TransferProgress) -> Unit): String =
        throw UnsupportedOperationException("file transfer")

    /** Fetches the file or folder at [remotePath] on the Mac into [directory]. Returns what was made. */
    suspend fun downloadFile(remotePath: String, directory: File, progress: (TransferProgress) -> Unit): File =
        throw UnsupportedOperationException("file transfer")

    /** A guess at the signed-in user's home folder on the Mac, for paths that start with `~`. */
    val remoteHome: String? get() = null

    /** The POSIX paths of files copied on the Mac (in Finder, with Command-C), if any. */
    suspend fun remoteClipboardFiles(): List<String> = emptyList()

    /**
     * Starts writing the pictures the phone decodes into [recorder], from the next keyframe. Returns
     * false when this session cannot record.
     */
    fun startRecording(recorder: StreamRecorder): Boolean = false

    /** Stops writing to the recorder [startRecording] took. The caller finishes it. */
    fun stopRecording() = Unit

    /** Lets go of every key and button held on the Mac (the app went to the background mid-gesture). */
    fun releaseAll()

    fun close()
}

/** The details needed to open a session. */
data class ConnectionRequest(
    val host: String,
    val port: Int,
    val username: String,
    val password: String,
    val widthPoints: Int,
    val heightPoints: Int,
    val scale: Int,
    /** Refuse any login weaker than SRP with an encrypted session (see `SavedMac.provedItself`). */
    val requireProof: Boolean = false,
) {
    // The password never goes into a log line by accident.
    override fun toString() = "ConnectionRequest($username@$host:$port, $widthPoints × $heightPoints @$scale, requireProof=$requireProof)"
}

fun interface RemoteSessionFactory {
    fun open(request: ConnectionRequest): RemoteSession
}

/**
 * Clipboard content in the forms Geppetto shares between the phone and the Mac: plain text, HTML
 * (rich text), and one picture as PNG or JPEG bytes.
 */
class SharedClip(
    val text: String? = null,
    val html: String? = null,
    val image: ByteArray? = null,
    /** The Mac's type for [image]: `public.png` or `public.jpeg`. */
    val imageType: String? = null,
) {
    val isEmpty: Boolean get() = text.isNullOrEmpty() && html.isNullOrEmpty() && image == null

    /** Equal for equal content; used to drop echoes. */
    val signature: String by lazy {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        for (part in listOf(text?.encodeToByteArray(), html?.encodeToByteArray(), image, imageType?.encodeToByteArray())) {
            digest.update(byteArrayOf(if (part == null) 0 else 1))
            if (part != null) {
                digest.update(java.nio.ByteBuffer.allocate(4).putInt(part.size).array())
                digest.update(part)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val PNG = "public.png"
        const val JPEG = "public.jpeg"
        const val HTML = "public.html"
    }
}
