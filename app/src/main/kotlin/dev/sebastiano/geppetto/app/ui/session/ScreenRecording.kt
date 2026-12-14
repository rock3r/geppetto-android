// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.sebastiano.geppetto.app.session.RemoteSession
import dev.sebastiano.geppetto.app.session.StreamRecorder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * One screen recording at a time, saved to Movies/Geppetto. The file is hidden from other apps
 * (pending) until it is finished, and deleted if no picture made it in.
 */
@Stable
class ScreenRecording(private val context: Context) {
    private var current: Active? = null

    /** Whether a recording is running. */
    var isRecording by mutableStateOf(false)
        private set

    private class Active(val session: RemoteSession, val uri: Uri, val file: ParcelFileDescriptor, val recorder: StreamRecorder, val path: String)

    /** Starts recording [session]. Returns false when no file could be made. */
    fun start(session: RemoteSession, macName: String): Boolean {
        if (current != null) return true
        val stamp = SimpleDateFormat("yyyy-MM-dd 'at' HH.mm.ss", Locale.ROOT).format(Date())
        val name = "${macName.replace(Regex("[/\\\\:*?\"<>|]"), "_")} $stamp.mp4"
        val folder = "${Environment.DIRECTORY_MOVIES}/Geppetto"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, folder)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        val file = try {
            resolver.openFileDescriptor(uri, "rw")
        } catch (_: Exception) {
            null
        }
        if (file == null) {
            resolver.delete(uri, null, null)
            return false
        }
        val recorder = StreamRecorder(file.fileDescriptor)
        if (!session.startRecording(recorder)) {
            file.close()
            resolver.delete(uri, null, null)
            return false
        }
        current = Active(session, uri, file, recorder, "$folder/$name")
        isRecording = true
        return true
    }

    /** Whether the recording stopped by itself (the Mac's picture changed size). */
    val needsStop: Boolean get() = current?.recorder?.hasStopped == true

    /** Stops and saves. Returns where the file went, or `null` when nothing was recorded. */
    fun stop(): String? {
        val active = current ?: return null
        current = null
        isRecording = false
        active.session.stopRecording()
        val kept = active.recorder.finish()
        active.file.close()
        val resolver = context.contentResolver
        return if (kept) {
            resolver.update(active.uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            active.path
        } else {
            resolver.delete(active.uri, null, null)
            null
        }
    }
}
