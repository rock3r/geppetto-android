// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.session.text
import dev.sebastiano.geppetto.app.ui.UiText
import dev.sebastiano.geppetto.app.ui.closeOnEscape
import dev.sebastiano.geppetto.app.data.openUnstableInputStream
import dev.sebastiano.geppetto.app.data.unstableQuery
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.sebastiano.geppetto.app.session.RemoteSession
import dev.sebastiano.geppetto.session.engine.FileTransferFailure
import dev.sebastiano.geppetto.session.engine.TransferProgress
import dev.sebastiano.geppetto.session.engine.UploadSource
import java.io.File
import java.io.InputStream
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Sends files to the Mac and fetches files from it, one transfer at a time, with Screen Sharing's
 * own file transfer. Files from the Mac are saved to Download/Geppetto.
 */
@Stable
class FileTransferController(private val context: Context, private val scope: CoroutineScope) {
    /** What the transfer in progress is doing, or the last one's result. */
    sealed interface Status {
        data class Running(val title: UiText, val progress: TransferProgress?) : Status

        data class Done(val message: UiText) : Status

        data class Failed(val message: UiText) : Status
    }

    var status by mutableStateOf<Status?>(null)
        private set

    val isRunning: Boolean get() = status is Status.Running

    private var job: Job? = null

    /** Sends each of [uris] into [directory] on the Mac. */
    fun send(session: RemoteSession, uris: List<Uri>, directory: String) {
        if (uris.isEmpty() || isRunning) return
        job = scope.launch {
            val saved = mutableListOf<String>()
            try {
                for ((index, uri) in uris.withIndex()) {
                    val source = withContext(Dispatchers.IO) { ContentSource.of(context, uri) }
                    val title = if (uris.size == 1) UiText(R.string.files_sending, source.name) else UiText(R.string.files_sending_of, source.name, index + 1, uris.size)
                    status = Status.Running(title, null)
                    try {
                        saved += session.uploadFile(source, directory) { status = Status.Running(title, it) }
                    } finally {
                        source.cleanUp()
                    }
                }
                status = Status.Done(
                    if (saved.size == 1) UiText(R.string.files_sent_one, directory, saved.single()) else UiText.plural(R.plurals.files_sent, saved.size, directory),
                )
            } catch (error: CancellationException) {
                status = Status.Failed(
                    if (saved.isEmpty()) UiText(R.string.files_stopped_partial) else UiText.plural(R.plurals.files_stopped_after, saved.size),
                )
                throw error
            } catch (error: Exception) {
                status = Status.Failed(describe(error))
            }
        }
    }

    /** Fetches [remotePath] from the Mac into Download/Geppetto. */
    fun fetch(session: RemoteSession, remotePath: String, home: String?) {
        val path = remotePath.trim()
        if (path.isEmpty() || isRunning) return
        job = scope.launch {
            val name = path.trimEnd('/').substringAfterLast('/')
            val title = UiText(R.string.files_getting, name)
            status = Status.Running(title, null)
            val staging = File(context.cacheDir, "downloads").apply { mkdirs() }
            try {
                val made = try {
                    session.downloadFile(path, staging) { status = Status.Running(title, it) }
                } catch (error: FileTransferFailure.NotFound) {
                    // A fetch takes an absolute path; try the user's home folder for "~".
                    val expanded = home?.let { expandHome(path, it) } ?: throw error
                    session.downloadFile(expanded, staging) { status = Status.Running(title, it) }
                }
                val where = withContext(Dispatchers.IO) {
                    try {
                        publish(made)
                    } finally {
                        made.deleteRecursively()
                    }
                }
                status = Status.Done(UiText(R.string.files_saved, where))
            } catch (error: CancellationException) {
                status = Status.Failed(UiText(R.string.files_stopped))
                throw error
            } catch (error: Exception) {
                status = Status.Failed(describe(error))
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    fun dismissResult() {
        if (!isRunning) status = null
    }

    private fun describe(error: Exception): UiText = when (error) {
        is FileTransferFailure -> error.text()
        is UnsupportedOperationException -> UiText(R.string.transfer_unsupported)
        else -> UiText(R.string.transfer_failed, error.message ?: error.javaClass.simpleName)
    }

    /**
     * Copies [made] (a file, or a folder and everything in it) into Download/Geppetto through
     * MediaStore. Returns where it went, for the user.
     */
    private fun publish(made: File): String {
        val base = "${Environment.DIRECTORY_DOWNLOADS}/Geppetto"
        val resolver = context.contentResolver
        fun copy(file: File, folder: String) {
            val extension = file.extension.lowercase()
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, file.name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, folder)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw java.io.IOException("could not save ${file.name}")
            try {
                resolver.openOutputStream(uri)!!.use { output -> file.inputStream().use { it.copyTo(output) } }
                resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            } catch (error: Exception) {
                resolver.delete(uri, null, null)
                throw error
            }
        }
        if (made.isFile) {
            copy(made, base)
            return "$base/${made.name}"
        }
        // MediaStore makes the folders from each file's relative path; an empty folder is lost.
        val root = "$base/${made.name}"
        made.walkTopDown().filter { it.isFile }.forEach { file ->
            val relative = file.parentFile!!.relativeTo(made).path
            copy(file, if (relative.isEmpty()) root else "$root/$relative")
        }
        return root
    }

    /** A picked file to send. Content without a known size is copied to the cache first. */
    private class ContentSource(
        override val name: String,
        override val size: Long,
        override val modified: Instant?,
        private val opener: () -> InputStream,
        private val copy: File?,
    ) : UploadSource {
        override fun open(): InputStream = opener()

        fun cleanUp() {
            copy?.delete()
        }

        companion object {
            fun of(context: Context, uri: Uri): ContentSource {
                val resolver = context.contentResolver
                var name: String? = null
                var size: Long? = null
                var modified: Instant? = null
                resolver.unstableQuery(uri, null) { cursor ->
                    cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = cursor.getString(it) }
                    cursor.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !cursor.isNull(it) }
                        ?.let { size = cursor.getLong(it) }
                    cursor.getColumnIndex("last_modified").takeIf { it >= 0 && !cursor.isNull(it) }
                        ?.let { modified = Instant.ofEpochMilli(cursor.getLong(it)) }
                }
                val fileName = safeName(name ?: uri.lastPathSegment.orEmpty(), context)
                val known = size
                if (known != null && known >= 0) {
                    return ContentSource(fileName, known, modified, { resolver.openUnstableInputStream(uri) }, null)
                }
                val copy = File.createTempFile("upload", null, context.cacheDir)
                resolver.openUnstableInputStream(uri).use { input -> copy.outputStream().use { input.copyTo(it) } }
                return ContentSource(fileName, copy.length(), modified, { copy.inputStream() }, copy)
            }

            /** One path component the Mac accepts. */
            private fun safeName(name: String, context: Context): String =
                name.replace('\u0000', '_').trim().ifEmpty { context.getString(R.string.files_unnamed) }.take(255)
        }
    }

    companion object {
        /** `~/x` and `~` as paths inside [home]; anything else unchanged. */
        fun expandHome(path: String, home: String): String? = when {
            path == "~" -> home
            path.startsWith("~/") -> home.trimEnd('/') + path.substring(1)
            else -> null
        }
    }
}

/** Where files go on the Mac, and where to fetch them from. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesSheet(
    session: RemoteSession,
    transfers: FileTransferController,
    home: String?,
    shared: List<Uri>,
    onSharedHandled: () -> Unit,
    onDismiss: () -> Unit,
) {
    var destination by rememberSaveable { mutableStateOf("~/Downloads") }
    var fetchPath by rememberSaveable { mutableStateOf("") }
    var copied by remember { mutableStateOf<List<String>?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        transfers.send(session, uris, destination.trim().ifEmpty { "~/Downloads" })
    }
    LaunchedEffect(session) {
        copied = try {
            session.remoteClipboardFiles()
        } catch (_: Exception) {
            emptyList()
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = Modifier.closeOnEscape(onDismiss)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.files), style = MaterialTheme.typography.headlineSmall)
            if (!session.canTransferFiles) {
                Text(stringResource(R.string.transfer_unsupported), style = MaterialTheme.typography.bodyMedium)
            }
            TransferStatus(transfers)
            if (shared.isNotEmpty()) {
                Text(pluralStringResource(R.plurals.files_shared, shared.size, shared.size), style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            transfers.send(session, shared, destination.trim().ifEmpty { "~/Downloads" })
                            onSharedHandled()
                        },
                        enabled = session.canTransferFiles && !transfers.isRunning,
                    ) { Text(stringResource(R.string.files_send_to, destination.trim().ifEmpty { "~/Downloads" })) }
                    OutlinedButton(onClick = onSharedHandled) { Text(stringResource(R.string.do_not_send)) }
                }
                HorizontalDivider()
            }

            Text(stringResource(R.string.files_send), style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = destination,
                onValueChange = { destination = it },
                label = { Text(stringResource(R.string.files_folder)) },
                supportingText = { Text(stringResource(R.string.files_folder_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = { picker.launch(arrayOf("*/*")) },
                enabled = session.canTransferFiles && !transfers.isRunning,
            ) { Text(stringResource(R.string.files_choose)) }

            HorizontalDivider()
            Text(stringResource(R.string.files_get), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.files_get_text),
                style = MaterialTheme.typography.bodyMedium,
            )
            val files = copied
            when {
                files == null -> Text(stringResource(R.string.files_checking), style = MaterialTheme.typography.bodySmall)
                files.isEmpty() -> Text(
                    stringResource(R.string.files_none_copied),
                    style = MaterialTheme.typography.bodySmall,
                )
                else -> {
                    Text(stringResource(R.string.files_copied), style = MaterialTheme.typography.bodySmall)
                    for (path in files) {
                        OutlinedButton(
                            onClick = { transfers.fetch(session, path, home) },
                            enabled = session.canTransferFiles && !transfers.isRunning,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.files_get_one, path.trimEnd('/').substringAfterLast('/')), maxLines = 1) }
                    }
                }
            }
            OutlinedTextField(
                value = fetchPath,
                onValueChange = { fetchPath = it },
                label = { Text(stringResource(R.string.files_path)) },
                placeholder = { Text("~/Desktop/report.pdf") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = { transfers.fetch(session, fetchPath, home) },
                enabled = session.canTransferFiles && !transfers.isRunning && fetchPath.isNotBlank(),
            ) { Text(stringResource(R.string.files_get_button)) }
            Spacer16()
        }
    }
}

@Composable
private fun Spacer16() = androidx.compose.foundation.layout.Spacer(Modifier.padding(bottom = 16.dp))

@Composable
private fun TransferStatus(transfers: FileTransferController) {
    when (val status = transfers.status) {
        null -> Unit
        is FileTransferController.Status.Running -> Column(
            Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(status.title.text(), style = MaterialTheme.typography.bodyMedium)
            val progress = status.progress
            val total = progress?.total
            if (progress != null && total != null && total > 0) {
                LinearProgressIndicator(progress = { (progress.transferred.toFloat() / total).coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
                Text(stringResource(R.string.files_progress, size(progress.transferred).text(), size(total).text()), style = MaterialTheme.typography.bodySmall)
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            TextButton(onClick = transfers::cancel) { Text(stringResource(R.string.stop)) }
        }
        is FileTransferController.Status.Done, is FileTransferController.Status.Failed -> Row(
            Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val text = if (status is FileTransferController.Status.Done) status.message else (status as FileTransferController.Status.Failed).message
            Text(
                text.text(),
                style = MaterialTheme.typography.bodyMedium,
                color = if (status is FileTransferController.Status.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = transfers::dismissResult) { Text(stringResource(R.string.ok)) }
        }
    }
}

/** A byte count for people: "512 KB", "3.4 MB". */
internal fun size(bytes: Long): UiText = when {
    bytes < 1000 -> UiText(R.string.size_bytes, bytes)
    bytes < 1_000_000 -> UiText(R.string.size_kb, "%.0f".format(bytes / 1000.0))
    bytes < 1_000_000_000 -> UiText(R.string.size_mb, "%.1f".format(bytes / 1_000_000.0))
    else -> UiText(R.string.size_gb, "%.2f".format(bytes / 1_000_000_000.0))
}
