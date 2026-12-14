// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.shortcuts

import android.util.Log
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.UserInfo
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads a Mac's keyboard shortcut settings over SSH (Remote Login), with the same user name and
 * password as the screen-sharing session. It runs one fixed, read-only command and nothing else.
 *
 * The Mac's host key is trusted the first time and stored in [knownHosts]. A Mac whose host key
 * changes later is not trusted: the read fails, and the sheet falls back to the macOS defaults.
 */
class ShortcutReader(private val knownHosts: File) {
    suspend fun read(host: String, username: String, password: String): ShortcutSet = withContext(Dispatchers.IO) {
        try {
            val output = run(host, username, password)
            // A Mac whose shortcuts were never changed may have no settings to export.
            if (output.isBlank()) ShortcutSet.defaults().copy(source = ShortcutSource.Mac) else ShortcutSet.fromSymbolicHotKeys(output)
        } catch (error: JSchException) {
            Log.i(TAG, "could not read the Mac's shortcuts over SSH: ${error.message}")
            ShortcutSet.defaults(noteFor(error))
        } catch (error: Exception) {
            Log.w(TAG, "could not read the Mac's shortcuts", error)
            ShortcutSet.defaults(FALLBACK_NOTE)
        }
    }

    private fun run(host: String, username: String, password: String): String {
        val jsch = JSch()
        knownHosts.parentFile?.mkdirs()
        if (!knownHosts.exists()) knownHosts.createNewFile()
        jsch.setKnownHosts(knownHosts.absolutePath)
        jsch.hostKeyRepository = TrustFirstUse(jsch.hostKeyRepository)
        val session = jsch.getSession(username, host, SSH_PORT)
        session.setPassword(password)
        session.userInfo = NoPrompts
        session.setConfig("PreferredAuthentications", "password,keyboard-interactive")
        session.connect(TIMEOUT_MILLIS)
        try {
            val channel = session.openChannel("exec") as ChannelExec
            channel.setCommand(COMMAND)
            val output = ByteArrayOutputStream()
            channel.inputStream.use { input ->
                channel.connect(TIMEOUT_MILLIS)
                val buffer = ByteArray(8192)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    if (output.size() > MAX_OUTPUT) error("the Mac's shortcut settings are unexpectedly large")
                }
            }
            channel.disconnect()
            return output.toString(Charsets.UTF_8.name())
        } finally {
            session.disconnect()
        }
    }

    private fun noteFor(error: JSchException): String {
        val message = error.message.orEmpty()
        return when {
            message.contains("refused", ignoreCase = true) || message.contains("timeout", ignoreCase = true) ->
                "These are the macOS defaults. To use this Mac's own shortcuts, turn on Remote Login on the Mac " +
                    "(System Settings › General › Sharing)."
            message.contains("HostKey", ignoreCase = true) || message.contains("reject", ignoreCase = true) ->
                "These are the macOS defaults. This Mac's SSH identity changed since Geppetto last read its shortcuts, " +
                    "so Geppetto did not trust it."
            // The Mac offered only key sign-in: it does not take passwords over SSH at all.
            message.contains("methods 'publickey'") ->
                "These are the macOS defaults. This Mac's SSH accepts only keys, not passwords, so Geppetto cannot read its own shortcuts."
            message.contains("Auth", ignoreCase = true) ->
                "These are the macOS defaults. The Mac did not accept the password over SSH."
            else -> FALLBACK_NOTE
        }
    }

    /** Accepts a Mac's host key the first time it is seen; refuses a key that changed. */
    private class TrustFirstUse(private val known: HostKeyRepository) : HostKeyRepository by known {
        override fun check(host: String, key: ByteArray): Int {
            val result = known.check(host, key)
            if (result == HostKeyRepository.NOT_INCLUDED) {
                known.add(HostKey(host, key), null)
                return HostKeyRepository.OK
            }
            return result
        }
    }

    /** Nothing is ever asked of the user: the password is already known, and host keys are decided above. */
    private object NoPrompts : UserInfo {
        override fun getPassphrase(): String? = null
        override fun getPassword(): String? = null
        override fun promptPassword(message: String?) = false
        override fun promptPassphrase(message: String?) = false
        override fun promptYesNo(message: String?) = false
        override fun showMessage(message: String?) = Unit
    }

    private companion object {
        const val TAG = "MacShortcuts"
        const val SSH_PORT = 22
        const val TIMEOUT_MILLIS = 5_000
        const val MAX_OUTPUT = 1 shl 20
        const val COMMAND = "/usr/bin/defaults export com.apple.symbolichotkeys - | /usr/bin/plutil -convert json -o - -"
        const val FALLBACK_NOTE = "These are the macOS defaults. Geppetto could not read this Mac's own shortcuts."
    }
}
