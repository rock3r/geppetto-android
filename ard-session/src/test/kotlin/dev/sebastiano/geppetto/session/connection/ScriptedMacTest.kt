// Copyright © 2026 Turing Software, LLC
// SPDX-License-Identifier: Apache-2.0
// Ported from Marionette Packages/AppleScreenSharing/Tests/AppleScreenSharingTests/ScriptedMacTests.swift
// (upstream 854290c).
// Changed: rewritten with kotlinx.coroutines.test.runTest, StandardTestDispatcher, and testTimeSource.
@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.sebastiano.geppetto.session.connection

import dev.sebastiano.geppetto.ard.crypto.InputCipher
import dev.sebastiano.geppetto.ard.crypto.SRPLogin
import dev.sebastiano.geppetto.ard.media.MediaKey
import dev.sebastiano.geppetto.ard.media.MediaLegKeys
import dev.sebastiano.geppetto.ard.media.MediaOffer
import dev.sebastiano.geppetto.ard.media.MediaReply
import dev.sebastiano.geppetto.ard.media.MediaVideoCodec
import dev.sebastiano.geppetto.ard.protocol.ClientMessage
import dev.sebastiano.geppetto.ard.protocol.EncryptedInputEvent
import dev.sebastiano.geppetto.ard.protocol.Encoding
import dev.sebastiano.geppetto.ard.protocol.InflateStream
import dev.sebastiano.geppetto.ard.protocol.MiscStatus
import dev.sebastiano.geppetto.ard.protocol.PixelFormat
import dev.sebastiano.geppetto.ard.protocol.ProtocolVersion
import dev.sebastiano.geppetto.ard.protocol.RectangleBody
import dev.sebastiano.geppetto.ard.protocol.SecurityType
import dev.sebastiano.geppetto.ard.protocol.ServerEvent
import dev.sebastiano.geppetto.ard.protocol.SessionSelectCommand
import dev.sebastiano.geppetto.ard.protocol.SessionSelectResult
import dev.sebastiano.geppetto.ard.protocol.VirtualDisplayMode
import dev.sebastiano.geppetto.session.testing.PipeStream
import dev.sebastiano.geppetto.session.testing.ScriptedMac
import dev.sebastiano.geppetto.session.testing.ScriptedMac.Options
import dev.sebastiano.geppetto.session.testing.ScriptedMac.Received
import dev.sebastiano.geppetto.session.testing.ScriptedMacTransport
import dev.sebastiano.geppetto.session.transport.ByteStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** Runs a test body with real time and a generous limit. */
internal fun scripted(limit: Duration = 60.seconds, body: suspend CoroutineScope.() -> Unit) = runBlocking {
    withTimeout(limit) { body() }
}

private fun virtualScripted(body: suspend TestScope.(CoroutineDispatcher) -> Unit) = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    body(dispatcher)
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun TestScope.advanceUntil(
    what: String,
    limit: Duration = 30.seconds,
    step: Duration = 10.milliseconds,
    condition: () -> Boolean,
) {
    var elapsed = Duration.ZERO
    runCurrent()
    while (!condition()) {
        if (elapsed >= limit) fail("timed out waiting for $what")
        advanceTimeBy(step)
        runCurrent()
        elapsed += step
    }
}

private fun TestScope.connect(
    transport: ScriptedMacTransport,
    dispatcher: CoroutineDispatcher,
    configuration: ARDConnection.Configuration = ARDConnection.Configuration(),
    wrapStream: (ByteStream) -> ByteStream = { it },
): ARDConnection = ARDConnection(
    stream = wrapStream(transport.openStream()),
    configuration = configuration,
    ioDispatcher = dispatcher,
    computeDispatcher = dispatcher,
    timeSource = testTimeSource,
)

private fun mediaKey(seed: Int): MediaKey = MediaKey(ByteArray(MediaKey.LENGTH) { (seed + it).toByte() })

private suspend fun readZlibUpdate(connection: ARDConnection, inflater: InflateStream): Pair<ServerEvent.Rectangle, ByteArray> {
    while (true) {
        val event = connection.nextEvent() ?: fail("connection closed before zlib rectangle")
        if (event is ServerEvent.Rectangle && event.rectangle.body is RectangleBody.Zlib) {
            val header = event.rectangle.header
            val body = event.rectangle.body as RectangleBody.Zlib
            val expected = header.width.toInt() * header.height.toInt() * 4
            return event to inflater.inflateExactly(body.data, expected)
        }
    }
}

private fun assertPixelsMatch(
    bytes: ByteArray,
    startX: Int,
    startY: Int,
    width: Int,
    height: Int,
    generation: Int,
) {
    for (row in 0 until height) {
        for (column in 0 until width) {
            val offset = (row * width + column) * 4
            val expected = ScriptedMac.pixel(startX + column, startY + row, generation)
            assertContentEquals(expected, bytes.copyOfRange(offset, offset + 4))
        }
    }
}

class ScriptedMacTest {
    @Test
    fun logsInSetsUpEncryptionAndShowsTheMacsPixelsExactly() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(), dispatcher = d)
        val connection = connect(transport, d)
        val inflater = InflateStream()
        try {
            val established = connection.handshake("tester", "s3cret")
            assertTrue(established.isEncrypted)
            assertEquals(SecurityType.diffieHellman, established.usedSecurityType)

            val mac = transport.latest
            connection.setPixelFormat(PixelFormat.bgrx)
            connection.send(ClientMessage.setEncodings(listOf(Encoding.zlib)))
            connection.send(ClientMessage.framebufferUpdateRequest(false, 0u, 0u, 64u, 48u))

            val (firstRect, firstPixels) = readZlibUpdate(connection, inflater)
            assertEquals(64, firstRect.rectangle.header.width.toInt())
            assertEquals(48, firstRect.rectangle.header.height.toInt())
            assertPixelsMatch(firstPixels, 0, 0, 64, 48, 0)

            mac.repaint(10, 12, 8, 6, 3)
            val (secondRect, secondPixels) = readZlibUpdate(connection, inflater)
            assertEquals(10, secondRect.rectangle.header.x.toInt())
            assertEquals(12, secondRect.rectangle.header.y.toInt())
            assertEquals(8, secondRect.rectangle.header.width.toInt())
            assertEquals(6, secondRect.rectangle.header.height.toInt())
            assertPixelsMatch(secondPixels, 10, 12, 8, 6, 3)

            mac.record { r ->
                assertEquals(listOf("tester" to "s3cret"), r.logins)
                assertTrue(r.isEncrypted)
                assertTrue(Received.Encryption(1) in r.prelude)
                assertTrue(Received.Encryption(2) in r.prelude)
            }
        } finally {
            inflater.close()
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun survivesTheMacsBytesArrivingOneAtATime() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(), chunkLimit = 1, dispatcher = d)
        val connection = connect(transport, d)
        val inflater = InflateStream()
        try {
            val established = connection.handshake("tester", "s3cret")
            assertTrue(established.isEncrypted)

            connection.setPixelFormat(PixelFormat.bgrx)
            connection.send(ClientMessage.setEncodings(listOf(Encoding.zlib)))
            connection.send(ClientMessage.framebufferUpdateRequest(false, 0u, 0u, 64u, 48u))
            val (_, full) = readZlibUpdate(connection, inflater)
            assertPixelsMatch(full, 0, 0, 64, 48, 0)

            transport.latest.repaint(3, 3, 20, 20, 5)
            val (rect, updated) = readZlibUpdate(connection, inflater)
            assertEquals(3, rect.rectangle.header.x.toInt())
            assertEquals(3, rect.rectangle.header.y.toInt())
            assertEquals(20, rect.rectangle.header.width.toInt())
            assertEquals(20, rect.rectangle.header.height.toInt())
            assertPixelsMatch(updated, 3, 3, 20, 20, 5)
        } finally {
            inflater.close()
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun survivesAnyReadSize() = virtualScripted { d ->
        for (chunk in listOf(2, 3, 7, 61, 4096)) {
            val transport = ScriptedMacTransport(Options(), chunkLimit = chunk, dispatcher = d)
            val connection = connect(transport, d)
            val inflater = InflateStream()
            try {
                assertTrue(connection.handshake("tester", "s3cret").isEncrypted)
                connection.setPixelFormat(PixelFormat.bgrx)
                connection.send(ClientMessage.setEncodings(listOf(Encoding.zlib)))
                connection.send(ClientMessage.framebufferUpdateRequest(false, 0u, 0u, 64u, 48u))
                val (_, full) = readZlibUpdate(connection, inflater)
                assertPixelsMatch(full, 0, 0, 64, 48, 0)
            } finally {
                inflater.close()
                connection.close()
                transport.shutDown()
            }
        }
    }

    @Test
    fun aWrongPasswordIsAskedForAgainOnANewConnection() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(), dispatcher = d)
        val first = connect(transport, d)
        try {
            assertFailsWith<ARDException.AuthenticationFailed> { first.handshake("tester", "wrong") }
        } finally {
            first.close()
        }
        val second = connect(transport, d)
        try {
            assertTrue(second.handshake("tester", "s3cret").isEncrypted)
            assertEquals(
                listOf(listOf("tester" to "wrong"), listOf("tester" to "s3cret")),
                transport.macs.map { mac -> mac.record { it.logins.toList() } },
            )
        } finally {
            second.close()
            transport.shutDown()
        }
    }

    @Test
    fun aPasswordTooLongForTheExchangeIsRefusedWithoutBeingSent() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(), dispatcher = d)
        val connection = connect(transport, d)
        try {
            assertFailsWith<ARDException.CredentialTooLong> {
                connection.handshake("tester", "x".repeat(64))
            }
            assertTrue(transport.latest.record { it.logins.isEmpty() })
        } finally {
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun srpIsChosenWhereOfferedAndCarriesTheSession() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(securityTypes = listOf(30, 33, 35, 36)), dispatcher = d)
        val connection = connect(transport, d)
        val inflater = InflateStream()
        try {
            val established = connection.handshake("tester", "s3cret")
            assertEquals(SecurityType.srp, established.usedSecurityType)
            assertTrue(established.isEncrypted)
            transport.latest.record { r ->
                assertEquals(listOf("tester" to true), r.srpLogins)
                assertTrue(r.logins.isEmpty())
            }
            connection.setPixelFormat(PixelFormat.bgrx)
            connection.send(ClientMessage.setEncodings(listOf(Encoding.zlib)))
            connection.send(ClientMessage.framebufferUpdateRequest(false, 0u, 0u, 64u, 48u))
            val (_, pixels) = readZlibUpdate(connection, inflater)
            assertPixelsMatch(pixels, 0, 0, 64, 48, 0)
        } finally {
            inflater.close()
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun theSRPLoginTypeAndFirstMessageAreReadTogether() = virtualScripted { d ->
        val transport = ScriptedMacTransport(
            Options(securityTypes = listOf(30, 33, 35, 36), loopsOnAMisreadFirstMessage = true),
            dispatcher = d,
        )
        val connection = connect(transport, d)
        try {
            val established = connection.handshake("tester", "s3cret")
            assertEquals(SecurityType.srp, established.usedSecurityType)
            assertFalse(transport.latest.record { it.misreadFirstMessage })
        } finally {
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun aHeldUpWriterStillSendsAFirstMessageTheMacReadsRight() = virtualScripted { d ->
        val transport = ScriptedMacTransport(
            Options(securityTypes = listOf(30, 33, 35, 36), loopsOnAMisreadFirstMessage = true),
            dispatcher = d,
        )
        val writes = AtomicInteger(0)
        val connection = connect(transport, d) { inner ->
            object : ByteStream by inner {
                override suspend fun write(data: ByteArray) {
                    if (writes.incrementAndGet() == 2) delay(400.milliseconds)
                    inner.write(data)
                }
            }
        }
        try {
            val established = connection.handshake("tester", "s3cret")
            assertEquals(SecurityType.srp, established.usedSecurityType)
            assertFalse(transport.latest.record { it.misreadFirstMessage })
        } finally {
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun theTypeAloneThenMessageOneIsMisreadOnlyWhenTheyArriveTogether() = virtualScripted { d ->
        suspend fun runCase(together: Boolean): Boolean {
            val (client, server) = PipeStream.pair()
            val mac = ScriptedMac(
                server,
                Options(securityTypes = listOf(30, 33, 35, 36), loopsOnAMisreadFirstMessage = true),
            )
            val job = launch(d) { runCatching { mac.run() } }
            try {
                client.readExactly(12)
                client.write(ProtocolVersion.apple.encoded)
                val count = client.readExactly(1)[0].toInt() and 0xFF
                client.readExactly(count)
                val first = SRPLogin.firstMessage("tester")
                client.write(byteArrayOf(36))
                if (!together) delay(100.milliseconds)
                client.write(first)
                if (together) {
                    job.join()
                } else {
                    val challengeLength = client.readExactly(4)
                    assertEquals(4, challengeLength.size)
                    job.cancel()
                }
                return mac.record { it.misreadFirstMessage }
            } finally {
                client.close()
                server.close()
                job.cancel()
            }
        }
        assertTrue(runCase(together = true))
        assertFalse(runCase(together = false))
    }

    @Test
    fun aWrongPasswordOverSRPIsAskedForAgain() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(securityTypes = listOf(30, 33, 35, 36)), dispatcher = d)
        val first = connect(transport, d)
        try {
            assertFailsWith<ARDException.AuthenticationFailed> { first.handshake("tester", "wrong") }
            transport.latest.record { r ->
                assertEquals(listOf("tester" to false), r.srpLogins)
                assertTrue(r.logins.isEmpty())
            }
        } finally {
            first.close()
        }
        val second = connect(transport, d)
        try {
            val established = second.handshake("tester", "s3cret")
            assertEquals(SecurityType.srp, established.usedSecurityType)
            assertTrue(established.isEncrypted)
        } finally {
            second.close()
            transport.shutDown()
        }
    }

    @Test
    fun aMacThatCannotProveItselfIsRefusedWithoutFallingBack() = virtualScripted { d ->
        val transport = ScriptedMacTransport(
            Options(securityTypes = listOf(30, 33, 35, 36), forgesSRPProof = true),
            dispatcher = d,
        )
        val connection = connect(transport, d)
        try {
            assertFailsWith<ARDException.ServerNotAuthenticated> { connection.handshake("tester", "s3cret") }
            assertTrue(transport.latest.record { it.logins.isEmpty() })
        } finally {
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun aLoginThatCannotProveTheMacIsRefusedWhenProofIsRequired() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(securityTypes = listOf(30, 33, 35)), dispatcher = d)
        val connection = connect(transport, d, ARDConnection.Configuration(requiresSRP = true))
        try {
            assertFailsWith<ARDException.Unsupported> { connection.handshake("tester", "s3cret") }
            assertTrue(transport.latest.record { it.logins.isEmpty() })
        } finally {
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun aVNCPasswordAloneGivesASessionInClear() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(securityTypes = listOf(2)), dispatcher = d)
        val connection = connect(transport, d)
        val inflater = InflateStream()
        try {
            val established = connection.handshake("tester", "s3cret")
            assertEquals(SecurityType.vncPassword, established.usedSecurityType)
            assertFalse(established.isEncrypted)
            assertNull(established.inputKey)
            assertEquals(listOf(true), transport.latest.record { it.vncPasswordLogins.toList() })

            connection.setPixelFormat(PixelFormat.bgrx)
            connection.send(ClientMessage.setEncodings(listOf(Encoding.zlib)))
            connection.send(ClientMessage.framebufferUpdateRequest(false, 0u, 0u, 64u, 48u))
            val (_, pixels) = readZlibUpdate(connection, inflater)
            assertPixelsMatch(pixels, 0, 0, 64, 48, 0)
        } finally {
            inflater.close()
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun aVNCPasswordIsOnlyALastResort() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(securityTypes = listOf(2, 30, 33, 35)), dispatcher = d)
        val connection = connect(transport, d)
        try {
            val established = connection.handshake("tester", "s3cret")
            assertEquals(SecurityType.diffieHellman, established.usedSecurityType)
            assertTrue(established.isEncrypted)
            assertTrue(transport.latest.record { it.vncPasswordLogins.isEmpty() })
        } finally {
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun aMacIsToldFromOtherServersByItsLogins() {
        assertTrue(ARDConnection.isMac(listOf(SecurityType.srp, SecurityType.diffieHellman, SecurityType.rsa)))
        assertTrue(ARDConnection.isMac(listOf(SecurityType.diffieHellman)))
        assertTrue(ARDConnection.isMac(listOf(SecurityType.rsa)))
        assertFalse(ARDConnection.isMac(listOf(SecurityType.srp)))
        assertFalse(ARDConnection.isMac(listOf(SecurityType.vncPassword)))
        assertFalse(ARDConnection.isMac(emptyList()))
    }

    @Test
    fun wayshareIsLoggedInToWithSRPAndRunsInRecords() = virtualScripted { d ->
        val transport = ScriptedMacTransport(
            Options(securityTypes = listOf(36), isWayshare = true, wayshareEncrypts = true),
            dispatcher = d,
        )
        val connection = connect(transport, d)
        val inflater = InflateStream()
        try {
            val established = connection.handshake("tester", "s3cret")
            assertEquals(SecurityType.srp, established.usedSecurityType)
            assertTrue(established.isEncrypted)
            assertNull(established.inputKey)
            connection.setPixelFormat(PixelFormat.bgrx)
            connection.send(ClientMessage.setEncodings(listOf(Encoding.zlib)))
            connection.send(ClientMessage.framebufferUpdateRequest(false, 0u, 0u, 64u, 48u))
            val (_, pixels) = readZlibUpdate(connection, inflater)
            assertPixelsMatch(pixels, 0, 0, 64, 48, 0)
            advanceUntil("wayshare records") {
                transport.latest.record { it.isEncrypted && Received.Encryption(2) in it.prelude }
            }
        } finally {
            inflater.close()
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun aServerThatWillNotEncryptTheSessionGivesASessionInClear() = virtualScripted { d ->
        val transport = ScriptedMacTransport(
            Options(securityTypes = listOf(36), isWayshare = true, wayshareEncrypts = false),
            dispatcher = d,
        )
        val connection = connect(transport, d)
        val inflater = InflateStream()
        try {
            val established = connection.handshake("tester", "s3cret")
            assertEquals(SecurityType.srp, established.usedSecurityType)
            assertFalse(established.isEncrypted)
            assertNull(established.inputKey)
            connection.setPixelFormat(PixelFormat.bgrx)
            connection.send(ClientMessage.setEncodings(listOf(Encoding.zlib)))
            connection.send(ClientMessage.framebufferUpdateRequest(false, 0u, 0u, 64u, 48u))
            val (_, pixels) = readZlibUpdate(connection, inflater)
            assertPixelsMatch(pixels, 0, 0, 64, 48, 0)
        } finally {
            inflater.close()
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun aMacThatSaysItWillNotEncryptIsRefused() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(stripsSetEncryption = true), dispatcher = d)
        val connection = connect(transport, d)
        try {
            assertFailsWith<ARDException.NotEncrypted> { connection.handshake("tester", "s3cret") }
            delay(100.milliseconds)
            transport.latest.record { r ->
                assertTrue(r.prelude.isEmpty())
                assertTrue(r.messages.isEmpty())
            }
        } finally {
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun whereEncryptionIsRequiredAVNCPasswordIsNotUsed() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(securityTypes = listOf(2)), dispatcher = d)
        val connection = connect(transport, d, ARDConnection.Configuration(requiresEncryption = true))
        try {
            assertFailsWith<ARDException.NotEncrypted> { connection.handshake("tester", "s3cret") }
            assertTrue(transport.latest.record { it.vncPasswordLogins.isEmpty() })
        } finally {
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun whereEncryptionIsRequiredAServerInClearIsRefused() = virtualScripted { d ->
        val transport = ScriptedMacTransport(
            Options(securityTypes = listOf(36), isWayshare = true, wayshareEncrypts = false),
            dispatcher = d,
        )
        val connection = connect(transport, d, ARDConnection.Configuration(requiresEncryption = true))
        try {
            assertFailsWith<ARDException.NotEncrypted> { connection.handshake("tester", "s3cret") }
            delay(100.milliseconds)
            transport.latest.record { r ->
                assertTrue(r.prelude.isEmpty())
                assertTrue(r.messages.isEmpty())
            }
        } finally {
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun aServerThatIsNotAMacIsAnotherProtocolAndNothingIsAsked() = virtualScripted { d ->
        val (client, server) = PipeStream.pair()
        val connection = ARDConnection(client, ioDispatcher = d, computeDispatcher = d, timeSource = testTimeSource)
        try {
            server.write("RFB 003.008\n".toByteArray(Charsets.US_ASCII))
            assertFailsWith<ARDException.OtherProtocol> { connection.expectAppleServer() }
            delay(50.milliseconds)
            assertEquals(0, server.availableCount())
        } finally {
            connection.close()
            server.close()
        }
    }

    @Test
    fun aMacWithNoLoginThisClientKnowsIsUnsupported() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(securityTypes = listOf(33, 35)), dispatcher = d)
        val connection = connect(transport, d)
        try {
            assertFailsWith<ARDException.Unsupported> { connection.handshake("tester", "s3cret") }
        } finally {
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun aRefusalBeforeTheLoginCarriesTheMacsReason() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(refusal = "Too many viewers"), dispatcher = d)
        val connection = connect(transport, d)
        try {
            val error = assertFailsWith<ARDException.Refused> { connection.handshake("tester", "s3cret") }
            assertEquals("Too many viewers", error.reason)
        } finally {
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun aMacThatAnswersInThePlainFormIsUnsupported() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(answersInPlainForm = true), dispatcher = d)
        val connection = connect(transport, d)
        try {
            assertFailsWith<ARDException.Unsupported> { connection.handshake("tester", "s3cret") }
        } finally {
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun aMacThatHangsUpDuringTheHandshakeIsNamedInTheFailure() = virtualScripted { d ->
        val (client, server) = PipeStream.pair()
        val connection = ARDConnection(client, ioDispatcher = d, computeDispatcher = d, timeSource = testTimeSource)
        try {
            server.write(ProtocolVersion.apple.encoded)
            server.close()
            assertFailsWith<ARDException.ClosedByPeer> { connection.handshake("tester", "s3cret") }
        } finally {
            connection.close()
            server.close()
        }
    }

    @Test
    fun aMacThatGoesQuietDuringTheLoginTimesOut() = virtualScripted { d ->
        val (client1, server1) = PipeStream.pair()
        val quiet1 = ARDConnection(client1, ioDispatcher = d, computeDispatcher = d, timeSource = testTimeSource)
        val mac1 = launch(d) {
            server1.write(ProtocolVersion.apple.encoded)
            server1.readExactly(12)
            server1.write(byteArrayOf(1, 30))
            server1.readExactly(1)
        }
        try {
            assertNull(withTimeoutOrNull(300.milliseconds) { quiet1.handshake("tester", "s3cret") })
        } finally {
            mac1.cancel()
            quiet1.close()
            server1.close()
        }

        val (client2, server2) = PipeStream.pair()
        val quiet2 = ARDConnection(client2, ioDispatcher = d, computeDispatcher = d, timeSource = testTimeSource)
        val mac2 = launch(d) {
            server2.write(ProtocolVersion.apple.encoded)
            server2.readExactly(12)
            server2.write(byteArrayOf(1, 30))
            server2.readExactly(1)
        }
        try {
            val attempt = async { runCatching { quiet2.handshake("tester", "s3cret") } }
            advanceTimeBy(100.milliseconds)
            runCurrent()
            quiet2.close()
            assertIs<ARDException.ClosedByPeer>(attempt.await().exceptionOrNull())
        } finally {
            mac2.cancel()
            quiet2.close()
            server2.close()
        }
    }

    @Test
    fun theMacHangingUpEndsTheSessionAndSaysSo() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(), dispatcher = d)
        val connection = connect(transport, d)
        try {
            connection.handshake("tester", "s3cret")
            assertEquals(ServerEvent.UpdateEnded, connection.nextEvent())
            transport.latest.hangUp()
            assertNull(connection.nextEvent())
        } finally {
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun garbageInsideTheEncryptedStreamEndsTheSessionAsAViolation() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(), dispatcher = d)
        val connection = connect(transport, d)
        try {
            connection.handshake("tester", "s3cret")
            assertEquals(ServerEvent.UpdateEnded, connection.nextEvent())
            transport.latest.send(ByteArray(32) { 0x55 })
            assertFailsWith<ARDException.ProtocolViolation> { connection.nextEvent() }
        } finally {
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun aBellIsPassedOn() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(), dispatcher = d)
        val connection = connect(transport, d)
        try {
            connection.handshake("tester", "s3cret")
            transport.latest.sendBell()
            while (true) {
                val event = connection.nextEvent() ?: fail("closed before bell")
                if (event == ServerEvent.Bell) break
            }
        } finally {
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun aMacThatGoesQuietEndsTheSessionAsLost() = virtualScripted { d ->
        val limit = 1.seconds
        val aliveTransport = ScriptedMacTransport(Options(heartbeatInterval = 300.milliseconds), dispatcher = d)
        val alive = connect(aliveTransport, d)
        val heartbeats = AtomicInteger(0)
        try {
            alive.handshake("tester", "s3cret")
            val reader = launch(d) {
                while (true) {
                    val event = alive.nextEvent() ?: break
                    if (event == ServerEvent.Status(MiscStatus.heartbeat)) heartbeats.incrementAndGet()
                }
            }
            assertNull(withTimeoutOrNull(2500.milliseconds) { alive.awaitSilence(limit, pollInterval = 50.milliseconds) })
            assertTrue(heartbeats.get() >= 3, "expected at least 3 heartbeats, got ${heartbeats.get()}")
            reader.cancel()
        } finally {
            alive.close()
            aliveTransport.shutDown()
        }

        val quietTransport = ScriptedMacTransport(Options(heartbeatInterval = null), dispatcher = d)
        val silent = connect(quietTransport, d)
        try {
            silent.handshake("tester", "s3cret")
            val reader = launch(d) { while (silent.nextEvent() != null) {} }
            val started = testTimeSource.markNow()
            assertNotNull(withTimeoutOrNull(5.seconds) { silent.awaitSilence(limit, pollInterval = 50.milliseconds) })
            assertTrue(started.elapsedNow() < 3.seconds)
            assertTrue(silent.silence() >= limit)
            reader.cancel()
        } finally {
            silent.close()
            quietTransport.shutDown()
        }
    }

    @Test
    fun inputSealedUnderTheRecordKeyReachesTheMac() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(takesEncryptedInput = true), dispatcher = d)
        val connection = connect(transport, d)
        try {
            val established = connection.handshake("tester", "s3cret")
            val inputKey = assertNotNull(established.inputKey)
            val cipher = InputCipher(inputKey)

            connection.send(cipher.message(EncryptedInputEvent.plainFlags, EncryptedInputEvent.keyBlock(0x61u, true, 1000u)))
            connection.send(cipher.message(EncryptedInputEvent.plainFlags, EncryptedInputEvent.pointerBlock(1u, 10u, 20u, 2000u)))
            connection.send(ClientMessage.pointerEvent(0u, 10u, 20u))

            advanceUntil("input recorded") {
                transport.latest.record { it.messages.size == 3 && it.sealedInput.size == 2 }
            }
            transport.latest.record { r ->
                assertEquals(
                    listOf(
                        Received.Key(0x61u, true),
                        Received.Pointer(1, 10, 20),
                        Received.Pointer(0, 10, 20),
                    ),
                    r.messages,
                )
                assertEquals(listOf(1000u, 2000u), r.sealedInput.map { it.elapsedMicroseconds })
            }
        } finally {
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun aDisplayConfigurationAndAMediaOfferAreAnswered() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(), dispatcher = d)
        val connection = connect(transport, d)
        try {
            connection.handshake("tester", "s3cret")
            val mode = VirtualDisplayMode.fitting(800, 600, 1)
            connection.send(ClientMessage.setEncodings(Encoding.highPerformance))
            connection.send(ClientMessage.setDisplayConfiguration(listOf(mode), dynamic = true))

            var sawLayout = false
            var sawPorts = false
            while (!sawLayout || !sawPorts) {
                val event = connection.nextEvent() ?: fail("closed before ports")
                if (event is ServerEvent.Rectangle) {
                    when (val body = event.rectangle.body) {
                        is RectangleBody.DisplayLayout -> sawLayout = true
                        is RectangleBody.MediaStream -> if (MediaReply.parse(body.data) is MediaReply.Ports) sawPorts = true
                        else -> {}
                    }
                }
            }

            val offer = MediaOffer(
                sessionID = UUID.randomUUID(),
                flags = MediaOffer.Flags.SIXTY_FRAMES_PER_SECOND + MediaOffer.Flags.OMIT_CURSOR,
                audioSSRC = 1u,
                audioKeys = MediaLegKeys(mediaKey(1), mediaKey(2)),
                videos = listOf(
                    MediaOffer.Video(
                        ssrc = 2u,
                        keys = MediaLegKeys(mediaKey(3), mediaKey(4)),
                        width = mode.pixelWidth.toUShort(),
                        height = mode.pixelHeight.toUShort(),
                        codec = MediaVideoCodec.HEVC,
                        tilesPerFrame = 1,
                    ),
                ),
            )
            connection.send(offer.message())
            while (true) {
                val event = connection.nextEvent() ?: fail("closed before media answer")
                if (event is ServerEvent.Rectangle) {
                    val body = event.rectangle.body
                    if (body is RectangleBody.MediaStream) {
                        val reply = MediaReply.parse(body.data)
                        if (reply is MediaReply.Answer) {
                            assertEquals(1, reply.videoLegs)
                            break
                        }
                    }
                }
            }
            assertEquals(listOf(listOf(mode)), transport.latest.configurations)
            assertEquals(1, transport.latest.offerCount)
        } finally {
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun someoneElseAtTheConsoleIsAskedAndTheSessionFollows() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(consoleUser = "Ada", consoleAnswers = listOf(true)), dispatcher = d)
        val connection = connect(transport, d, ARDConnection.Configuration(requestsSessionSelect = true))
        try {
            val loggedIn = connection.logIn("tester", "s3cret")
            assertEquals("Ada", loggedIn.sessionSelect?.consoleUser)
            val result = connection.selectSession(SessionSelectCommand.askConsoleUser, "Test Viewer", "tester", "s3cret")
            assertEquals(SessionSelectResult.Accepted, result)
            assertTrue(connection.open().isEncrypted)
        } finally {
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun aDeclinedRequestOffersTheChoiceAgainAndLoggingInSendsTheCredentials() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(consoleUser = "Ada", consoleAnswers = listOf(false)), dispatcher = d)
        val connection = connect(transport, d, ARDConnection.Configuration(requestsSessionSelect = true))
        try {
            connection.logIn("tester", "s3cret")
            val declined = connection.selectSession(SessionSelectCommand.askConsoleUser, "Test Viewer", "tester", "s3cret")
            assertIs<SessionSelectResult.Declined>(declined)
            assertEquals("Ada", declined.offer.consoleUser)
            val accepted = connection.selectSession(SessionSelectCommand.logInAsSelf, "Test Viewer", "tester", "s3cret")
            assertEquals(SessionSelectResult.Accepted, accepted)
            assertEquals(listOf("tester" to "s3cret"), transport.latest.record { it.sessionLogins.toList() })
            assertTrue(connection.open().isEncrypted)
        } finally {
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun theHandshakeAloneRefusesAnOffer() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(consoleUser = "Ada"), dispatcher = d)
        val connection = connect(transport, d, ARDConnection.Configuration(requestsSessionSelect = true))
        try {
            assertFailsWith<ARDException.Unsupported> { connection.handshake("tester", "s3cret") }
        } finally {
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun waitingForAnAnswerThatNeverComesCanBeCancelledOrRunsOut() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(consoleUser = "Ada", consoleAnswers = emptyList()), dispatcher = d)
        val connection = connect(transport, d, ARDConnection.Configuration(requestsSessionSelect = true))
        try {
            connection.logIn("tester", "s3cret")
            var failure: Throwable? = null
            val attempt = async {
                try {
                    connection.selectSession(SessionSelectCommand.askConsoleUser, "Test Viewer", "tester", "s3cret")
                } catch (error: Throwable) {
                    failure = error
                    throw error
                }
            }
            delay(300.milliseconds)
            assertFalse(attempt.isCompleted)
            val started = testTimeSource.markNow()
            attempt.cancel()
            attempt.join()
            assertTrue(attempt.isCancelled)
            assertIs<CancellationException>(failure)
            assertTrue(started.elapsedNow() < 2.seconds)
        } finally {
            connection.close()
        }

        val patient = connect(transport, d, ARDConnection.Configuration(requestsSessionSelect = true))
        try {
            patient.logIn("tester", "s3cret")
            assertNull(
                withTimeoutOrNull(200.milliseconds) {
                    patient.selectSession(SessionSelectCommand.askConsoleUser, "Test Viewer", "tester", "s3cret")
                },
            )
        } finally {
            patient.close()
            transport.shutDown()
        }
    }

    @Test
    fun aDirectConnectionToTheConsoleIsTakenWithoutAsking() = virtualScripted { d ->
        val transport = ScriptedMacTransport(
            Options(consoleUser = "Ada", sessionSelectCommands = listOf(SessionSelectCommand.connectToConsole)),
            dispatcher = d,
        )
        val connection = connect(transport, d, ARDConnection.Configuration(requestsSessionSelect = true))
        try {
            val loggedIn = connection.logIn("tester", "s3cret")
            assertTrue(SessionSelectCommand.connectToConsole in assertNotNull(loggedIn.sessionSelect).commands)
            val result = connection.selectSession(SessionSelectCommand.connectToConsole, "Test Viewer", "tester", "s3cret")
            assertEquals(SessionSelectResult.Accepted, result)
            assertTrue(connection.open().isEncrypted)
        } finally {
            connection.close()
            transport.shutDown()
        }
    }

    @Test
    fun aMacWithNobodyElseAtTheConsoleAsksNothing() = virtualScripted { d ->
        val transport = ScriptedMacTransport(Options(consoleUser = null), dispatcher = d)
        val connection = connect(transport, d, ARDConnection.Configuration(requestsSessionSelect = true))
        try {
            val loggedIn = connection.logIn("tester", "s3cret")
            assertNull(loggedIn.sessionSelect)
            assertTrue(connection.open().isEncrypted)
        } finally {
            connection.close()
            transport.shutDown()
        }
    }
}
