// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import dev.sebastiano.geppetto.session.engine.UploadSource
import java.io.InputStream

/**
 * The small file that asks the helper to show a pairing code. The session copies it into a folder of
 * the signed-in user, so only someone who can use that account can ask (docs/HELPER.md, "Asking for
 * a code"). The helper removes it.
 */
object HelperCodeRequest : UploadSource {
    const val DIRECTORY = "~/Library/Application Support/Geppetto Helper/Requests"
    private val content = """{"type":"show-code","version":1}""".encodeToByteArray()

    override val name = "show-code"
    override val size = content.size.toLong()

    override fun open(): InputStream = content.inputStream()
}
