// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import android.content.Context
import dev.sebastiano.geppetto.session.engine.UploadSource
import java.io.FileNotFoundException
import java.io.InputStream

/**
 * The copy of Geppetto Helper that comes inside this app: a zipped, signed and notarized Mac app.
 * Builds made without one have none, and then Geppetto offers no install and no update.
 */
class HelperBundle(val version: String, private val read: () -> ByteArray) {
    /** The zipped app. Call off the main thread. */
    fun bytes(): ByteArray = read()

    /** The zipped app as a file for the Mac's Downloads folder. Call off the main thread. */
    fun asUpload(): UploadSource {
        val bytes = bytes()
        return object : UploadSource {
            override val name = "Geppetto-Helper-$version.zip"
            override val size = bytes.size.toLong()
            override fun open(): InputStream = bytes.inputStream()
        }
    }

    companion object {
        fun from(context: Context): HelperBundle? {
            val assets = context.applicationContext.assets
            val version = try {
                assets.open("helper/version").use { it.readBytes().decodeToString().trim() }
            } catch (_: FileNotFoundException) {
                return null
            }
            return HelperBundle(version) { assets.open("helper/Geppetto-Helper.zip").use { it.readBytes() } }
        }
    }
}

/**
 * Whether version [a], such as "0.1.10", is newer than [b]. A helper that does not say its version is
 * older than all of them. The helper checks this again before it installs anything.
 */
internal fun isNewerVersion(a: String, b: String?): Boolean {
    val new = a.split('.').map { it.toIntOrNull() ?: return false }
    val old = b?.split('.')?.map { it.toIntOrNull() ?: 0 } ?: return true
    for (i in 0 until maxOf(new.size, old.size)) {
        val difference = new.getOrElse(i) { 0 } - old.getOrElse(i) { 0 }
        if (difference != 0) return difference > 0
    }
    return false
}
