// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import dev.sebastiano.geppetto.app.session.RemoteSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.filter

/**
 * Keeps the phone's clipboard and the Mac's in step while a session streams. Text only, for now.
 *
 * - What the Mac copies is written to the phone's clipboard as soon as the Mac announces it.
 * - What the phone copies goes to the Mac when Geppetto next has the window focus. Android lets
 *   only the app with focus read the clipboard, so a copy made in another app is sent when the
 *   user comes back to Geppetto.
 * - Clips marked sensitive (password managers mark theirs) are never sent.
 *
 * Echoes are dropped both ways: the Mac announces its clipboard again, unchanged, after clicks and
 * copy shortcuts, and Geppetto's own write to the phone's clipboard is not a copy by the user.
 */
@Composable
fun ClipboardSync(session: RemoteSession, enabled: Boolean) {
    if (!enabled) return
    val context = LocalContext.current
    val clipboard = remember(context) { context.getSystemService(ClipboardManager::class.java) }
    val state = remember(session) { ClipboardSyncState() }
    val windowInfo = LocalWindowInfo.current

    // Mac to phone.
    LaunchedEffect(session) {
        session.remoteClipboardChanges.collect {
            val text = try {
                session.remoteClipboardText()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // The Mac did not answer in time, or sent something unreadable; the next change tries again.
                null
            } ?: return@collect
            if (text == state.lastRemote) return@collect
            state.lastRemote = text
            if (text == state.lastSent) return@collect
            clipboard.setPrimaryClip(ClipData.newPlainText(CLIP_LABEL, text))
            state.ownTimestamp = clipboard.primaryClipDescription?.timestamp
        }
    }

    // Phone to Mac: whenever Geppetto gets the focus, and whenever the clipboard changes while it has it.
    fun sendIfNew() {
        val description = clipboard.primaryClipDescription ?: return
        // Reading the description does not count as reading the clipboard; only send when it is new.
        if (description.timestamp == state.ownTimestamp || description.timestamp == state.checkedTimestamp) return
        state.checkedTimestamp = description.timestamp
        if (description.isSensitive()) return
        if (!description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) && !description.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)) return
        val clip = clipboard.primaryClip ?: return
        val text = (0 until clip.itemCount).firstNotNullOfOrNull { clip.getItemAt(it).coerceToText(context)?.toString() }
            ?.takeIf { it.isNotEmpty() } ?: return
        if (text == state.lastSent || text == state.lastRemote) return
        state.lastSent = text
        session.sendClipboardText(text)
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

private class ClipboardSyncState {
    /** What the Mac's clipboard held when it was last read. */
    var lastRemote: String? = null

    /** What Geppetto last sent to the Mac. */
    var lastSent: String? = null

    /** The phone clip Geppetto wrote itself, which is not the user's copy. */
    var ownTimestamp: Long? = null

    /** The phone clip already looked at, sent or not. */
    var checkedTimestamp: Long? = null
}

private fun ClipDescription.isSensitive(): Boolean {
    val extras: PersistableBundle = extras ?: return false
    val key = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE"
    return extras.getBoolean(key, false)
}

private const val CLIP_LABEL = "Copied on the Mac"
