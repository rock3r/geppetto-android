// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import android.content.Context
import dev.sebastiano.geppetto.session.engine.UploadFolder
import dev.sebastiano.geppetto.session.engine.UploadSource
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.util.zip.ZipInputStream

/**
 * The copy of Geppetto Helper that comes inside this app: a zipped, signed and notarized Mac app.
 * Builds made without one have none, and then Geppetto offers no install and no update.
 */
class HelperBundle(val version: String, private val read: () -> ByteArray) {
    /** The zipped app. Call off the main thread. */
    fun bytes(): ByteArray = read()

    /** The zipped app as a file for the Mac's Downloads folder. Call off the main thread. */
    fun asUpload(): UploadSource {
        return BytesSource("Geppetto-Helper-$version.zip", bytes())
    }

    /**
     * The app itself, for the Mac's Applications folder. Call off the main thread. A link in the app
     * would arrive as a file and break its signature; the app has none.
     */
    fun asApp(): UploadFolder {
        val root = Node()
        ZipInputStream(bytes().inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val path = entry.name.trimEnd('/').split('/')
                val folder = (if (entry.isDirectory) path else path.dropLast(1)).fold(root) { node, name -> node.folders.getOrPut(name, ::Node) }
                if (!entry.isDirectory) folder.files[path.last()] = BytesSource(path.last(), zip.readBytes(), entry.lastModifiedTime?.toInstant())
            }
        }
        val (name, app) = root.folders.entries.singleOrNull() ?: throw IOException("the app in Geppetto is damaged")
        return app.asFolder(name)
    }

    private class Node {
        val files = sortedMapOf<String, BytesSource>()
        val folders = sortedMapOf<String, Node>()

        /** The app has the date of its newest file. Without one, Finder would show 1970. */
        val modified: Instant? get() = (files.values.map { it.modified } + folders.values.map { it.modified }).filterNotNull().maxOrNull()

        // Files come first, so Info.plist is there early. If the copy breaks off, it still says whose app that is.
        fun asFolder(name: String): UploadFolder = UploadFolder(
            name,
            // Zip files are read here without their Unix permissions. In a Mac app, the programs are in this folder.
            files.values.map { UploadFolder.File(it, executable = name == "MacOS") },
            folders.map { (folder, node) -> node.asFolder(folder) },
            modified,
        )
    }

    private class BytesSource(override val name: String, private val bytes: ByteArray, override val modified: Instant? = null) : UploadSource {
        override val size = bytes.size.toLong()
        override fun open(): InputStream = bytes.inputStream()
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
