// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import dev.sebastiano.geppetto.app.data.TailnetKeyKind
import dev.sebastiano.geppetto.app.session.SessionState
import dev.sebastiano.geppetto.app.data.openUnstableInputStream
import dev.sebastiano.geppetto.app.data.unstableType
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.text.Html
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.core.content.FileProvider
import dev.sebastiano.geppetto.app.session.RemoteSession
import dev.sebastiano.geppetto.app.session.SharedClip
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Keeps the phone's clipboard and the Mac's in step while a session streams: plain text, rich text
 * (HTML), and pictures (PNG or JPEG).
 *
 * - What the Mac copies is written to the phone's clipboard as soon as the Mac announces it. A
 *   picture is kept in Geppetto's cache and offered to other apps through a content URI.
 * - What the phone copies goes to the Mac when Geppetto next has the window focus. Android lets
 *   only the app with focus read the clipboard, so a copy made in another app is sent when the
 *   user comes back to Geppetto.
 * - Clips marked sensitive (password managers mark theirs) are never sent. Neither is the key that the user copies
 *   from Tailscale for Geppetto: browsers do not mark it.
 *
 * Echoes are dropped both ways: the Mac announces its clipboard again, unchanged, after clicks and
 * copy shortcuts, and Geppetto's own write to the phone's clipboard is not a copy by the user.
 */
@Composable
fun ClipboardSync(session: RemoteSession, enabled: Boolean) {
    if (!enabled) return
    val context = LocalContext.current
    val clipboard = remember(context) { context.getSystemService(ClipboardManager::class.java) }
    val state = remember(session) { ClipboardSyncState(context) }
    val windowInfo = LocalWindowInfo.current
    val scope = rememberCoroutineScope()

    // Mac to phone.
    LaunchedEffect(session) {
        session.remoteClipboardChanges.collect {
            val clip = try {
                session.remoteClipboard()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // The Mac did not answer in time, or sent something unreadable; the next change tries again.
                null
            } ?: return@collect
            if (clip.signature == state.lastRemote) return@collect
            state.lastRemote = clip.signature
            if (clip.signature == state.lastSent) return@collect
            val data = withContext(Dispatchers.IO) { phoneClip(context, clip) } ?: return@collect
            clipboard.setPrimaryClip(data)
            state.ownTimestamp = clipboard.primaryClipDescription?.timestamp
        }
    }

    // Phone to Mac: whenever Geppetto gets the focus, and whenever the clipboard changes while it has it.
    fun sendIfNew() {
        val description = clipboard.primaryClipDescription ?: return
        // Reading the description does not count as reading the clipboard; only send when it is new.
        val timestamp = description.timestamp
        if (timestamp == state.ownTimestamp || timestamp == state.checkedTimestamp || timestamp == state.sendingTimestamp) return
        // A clip counts as handled once it was sent or deliberately skipped. One that could not be
        // read, or whose session ended meanwhile, is tried again later.
        if (description.isSensitive()) {
            state.checkedTimestamp = timestamp
            return
        }
        val hasText = description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) || description.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
        val hasImage = description.hasMimeType("image/*")
        if (!hasText && !hasImage) {
            state.checkedTimestamp = timestamp
            return
        }
        val data = clipboard.primaryClip ?: return
        state.sendingTimestamp = timestamp
        scope.launch {
            try {
                val clip = withContext(Dispatchers.IO) { macClip(context, data, description) } ?: return@launch
                if (clip.signature != state.lastSent && clip.signature != state.lastRemote && !clip.hasTailnetKey) {
                    state.lastSent = clip.signature
                    session.sendClipboard(clip)
                }
                if (session.state.value is SessionState.Streaming) state.checkedTimestamp = timestamp
            } finally {
                if (state.sendingTimestamp == timestamp) state.sendingTimestamp = null
            }
        }
    }
    LaunchedEffect(session) {
        snapshotFlow { windowInfo.isWindowFocused }.filter { it }.collect { sendIfNew() }
    }
    DisposableEffect(session) {
        val listener = ClipboardManager.OnPrimaryClipChangedListener { if (windowInfo.isWindowFocused) sendIfNew() }
        clipboard.addPrimaryClipChangedListener(listener)
        onDispose { clipboard.removePrimaryClipChangedListener(listener) }
    }
}

private class ClipboardSyncState(context: Context) {
    /** The signature of what the Mac's clipboard held when it was last read. */
    var lastRemote: String? = null

    /** The signature of what Geppetto last sent to the Mac. */
    var lastSent: String? = null

    // Kept on disk: a session that starts later, even after the app was stopped, must not send a
    // clip again. The clip Geppetto wrote from a Mac would go back to that Mac, and a clip already
    // sent would overwrite what the user copied on the Mac since.
    private val saved = context.applicationContext.getSharedPreferences("clipboard", Context.MODE_PRIVATE)

    /** The phone clip being read and sent now. */
    var sendingTimestamp: Long? = null

    /** The phone clip Geppetto wrote itself, which is not the user's copy. */
    var ownTimestamp: Long?
        get() = saved.getLong("own", -1).takeIf { it >= 0 }
        set(value) {
            saved.edit().putLong("own", value ?: -1).apply()
        }

    /** The phone clip already looked at, sent or not. */
    var checkedTimestamp: Long?
        get() = saved.getLong("checked", -1).takeIf { it >= 0 }
        set(value) {
            saved.edit().putLong("checked", value ?: -1).apply()
        }
}

/** The phone's form of a clip from the Mac. */
private fun phoneClip(context: Context, clip: SharedClip): ClipData? {
    val html = clip.html?.takeIf { it.isNotBlank() }
    val text = clip.text?.takeIf { it.isNotEmpty() }
        ?: html?.let { Html.fromHtml(it, Html.FROM_HTML_MODE_COMPACT).toString().trim() }
    val uri = clip.image?.let { saveClipImage(context, it, if (clip.imageType == SharedClip.JPEG) "jpg" else "png") }
    val types = buildList {
        if (text != null) add(ClipDescription.MIMETYPE_TEXT_PLAIN)
        if (html != null) add(ClipDescription.MIMETYPE_TEXT_HTML)
        if (uri != null) add(if (clip.imageType == SharedClip.JPEG) "image/jpeg" else "image/png")
    }
    if (types.isEmpty()) return null
    return ClipData(ClipDescription(CLIP_LABEL, types.toTypedArray()), ClipData.Item(text, html, null, uri))
}

/**
 * Keeps one picture from the Mac in the cache, under a new name each time so apps that cached the
 * last one see the change, and offers it through Geppetto's file provider.
 */
private fun saveClipImage(context: Context, bytes: ByteArray, extension: String): Uri? = try {
    val folder = File(context.cacheDir, "clipboard").apply { mkdirs() }
    folder.listFiles()?.forEach { it.delete() }
    val file = File(folder, "Copied on the Mac ${System.currentTimeMillis()}.$extension")
    file.writeBytes(bytes)
    FileProvider.getUriForFile(context, "${context.packageName}.clipboard", file)
} catch (_: Exception) {
    null
}

/** The Mac's form of the phone's clip: its text, its HTML, and its first picture as PNG or JPEG. */
private fun macClip(context: Context, data: ClipData, description: ClipDescription): SharedClip? {
    var text: String? = null
    var html: String? = null
    var image: Pair<String, ByteArray>? = null
    for (index in 0 until data.itemCount) {
        val item = data.getItemAt(index)
        if (html == null) html = item.htmlText?.takeIf { it.isNotEmpty() }
        if (image == null && item.uri != null) image = readImage(context, item.uri, description)
        if (text == null) {
            // A picture's "text" is its URI, which is not what the user copied.
            val plain = item.text?.toString() ?: if (item.uri == null) item.coerceToText(context)?.toString() else null
            text = plain?.takeIf { it.isNotEmpty() }
        }
    }
    val clip = SharedClip(text, html, image?.second, image?.first)
    return clip.takeUnless { it.isEmpty }
}

/** A copied picture as PNG or JPEG bytes. Other formats are turned into PNG. Very large ones are skipped. */
private fun readImage(context: Context, uri: Uri, description: ClipDescription): Pair<String, ByteArray>? = try {
    val resolver = context.contentResolver
    val type = resolver.unstableType(uri) ?: (0 until description.mimeTypeCount).map(description::getMimeType).firstOrNull { it.startsWith("image/") }
    if (type == null || !type.startsWith("image/")) {
        null
    } else {
        val bytes = resolver.openUnstableInputStream(uri).use { input ->
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(chunk)
                if (read < 0) break
                buffer.write(chunk, 0, read)
                if (buffer.size() > MAX_IMAGE_BYTES) return null
            }
            buffer.toByteArray()
        }
        when {
            bytes == null -> null
            type == "image/png" -> SharedClip.PNG to bytes
            type == "image/jpeg" -> SharedClip.JPEG to bytes
            else -> {
                val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(bytes)) { decoder, _, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
                val png = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
                SharedClip.PNG to png
            }
        }
    }
} catch (_: Exception) {
    null
}

/** Whether the clip has a key for Geppetto. Settings accepts one with spaces and line breaks in it, so this finds it too. */
internal val SharedClip.hasTailnetKey: Boolean get() = listOfNotNull(text, html).any { TailnetKeyKind.PREFIX in it.filterNot(Char::isWhitespace) }

private fun ClipDescription.isSensitive(): Boolean {
    val extras: PersistableBundle = extras ?: return false
    val key = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE"
    return extras.getBoolean(key, false)
}

private const val CLIP_LABEL = "Copied on the Mac"

/** The Mac's viewer sends at most about 7 MB compressed; pictures larger than this are not tried. */
private const val MAX_IMAGE_BYTES = 20 * 1024 * 1024
