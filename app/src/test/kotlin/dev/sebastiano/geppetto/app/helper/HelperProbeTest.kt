// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import dev.sebastiano.geppetto.app.helper.HelperProbe.Answer
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HelperProbeTest {
    private val mine = Answer(1, "a", pairing = false, sameUser = true)
    private val other = Answer(2, "b", pairing = true, sameUser = false)

    @Test
    fun picksTheHelperOfTheSessionsUser() {
        assertEquals(mine, HelperProbe.choose(listOf(other, mine)))
        assertEquals(other, HelperProbe.choose(listOf(other)))
        assertNull("two strangers", HelperProbe.choose(listOf(other, other.copy(port = 3))))
        assertNull(HelperProbe.choose(emptyList()))
    }

    @Test
    fun findsAHelperNextToAClosedPortAndSomethingElse() = runBlocking {
        val closed = ServerSocket(0).use { it.localPort }
        server("HTTP/1.1 400 Bad Request\r\n\r\n".toByteArray()).use { web ->
            val answer = JSONObject().put("type", "helper").put("id", "abc").put("pairing", true).put("sameUser", true)
            server(HelperFraming.encode(answer.toString().toByteArray())).use { helper ->
                val found = HelperProbe.find("127.0.0.1", "seb", listOf(closed, web.localPort, helper.localPort))
                assertEquals(Answer(helper.localPort, "abc", pairing = true, sameUser = true), found)
            }
            assertNull(HelperProbe.find("127.0.0.1", "seb", listOf(closed, web.localPort)))
        }
    }

    /** Reads one frame from each caller, then sends [reply]. */
    private fun server(reply: ByteArray) = ServerSocket(0, 5, InetAddress.getLoopbackAddress()).also { server ->
        thread(isDaemon = true) {
            runCatching {
                while (true) server.accept().use {
                    HelperFraming.read(BufferedInputStream(it.getInputStream()))
                    it.getOutputStream().write(reply)
                }
            }
        }
    }
}
