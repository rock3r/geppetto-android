// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import java.io.File
import org.json.JSONObject

/** mac-helper/TestVectors/interop.json, found from the module directory or the repository root. */
internal object SharedVectors {
    val file: File? by lazy {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "mac-helper/TestVectors/interop.json")
            if (candidate.isFile) return@lazy candidate
            dir = dir.parentFile
        }
        null
    }

    val values: Map<String, String> by lazy {
        val json = JSONObject(checkNotNull(file) { "mac-helper/TestVectors/interop.json not found" }.readText())
        json.keys().asSequence().associateWith { json.getString(it) }
    }

    operator fun get(key: String): String = checkNotNull(values[key]) { "no vector $key" }

    fun bytes(key: String): ByteArray = get(key).hexToBytes()
}
