// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.data

import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** Answers like Tailscale's web API, for one key. */
class FakeTailscale : AutoCloseable {
    class Request(val line: String, val headers: String, val body: String)

    private val server = ServerSocket(0, 10, InetAddress.getLoopbackAddress())
    val url = "http://127.0.0.1:${server.localPort}"
    val requests = CopyOnWriteArrayList<Request>()

    @Volatile var tokenStatus = 200
    @Volatile var token = "first"
    @Volatile var expiresIn = 3600
    @Volatile var devicesStatus = 200
    @Volatile var devices = """{"devices":[]}"""

    /** Called before each answer, which waits for it. */
    @Volatile var beforeAnswer: () -> Unit = {}

    /** The token that is valid now. */
    @Volatile var valid = "first"

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) runCatching {
                server.accept().use { socket ->
                    val input = socket.getInputStream()
                    val head = StringBuilder()
                    while (!head.endsWith("\r\n\r\n")) head.append(input.read().also { check(it >= 0) }.toChar())
                    val length = Regex("(?i)content-length: (\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
                    val body = input.readNBytes(length).decodeToString()
                    val request = Request(head.lines().first(), head.toString(), body)
                    requests += request
                    beforeAnswer()
                    val (status, answer) = answer(request)
                    val redirect = if (status == 302) "Location: $url/elsewhere\r\n" else ""
                    val bytes = answer.toByteArray()
                    socket.getOutputStream().write("HTTP/1.1 $status X\r\nContent-Type: application/json\r\n${redirect}Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray() + bytes)
                }
            }
        }
    }

    private fun answer(request: Request): Pair<Int, String> = when {
        "/oauth/token" in request.line ->
            tokenStatus to if (tokenStatus == 200) """{"access_token":"$token","token_type":"Bearer","expires_in":$expiresIn}""" else """{"message":"no"}"""
        "/tailnet/-/devices" in request.line ->
            if ("Authorization: Bearer $valid\r\n" !in request.headers) 401 to """{"message":"API token invalid"}""" else devicesStatus to devices
        else -> 404 to "{}"
    }

    override fun close() = server.close()
}
