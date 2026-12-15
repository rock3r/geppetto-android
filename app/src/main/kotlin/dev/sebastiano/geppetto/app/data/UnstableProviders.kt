// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.data

import android.content.ContentResolver
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.net.Uri
import java.io.FileNotFoundException
import java.io.FilterInputStream
import java.io.InputStream

// Reading content without tying Geppetto's life to the app that serves it.
//
// ContentResolver.getType, query and openInputStream hold a stable link to the content provider
// while they run, and query and openInputStream keep it while the cursor or stream is open. If
// the provider's app ends in that time, Android ends Geppetto too. This happens with a picture
// copied in an app that Android stops a moment later. An unstable client gets an error instead.
// A URI with no content provider (a file, say) is read as usual.

/** The MIME type of [uri], or `null`. */
fun ContentResolver.unstableType(uri: Uri): String? {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT) return getType(uri)
    return try {
        acquireUnstableContentProviderClient(uri)?.use { it.getType(uri) }
    } catch (_: Exception) {
        null
    }
}

/** Runs [read] on the first row [uri] has for [projection], if there is one. */
fun <T> ContentResolver.unstableQuery(uri: Uri, projection: Array<String>?, read: (Cursor) -> T): T? {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT) return query(uri, projection, null, null, null)?.use { if (it.moveToFirst()) read(it) else null }
    return acquireUnstableContentProviderClient(uri)?.use { client ->
        client.query(uri, projection, null, null, null)?.use { if (it.moveToFirst()) read(it) else null }
    }
}

/** Opens [uri] for reading. Throws [FileNotFoundException] when there is nothing to read. */
fun ContentResolver.openUnstableInputStream(uri: Uri): InputStream {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT) {
        return openInputStream(uri) ?: throw FileNotFoundException("Nothing to read at $uri")
    }
    val client = acquireUnstableContentProviderClient(uri) ?: throw FileNotFoundException("No content provider for $uri")
    var file: AssetFileDescriptor? = null
    try {
        // The call ContentResolver.openInputStream makes, so a provider answers as it does there.
        file = client.openTypedAssetFileDescriptor(uri, "*/*", null) ?: throw FileNotFoundException("Nothing to read at $uri")
        val stream = file.createInputStream()
        return object : FilterInputStream(stream) {
            override fun close() {
                try {
                    super.close()
                } finally {
                    client.close()
                }
            }
        }
    } catch (error: Exception) {
        file?.close()
        client.close()
        throw error
    }
}
