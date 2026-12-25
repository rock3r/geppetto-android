// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import org.json.JSONObject

/** A connection on which the helper has answered the first message with [reply]. */
internal class HelperGreeting(val socket: Socket, val output: OutputStream, val wire: PlainWire, val reply: JSONObject)

/**
 * Connects to a helper, sends the [first] message and waits for the answer. Blocks, like [Socket.connect].
 *
 * On a Mac with a network filter, such as Little Snitch, a message that arrives at once can get lost:
 * macOS receives it but never passes it to the helper, which then does not answer. Measured on such a
 * Mac: 13 of 20 messages were answered without a wait, and 20 of 20 with 20 ms. So this waits a moment
 * before it sends, and connects again if no answer comes. A helper that lost the message has done
 * nothing yet, and drops what a closed connection had started. So trying again costs no try at the code.
 *
 * An address where nothing accepts the connection within [timeoutMs] is not tried again.
 */
internal fun greetHelper(host: String, port: Int, timeoutMs: Int, first: JSONObject, answerTimeoutsMs: List<Int> = ANSWER_TIMEOUTS_MS): HelperGreeting {
    var lost: SocketTimeoutException? = null
    for (answerTimeout in answerTimeoutsMs) {
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            socket.tcpNoDelay = true
            socket.soTimeout = answerTimeout
            val output = socket.getOutputStream()
            val wire = PlainWire(BufferedInputStream(socket.getInputStream()), output)
            Thread.sleep(SETTLE_MS)
            wire.send(first)
            val reply = try {
                wire.receive()
            } catch (error: SocketTimeoutException) {
                lost = error
                socket.close()
                continue
            }
            socket.soTimeout = timeoutMs
            return HelperGreeting(socket, output, wire, reply)
        } catch (error: Throwable) {
            runCatching { socket.close() }
            throw error
        }
    }
    throw checkNotNull(lost)
}

private const val SETTLE_MS = 100L

/** One for each try. The last is longer, for a slow network. */
private val ANSWER_TIMEOUTS_MS = listOf(1_500, 2_000, 4_000)
