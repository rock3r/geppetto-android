// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class HelperSocketTest {
    private val callers = CopyOnWriteArrayList<Socket>()
    private val question = JSONObject().put("type", "who")

    @Test
    fun aLostMessageIsSentAgain() {
        silentFor(2).use { server ->
            greetHelper("127.0.0.1", server.localPort, 1_000, question, TIMEOUTS).socket.use { assertEquals(1_000, it.soTimeout) }
        }
        assertEquals(3, callers.size)
    }

    @Test
    fun itGivesUpAfterTheLastTry() {
        silentFor(9).use { server ->
            assertThrows(SocketTimeoutException::class.java) { greetHelper("127.0.0.1", server.localPort, 1_000, question, TIMEOUTS) }
        }
        assertEquals(3, callers.size)
    }

    /** Accepts everyone, but reads and answers only after [count] callers. */
    private fun silentFor(count: Int) = ServerSocket(0, 5, InetAddress.getLoopbackAddress()).also { server ->
        thread(isDaemon = true) {
            runCatching {
                while (true) {
                    val caller = server.accept()
                    callers += caller
                    if (callers.size <= count) continue
                    HelperFraming.read(BufferedInputStream(caller.getInputStream()))
                    caller.getOutputStream().write(HelperFraming.encode("{}".toByteArray()))
                }
            }
        }
    }

    private companion object {
        val TIMEOUTS = listOf(100, 100, 300)
    }
}
