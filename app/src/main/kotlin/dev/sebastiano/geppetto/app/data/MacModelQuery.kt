// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.data

import android.os.Build
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/**
 * Asks a Mac on the local network for its model. macOS announces it with Bonjour, in the text record of
 * `NAME._device-info._tcp.local`. That service has no address record, so Android's `NsdManager` cannot
 * read it. This sends the one question itself.
 */
object MacModelQuery {
    private const val GROUP = "224.0.0.251"
    private const val PORT = 5353
    private const val TRIES = 3
    private const val WAIT_MS = 1_500
    private const val TYPE_TEXT = 16
    private const val POINTER = 0xC0

    /** The model, such as "Mac13,1", or `null` if the Mac does not say. */
    suspend fun ask(mac: FoundMac): String? = try {
        runInterruptible(Dispatchers.IO) {
            DatagramSocket().use { socket ->
                // While a VPN is on, the question would go there instead of to the network of the Mac.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) runCatching { mac.service.network?.bindSocket(socket) }
                ask(socket, mac.name, InetAddress.getByName(GROUP), PORT, WAIT_MS)
            }
        }
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    internal fun ask(socket: DatagramSocket, name: String, to: InetAddress, port: Int, waitMs: Int): String? {
        val question = question(name)
        socket.soTimeout = waitMs
        repeat(TRIES) {
            socket.send(DatagramPacket(question, question.size, to, port))
            val answer = DatagramPacket(ByteArray(4096), 4096)
            try {
                socket.receive(answer)
            } catch (_: SocketTimeoutException) {
                return@repeat
            }
            model(answer.data.copyOf(answer.length), name)?.let { return it }
        }
        return null
    }

    internal fun question(name: String): ByteArray = ByteArrayOutputStream().apply {
        write(byteArrayOf(0, 1, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        for (label in listOf(name, "_device-info", "_tcp", "local")) label.toByteArray().let { write(it.size); write(it) }
        // A text record of the internet class. The top bit asks for the answer to come to this socket only.
        write(byteArrayOf(0, 0, TYPE_TEXT.toByte(), 0x80.toByte(), 1))
    }.toByteArray()

    /** The model in the [message]'s text record for [name]. The message can come from anyone on the network. */
    internal fun model(message: ByteArray, name: String): String? = runCatching {
        val input = ByteBuffer.wrap(message)
        input.position(4)
        val questions = input.count()
        val records = input.count() + input.count() + input.count()
        repeat(questions) {
            input.name()
            input.skip(4)
        }
        repeat(records) {
            val labels = input.name()
            val type = input.count()
            input.skip(6)
            val end = input.count() + input.position()
            if (type == TYPE_TEXT && labels.size > 1 && labels[0].equals(name, ignoreCase = true) && labels[1] == "_device-info") {
                while (input.position() < end) {
                    val entry = input.text(input.get().toInt() and 0xFF)
                    if (entry.startsWith("model=")) return entry.removePrefix("model=").takeIf(MODEL::matches)
                }
            }
            input.position(end)
        }
        null
    }.getOrNull()

    private val MODEL = Regex("[A-Za-z]{1,24}[0-9]{1,3},[0-9]{1,3}")

    private fun ByteBuffer.count() = short.toInt() and 0xFFFF
    private fun ByteBuffer.skip(bytes: Int) = position(position() + bytes)
    private fun ByteBuffer.text(size: Int) = ByteArray(size).also(::get).decodeToString()

    /** Reads a name, whose end can point back to an earlier one. */
    private fun ByteBuffer.name(): List<String> {
        val labels = mutableListOf<String>()
        var after = -1
        while (true) {
            val at = position()
            val size = get().toInt() and 0xFF
            when {
                size == 0 -> break
                size and POINTER == POINTER -> {
                    val target = (size and POINTER.inv() shl 8) or (get().toInt() and 0xFF)
                    if (after < 0) after = position()
                    // Only backwards, so that this always ends.
                    require(target < at)
                    position(target)
                }
                else -> labels += text(size)
            }
            require(labels.size < 32)
        }
        if (after >= 0) position(after)
        return labels
    }
}
