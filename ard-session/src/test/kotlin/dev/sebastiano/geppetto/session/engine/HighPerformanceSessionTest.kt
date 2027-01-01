// Copyright © 2026 Turing Software, LLC
// SPDX-License-Identifier: Apache-2.0
// Ported from Marionette Packages/AppleScreenSharing/Tests/AppleScreenSharingTests/ScriptedMacTests.swift
// (upstream 854290c).
// Changed: rewritten with virtual time (runTest + StandardTestDispatcher + testTimeSource) and an
// in-memory FakeMediaPath for the 37 unit/state-machine tests, and deterministic waits for the
// real TCP+UDP end-to-end test.
package dev.sebastiano.geppetto.session.engine

import dev.sebastiano.geppetto.ard.media.MediaLegKeys
import dev.sebastiano.geppetto.ard.media.MediaVideoCodec
import dev.sebastiano.geppetto.ard.protocol.DisplayLayout
import dev.sebastiano.geppetto.ard.protocol.Encoding
import dev.sebastiano.geppetto.ard.protocol.MiscStatus
import dev.sebastiano.geppetto.ard.protocol.VirtualDisplayMode
import dev.sebastiano.geppetto.ard.srtp.SRTPSession
import dev.sebastiano.geppetto.session.engine.HighPerformanceSession.State
import dev.sebastiano.geppetto.session.media.MediaStreamReceiver
import dev.sebastiano.geppetto.session.testing.ScriptedMac
import dev.sebastiano.geppetto.session.testing.ScriptedMac.HighPerformanceScript
import dev.sebastiano.geppetto.session.testing.ScriptedMac.Options
import dev.sebastiano.geppetto.session.testing.ScriptedMac.Received
import dev.sebastiano.geppetto.session.testing.ScriptedMacServer
import dev.sebastiano.geppetto.session.testing.ScriptedMacTransport
import dev.sebastiano.geppetto.session.testing.ScriptedMediaPath
import dev.sebastiano.geppetto.session.transport.Datagram
import dev.sebastiano.geppetto.session.transport.DatagramChannel
import dev.sebastiano.geppetto.session.transport.DatagramOptions
import dev.sebastiano.geppetto.session.transport.Endpoint
import dev.sebastiano.geppetto.session.transport.TcpByteStream
import dev.sebastiano.geppetto.session.transport.TransportException
import dev.sebastiano.geppetto.session.transport.TransportProvider
import java.io.ByteArrayOutputStream
import java.util.Collections
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import kotlinx.coroutines.withTimeout

private val smallMode = VirtualDisplayMode(pixelWidth = 320u, pixelHeight = 200u, pointWidth = 320u, pointHeight = 200u)

private fun mode(width: Int, height: Int): VirtualDisplayMode = VirtualDisplayMode.fitting(width, height, 1)

private val quick = HighPerformanceSession.Timing(
    inputSettlingTime = Duration.ZERO,
    displayChangeInputHold = 100.milliseconds,
)

private fun writeU32(output: ByteArrayOutputStream, value: UInt) {
    output.write((value shr 24).toInt() and 0xff)
    output.write((value shr 16).toInt() and 0xff)
    output.write((value shr 8).toInt() and 0xff)
    output.write(value.toInt() and 0xff)
}

private fun u32(bytes: ByteArray, offset: Int): UInt =
    (((bytes[offset].toInt() and 0xff) shl 24) or
        ((bytes[offset + 1].toInt() and 0xff) shl 16) or
        ((bytes[offset + 2].toInt() and 0xff) shl 8) or
        (bytes[offset + 3].toInt() and 0xff)).toUInt()

private class FakeMediaChannel(
    override val localPort: UShort,
    private val clock: TimeSource.WithComparableMarks,
    private val onSent: (ByteArray) -> Unit,
) : DatagramChannel {
    private val lock = Any()
    private var onReceive: ((Datagram) -> Unit)? = null
    private var closed = false

    val isClosed: Boolean get() = synchronized(lock) { closed }

    override fun start(onReceive: (Datagram) -> Unit, onClose: (TransportException?) -> Unit) {
        synchronized(lock) { this.onReceive = onReceive }
    }

    override fun send(payload: ByteArray) {
        if (synchronized(lock) { closed }) return
        onSent(payload.copyOf())
    }

    override fun close() {
        synchronized(lock) {
            closed = true
            onReceive = null
        }
    }

    fun arrive(payload: ByteArray) {
        val callback = synchronized(lock) { if (closed) null else onReceive } ?: return
        callback(Datagram(payload.copyOf(), clock.markNow()))
    }
}

private class FakeMediaPath(
    private val scope: CoroutineScope,
    private val clock: TimeSource.WithComparableMarks,
    private val pictureInterval: Duration = 40.milliseconds,
    private val keyframeInterval: Int = 30,
    private val onDelivered: () -> Unit = {},
) : AutoCloseable {
    val namedPorts = listOf(5900, 5901, 5902)

    @Volatile
    var sendsMedia = true

    private val lock = Any()
    private val channels = HashMap<Int, FakeMediaChannel>()
    private var senderJob: Job? = null
    private var outbound: SRTPSession? = null
    private var inbound: SRTPSession? = null
    private var mediaSSRC: UInt = 0x0BAD_0000u
    private var sequence: UShort = 100u
    private var timestamp: UInt = 9000u
    private var picturesSent = 0
    private var keyframeWanted = true
    private val sentPictures = ArrayList<Pair<UInt, Boolean>>()
    private val acks = ArrayList<UInt>()
    private var keyframeRequestCount = 0
    private var streams = 0

    val sent: List<Pair<UInt, Boolean>> get() = synchronized(lock) { sentPictures.toList() }
    val acknowledgements: List<UInt> get() = synchronized(lock) { acks.toList() }
    val streamCount: Int get() = synchronized(lock) { streams }

    val transport: TransportProvider = object : TransportProvider {
        override val isTunnelled = false
        override val supportsDatagrams = true

        override fun openDatagramChannel(options: DatagramOptions): DatagramChannel {
            val remote = options.remotePort.toInt()
            val channel = FakeMediaChannel(options.localPort ?: options.remotePort, clock) { payload ->
                if (remote == namedPorts[1]) readViewer(payload)
            }
            synchronized(lock) { channels[remote] = channel }
            return channel
        }
    }

    fun start(keys: List<MediaLegKeys>) {
        stopMedia()
        val leg = keys.first()
        synchronized(lock) {
            outbound = SRTPSession(SRTPSession.Direction.OUTBOUND, leg.serverToViewer.bytes)
            inbound = SRTPSession(SRTPSession.Direction.INBOUND, leg.viewerToServer.bytes)
            mediaSSRC += 1u
            keyframeWanted = true
            streams += 1
        }
        if (!sendsMedia) return
        val job = scope.launch {
            while (isActive) {
                sendPicture()
                delay(pictureInterval)
            }
        }
        synchronized(lock) { senderJob = job }
    }

    fun stopMedia() {
        val job = synchronized(lock) { senderJob.also { senderJob = null } }
        job?.cancel()
    }

    private fun readViewer(datagram: ByteArray) {
        synchronized(lock) {
            val clear = runCatching { inbound?.unprotectRTCP(datagram) }.getOrNull() ?: return
            var offset = 0
            while (offset + 8 <= clear.size) {
                val format = clear[offset].toInt() and 0x1f
                val type = clear[offset + 1].toInt() and 0xff
                val length = ((((clear[offset + 2].toInt() and 0xff) shl 8) or (clear[offset + 3].toInt() and 0xff)) + 1) * 4
                val end = minOf(clear.size, offset + length)
                val packet = clear.copyOfRange(offset, end)
                when {
                    type == 204 && packet.size >= 16 && !packet.copyOfRange(8, 12).contentEquals("RCTL".toByteArray()) -> {
                        acks += u32(packet, packet.size - 4)
                    }
                    type == 206 && format == 1 -> {
                        keyframeRequestCount += 1
                        keyframeWanted = true
                    }
                    type == 206 && format == 2 -> keyframeWanted = true
                }
                offset += length
            }
        }
    }

    private fun sendPicture() {
        val (channel, packets) = synchronized(lock) {
            val channel = channels[namedPorts[1]] ?: return
            if (channel.isClosed) return
            val session = outbound ?: return
            val keyframe = keyframeWanted || picturesSent % keyframeInterval == 0
            keyframeWanted = false
            picturesSent += 1
            timestamp += 1500u
            sentPictures += timestamp to keyframe
            channel to picture(session, keyframe)
        }
        for (packet in packets) channel.arrive(packet)
        onDelivered()
    }

    private fun picture(session: SRTPSession, keyframe: Boolean, fragments: Int = 3): List<ByteArray> {
        val payloads = ArrayList<ByteArray>()
        if (keyframe) {
            val parameters = ByteArrayOutputStream()
            parameters.write(48 shl 1)
            parameters.write(0x01)
            for (unit in listOf(ScriptedMediaPath.nal(32), ScriptedMediaPath.nal(33), ScriptedMediaPath.nal(34))) {
                parameters.write(0)
                parameters.write(unit.size)
                parameters.write(unit)
            }
            payloads += parameters.toByteArray()
        }
        val type = if (keyframe) 19 else 1
        for (index in 0 until fragments) {
            var header = type
            if (index == 0) header = header or 0x80
            if (index == fragments - 1) header = header or 0x40
            payloads += byteArrayOf((49 shl 1).toByte(), 0x01, header.toByte()) + ByteArray(200) { index.toByte() }
        }
        return payloads.mapIndexed { index, payload ->
            val packet = ByteArrayOutputStream()
            packet.write(0x90)
            packet.write((if (index == payloads.lastIndex) 0x80 else 0) or MediaVideoCodec.HEVC.payloadType.toInt())
            packet.write(sequence.toInt() shr 8)
            packet.write(sequence.toInt() and 0xff)
            writeU32(packet, timestamp)
            writeU32(packet, mediaSSRC)
            val profile = 0x9301 or 0x0010
            for (byte in intArrayOf(profile shr 8, profile and 0xff, 0, 1, payloads.size shr 8, payloads.size and 0xff, 0, 1)) {
                packet.write(byte)
            }
            packet.write(payload)
            sequence++
            session.protect(packet.toByteArray())
        }
    }

    override fun close() {
        stopMedia()
        val open = synchronized(lock) { channels.values.toList().also { channels.clear() } }
        for (channel in open) channel.close()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private class Harness(
    private val testScope: TestScope,
    macOptions: Options = Options(),
    script: (HighPerformanceScript) -> HighPerformanceScript = { it },
    password: String = "s3cret",
    pointWidth: Int = 320,
    pointHeight: Int = 200,
    scale: Int = 1,
    timing: HighPerformanceSession.Timing = quick,
    sendsMedia: Boolean = true,
) {
    val dispatcher = StandardTestDispatcher(testScope.testScheduler)
    val clock = testScope.testTimeSource
    private val mediaScope = CoroutineScope(SupervisorJob() + dispatcher)
    private val sessionRef = AtomicReference<HighPerformanceSession?>()
    val media = FakeMediaPath(mediaScope, clock, onDelivered = { sessionRef.get()?.awaitMediaIdle() }).also {
        it.sendsMedia = sendsMedia
    }
    val transport = ScriptedMacTransport(
        macOptions.copy(highPerformance = script(macOptions.highPerformance.copy(ports = media.namedPorts))),
        dispatcher = dispatcher,
    )
    val notes: MutableList<String> = Collections.synchronizedList(ArrayList())
    val pictures: MutableList<HighPerformanceSession.Picture> = Collections.synchronizedList(ArrayList())

    val mac: ScriptedMac get() = transport.latest

    val session: HighPerformanceSession = HighPerformanceSession(
        endpoint = Endpoint("127.0.0.1", 5900u),
        username = "tester",
        password = password,
        options = HighPerformanceSession.Options(
            pointWidth = pointWidth,
            pointHeight = pointHeight,
            scale = scale,
            timing = timing,
        ),
        connector = HighPerformanceSession.Connector {
            val stream = transport.openStream()
            transport.latest.onMediaStreamStarted = media::start
            HighPerformanceSession.Connected(stream, media.transport)
        },
        dispatcher = dispatcher,
        diagnostics = { notes += it },
        clock = clock,
        mediaTiming = MediaStreamReceiver.Timing(startupHold = Duration.ZERO, reorderHold = Duration.ZERO),
        runMediaTimers = false,
    ) { picture ->
        pictures += picture
        sessionRef.get()?.acknowledge(picture.ssrc, picture.rtpTimestamp)
    }

    init {
        sessionRef.set(session)
        session.start()
    }

    fun advanceUntil(
        what: String,
        timeout: Duration = 30.seconds,
        step: Duration = 10.milliseconds,
        condition: () -> Boolean,
    ) {
        var elapsed = Duration.ZERO
        while (true) {
            testScope.runCurrent()
            session.awaitMediaIdle()
            testScope.runCurrent()
            if (condition()) return
            if (elapsed >= timeout) fail("timed out waiting for $what (state=${session.state.value}, notes=${notes.toList()})")
            testScope.advanceTimeBy(step)
            elapsed += step
        }
    }

    fun advance(duration: Duration, step: Duration = 10.milliseconds) {
        var remaining = duration
        while (remaining > Duration.ZERO) {
            val chunk = minOf(remaining, step)
            testScope.advanceTimeBy(chunk)
            testScope.runCurrent()
            session.awaitMediaIdle()
            testScope.runCurrent()
            remaining -= chunk
        }
    }

    fun streaming(width: Int = 320, height: Int = 200, timeout: Duration = 30.seconds) {
        advanceUntil("Streaming($width, $height)", timeout) {
            session.state.value == State.Streaming(width, height)
        }
    }

    fun ended(timeout: Duration = 30.seconds): State.Ended {
        advanceUntil("Ended", timeout) { session.state.value is State.Ended }
        return session.state.value as State.Ended
    }

    suspend fun shutDown() {
        session.close()
        val closed = testScope.async { session.awaitClosed() }
        advanceUntil("session closed") { closed.isCompleted }
        closed.await()
        transport.shutDown()
        media.close()
        mediaScope.cancel()
        val snapshot = synchronized(notes) { notes.toList() }
        for (secret in listOf("s3cret", "tester", "Ada")) {
            assertTrue(snapshot.none { secret in it }, "diagnostic note leaked $secret: $snapshot")
        }
    }
}

private fun withSession(
    macOptions: Options = Options(),
    script: (HighPerformanceScript) -> HighPerformanceScript = { it },
    password: String = "s3cret",
    pointWidth: Int = 320,
    pointHeight: Int = 200,
    scale: Int = 1,
    timing: HighPerformanceSession.Timing = quick,
    sendsMedia: Boolean = true,
    body: suspend Harness.() -> Unit,
) = runTest {
    val harness = Harness(
        testScope = this,
        macOptions = macOptions,
        script = script,
        password = password,
        pointWidth = pointWidth,
        pointHeight = pointHeight,
        scale = scale,
        timing = timing,
        sendsMedia = sendsMedia,
    )
    try {
        harness.body()
    } finally {
        harness.shutDown()
    }
}

class HighPerformanceSessionTest {
    @Test
    fun theLogDoesNotNameThePersonAtTheMac() = withSession(
        macOptions = Options(consoleUser = "Ada", consoleAnswers = listOf(true)),
    ) {
        advanceUntil("SomeoneElseSignedIn") { session.state.value == State.SomeoneElseSignedIn("Ada") }
        assertTrue(notes.any { "someone else is at the console" in it })
    }

    @Test
    fun aSessionGoesFromTheLoginOverTcpToAcknowledgedPictures() = runBlocking {
        val media = ScriptedMediaPath()
        val server = ScriptedMacServer(
            options = Options(
                securityTypes = listOf(30, 33, 35, 36),
                consoleUser = "Ada",
                highPerformance = HighPerformanceScript(ports = media.namedPorts),
            ),
            onNewMac = { mac -> mac.onMediaStreamStarted = media::start },
        )
        val acknowledged = Collections.synchronizedSet(HashSet<UInt>())
        val keyframeDeferred = CompletableDeferred<HighPerformanceSession.Picture>()
        val sessionRef = AtomicReference<HighPerformanceSession?>()
        val session = HighPerformanceSession(
            endpoint = Endpoint("127.0.0.1", server.port.toUShort()),
            username = "tester",
            password = "s3cret",
            options = HighPerformanceSession.Options(pointWidth = 320, pointHeight = 200, scale = 1),
            connector = HighPerformanceSession.Connector { endpoint ->
                val stream = TcpByteStream.connect(endpoint)
                HighPerformanceSession.Connected(stream, media.transport)
            },
        ) { picture ->
            acknowledged += picture.rtpTimestamp
            sessionRef.get()?.acknowledge(picture.ssrc, picture.rtpTimestamp)
            if (picture.isKeyframe) keyframeDeferred.complete(picture)
        }
        sessionRef.set(session)
        try {
            session.start()
            val prompt = withTimeout(60.seconds) { session.state.first { it is State.SomeoneElseSignedIn } }
            assertEquals(State.SomeoneElseSignedIn("Ada"), prompt)
            session.chooseOwnSession()

            val streaming = withTimeout(20.seconds) { session.state.first { it == State.Streaming(320, 200) } }
            assertEquals(State.Streaming(320, 200), streaming)

            val keyframe = withTimeout(5.seconds) { keyframeDeferred.await() }
            assertTrue(media.awaitAcknowledgement(10.seconds) { it in acknowledged })

            assertContentEquals(byteArrayOf(0, 0, 0, 1), keyframe.annexB.copyOf(4))
            assertEquals(listOf(32, 33, 34, 19), keyframe.unit.nalUnits.map { (it[0].toInt() shr 1) and 0x3f })
            assertEquals(320 to 200, keyframe.width to keyframe.height)

            val mac = server.transport.latest
            mac.record { r ->
                assertEquals(listOf("tester" to true), r.srpLogins)
                assertEquals(listOf("tester" to "s3cret"), r.sessionLogins)
                assertTrue(r.isEncrypted)
                assertTrue(Received.SetPixelFormat in r.messages)
                assertTrue(Received.AutoUpdate(1_000_000u, 1, 1) in r.messages)
                assertEquals(
                    2,
                    r.messages.count { it == Received.Encodings(Encoding.highPerformance.map { e -> e.rawValue }) },
                )
            }
            assertEquals(listOf(listOf(smallMode)), mac.configurations)
            assertEquals(1, mac.offerCount)
        } finally {
            session.close()
            session.awaitClosed()
            server.close()
            media.close()
        }
    }

    @Test
    fun theSessionsDisplayIsNegotiatedAndShown() = withSession {
        streaming(320, 200)
        assertEquals(listOf(listOf(smallMode)), mac.configurations)
        assertEquals(1, mac.offerCount)
        assertEquals(State.Streaming(320, 200), session.state.value)
    }

    @Test
    fun updatesAreArmedForOnePixelEverySecond() = withSession {
        streaming(320, 200)
        assertTrue(mac.record { r -> Received.AutoUpdate(1_000_000u, 1, 1) in r.messages })
    }

    @Test
    fun everyOfferCarriesNewKeys() = withSession {
        streaming(320, 200)
        session.requestDisplaySize(400, 240, 1)
        streaming(400, 240)
        val offers = mac.record { r -> r.messages.filterIsInstance<Received.MediaOffer>() }
        assertEquals(2, offers.size)
        assertNotEquals(offers[0].videoKeys, offers[1].videoKeys)
    }

    @Test
    fun picturesAreAcknowledgedToTheMac() = withSession {
        streaming(320, 200)
        advanceUntil("acknowledgement") { media.acknowledgements.isNotEmpty() }
        val sentTimestamps = media.sent.map { it.first }.toSet()
        assertTrue(media.acknowledgements.all { it in sentTimestamps })
    }

    @Test
    fun aStalledStreamIsStartedAgainOnceBeforeTheSessionEnds() = withSession(
        timing = quick.copy(mediaSilenceLimit = 700.milliseconds, healthCheckInterval = 100.milliseconds),
    ) {
        streaming(320, 200)
        media.sendsMedia = false
        media.stopMedia()
        advanceUntil("restart attempted") { media.streamCount == 2 }
        assertEquals(PicturePause.RESTART, session.picturePause.value)
        val end = ended()
        assertEquals(EndReason.PicturesStopped, end.reason)
        assertTrue(end.connectionLost)
        assertEquals(2, media.streamCount)
    }

    @Test
    fun aPausedStreamGetsNoOfferUntilItResumes() = withSession(
        timing = quick.copy(mediaSilenceLimit = 700.milliseconds, healthCheckInterval = 100.milliseconds),
    ) {
        streaming(320, 200)
        val offersBefore = mac.offerCount
        session.pauseMedia()
        media.stopMedia()
        advance(1500.milliseconds)
        assertEquals(State.Streaming(320, 200), session.state.value)
        assertEquals(offersBefore, mac.offerCount)

        session.resumeMedia()
        advanceUntil("resumed offer") { mac.offerCount == offersBefore + 1 }
        streaming(320, 200)
    }

    @Test
    fun portsNamedBeforeTheLayoutWorkToo() = withSession(
        script = { it.copy(portsBeforeLayout = true) },
    ) {
        streaming(320, 200)
        assertEquals(1, mac.offerCount)
    }

    @Test
    fun aRepeatedPortMessageBringsNoUnaskedOffer() = withSession(
        script = { it.copy(repeatedPortMessages = 3) },
    ) {
        streaming(320, 200)
        advance(300.milliseconds)
        assertEquals(1, mac.offerCount)
    }

    @Test
    fun anUnansweredFirstConfigurationFallsBackToTheOpeningDisplay() = withSession(
        timing = quick.copy(firstDisplayConfigurationTimeout = 600.milliseconds),
        script = { it.copy(unansweredConfigurations = setOf(0)) },
    ) {
        streaming(3840, 2160)
        assertEquals(listOf(listOf(smallMode), listOf(VirtualDisplayMode.opening)), mac.configurations)
    }

    @Test
    fun unusablePortsFailTheAttempt() {
        for (badPorts in listOf(listOf(5900, 5900, 5902), listOf(0, 5901, 5902), listOf(5900, 80, 5902))) {
            withSession(script = { it.copy(ports = badPorts) }) {
                assertIs<EndReason.UnusablePorts>(ended().reason)
            }
        }
    }

    @Test
    fun anotherAppsDisplayChangesNeitherThePictureSizeNorWhereClicksLand() {
        for (otherIsFirst in listOf(false, true)) {
            withSession {
                streaming(320, 200)
                mac.addOtherDisplay(mode(640, 480), first = otherIsFirst)
                advanceUntil("re-offered") { mac.offerCount == 2 }
                streaming(320, 200)
                advance(200.milliseconds)
                session.movePointer(10, 20)
                advanceUntil("pointer arrived") { mac.record { r -> r.messages.any { it is Received.Pointer } } }
                val pointer = mac.record { r -> r.messages.filterIsInstance<Received.Pointer>().last() }
                assertEquals(if (otherIsFirst) 650 else 10, pointer.x)
                assertEquals(20, pointer.y)
            }
        }
    }

    @Test
    fun aPointerOnAnotherAppsDisplayIsNotShown() = withSession {
        streaming(320, 200)
        mac.addOtherDisplay(mode(640, 480), first = false)
        advance(100.milliseconds)
        mac.sendCursorPosition(400, 50)
        advanceUntil("remote move") { session.cursor.value.remoteMoves > 0uL }
        assertNull(session.cursor.value.position)
    }

    @Test
    fun aResizeWithAnotherAppsDisplayKeepsToTheSessionsOwn() {
        for (renewsIDs in listOf(false, true)) {
            for (otherIsFirst in listOf(false, true)) {
                withSession(script = { it.copy(renewsDisplayIDs = renewsIDs) }) {
                    streaming(320, 200)
                    mac.addOtherDisplay(mode(640, 480), first = otherIsFirst)
                    advanceUntil("re-offered") { mac.offerCount == 2 }
                    streaming(320, 200)
                    session.requestDisplaySize(400, 240, 1)
                    streaming(400, 240)
                }
            }
        }
    }

    @Test
    fun aResizeJustBeforeAnotherAppsDisplayAppearsEndsAtTheNewSize() = withSession(
        script = { it.copy(layoutDelay = 300.milliseconds) },
    ) {
        streaming(320, 200)
        mac.addOtherDisplay(mode(640, 480), first = true)
        session.requestDisplaySize(400, 240, 1)
        streaming(400, 240)
    }

    @Test
    fun aResizeIsNoticedWhenItsLayoutComesAfterTheAnswer() = withSession(
        script = { it.copy(answerDelay = 300.milliseconds, unansweredConfigurations = setOf(1)) },
    ) {
        streaming(320, 200)
        mac.addOtherDisplay(mode(640, 480), first = false)
        advanceUntil("second offer out") { mac.offerCount == 2 }
        mac.sendPorts()
        advance(350.milliseconds)
        mac.media { it.screens = listOf(mode(400, 240)) }
        mac.sendLayout(mac.options.highPerformance.layoutFlags)
        streaming(400, 240)
        assertEquals(3, mac.offerCount)
    }

    @Test
    fun aResizeIsNoticedAfterPortsNamedAgain() = withSession(
        script = { it.copy(answerDelay = 300.milliseconds, unansweredConfigurations = setOf(1)) },
    ) {
        streaming(320, 200)
        mac.addOtherDisplay(mode(640, 480), first = false)
        advanceUntil("second offer out") { mac.offerCount == 2 }
        mac.sendPorts()
        mac.sendPorts()
        advance(350.milliseconds)
        mac.media { it.screens = listOf(mode(400, 240)) }
        mac.sendLayout(mac.options.highPerformance.layoutFlags)
        streaming(400, 240)
        assertEquals(3, mac.offerCount)
    }

    @Test
    fun aLayoutWithOnlyAnotherAppsDisplayDoesNotReplaceTheSessionsOwn() = withSession(
        script = { it.copy(answerDelay = 300.milliseconds) },
    ) {
        streaming(320, 200)
        mac.sendPorts()
        advanceUntil("second offer out") { mac.offerCount == 2 }
        mac.sendPorts()
        advance(350.milliseconds)
        mac.media {
            it.screens = emptyList()
            it.otherDisplay = mode(640, 480)
        }
        mac.sendLayout(mac.options.highPerformance.layoutFlags)
        advance(200.milliseconds)
        assertEquals(2, mac.offerCount)
    }

    @Test
    fun aResizeWhileAChangeIsOutstandingEndsAtTheNewestSize() = withSession(
        script = { it.copy(layoutDelay = 200.milliseconds) },
    ) {
        streaming(320, 200)
        session.requestDisplaySize(400, 240, 1)
        advance(50.milliseconds)
        session.requestDisplaySize(500, 300, 1)
        streaming(500, 300)
        assertEquals(listOf(mode(500, 300)), mac.configurations.last())
    }

    @Test
    fun aChangeTheMacNeverAnswersTimesOutAndLaterResizesStillWork() = withSession(
        timing = quick.copy(displayChangeTimeout = 600.milliseconds),
        script = { it.copy(unansweredConfigurations = setOf(1)) },
    ) {
        streaming(320, 200)
        session.requestDisplaySize(400, 240, 1)
        advanceUntil("resize pause shown") { session.picturePause.value == PicturePause.RESIZE }
        advanceUntil("resize pause cleared") { session.picturePause.value == null }
        session.requestDisplaySize(500, 300, 1)
        streaming(500, 300)
    }

    @Test
    fun aRefusedFirstOfferFailsTheAttempt() {
        withSession(script = { it.copy(refusedOffers = mapOf(0 to (1u to 1u))) }) {
            assertEquals(EndReason.HeldByAnotherViewer, ended().reason)
        }
        withSession(script = { it.copy(refusedOffers = mapOf(0 to (2u to 0u))) }) {
            assertEquals(EndReason.MacPortsTaken, ended().reason)
            assertTrue(notes.any { "NoConfiguration" in it })
        }
        withSession(script = { it.copy(refusedOffers = mapOf(0 to (7u to 3u))) }) {
            assertIs<EndReason.MediaRefused>(ended().reason)
        }
    }

    @Test
    fun aUserSessionChangeBringsTheSessionDisplayBack() = withSession(
        script = { it.copy(layoutDelay = 150.milliseconds) },
    ) {
        streaming(320, 200)
        mac.sendStatus(MiscStatus.userSessionChanged.rawValue.toInt())
        advanceUntil("reasserted config") { mac.configurations.size == 2 }
        advanceUntil("restarted offer") { mac.offerCount == 2 }
        streaming(320, 200)
    }

    @Test
    fun aLayoutThatIsNotTheSessionsIsReassertedOnlyOnce() = withSession(
        script = { it.copy(physicalFromConfiguration = 1) },
    ) {
        streaming(320, 200)
        session.requestDisplaySize(400, 240, 1)
        advance(800.milliseconds)
        assertEquals(3, mac.configurations.size)
    }

    @Test
    fun inputIsHeldUntilTheMacWillTakeItThenArrivesInOrder() = withSession(
        timing = quick.copy(inputSettlingTime = 700.milliseconds),
    ) {
        streaming(320, 200)
        val sentAt = clock.markNow()
        session.key(0x61, down = true)
        session.key(0x61, down = false)
        advance(200.milliseconds)
        assertTrue(mac.record { r -> r.messages.none { it is Received.Key } })

        advanceUntil("held keys delivered") { mac.record { r -> r.messages.count { it is Received.Key } == 2 } }
        assertTrue(sentAt.elapsedNow() >= 400.milliseconds)
        assertEquals(
            listOf(Received.Key(0x61u, true), Received.Key(0x61u, false)),
            mac.record { r -> r.messages.filterIsInstance<Received.Key>() },
        )
    }

    @Test
    fun inputFromBeforeTheLoginArrivesOnceTheMacTakesInput() = withSession(
        timing = quick.copy(inputSettlingTime = 300.milliseconds),
    ) {
        session.key(0x62, down = true)
        session.key(0x62, down = false)
        streaming(320, 200)
        advanceUntil("pre-login keys delivered") { mac.record { r -> r.messages.count { it is Received.Key } == 2 } }
        assertEquals(
            listOf(Received.Key(0x62u, true), Received.Key(0x62u, false)),
            mac.record { r -> r.messages.filterIsInstance<Received.Key>() },
        )
    }

    @Test
    fun anEndedSessionStaysEnded() = withSession {
        streaming(320, 200)
        session.close()
        assertEquals(EndReason.Disconnected, ended().reason)
        advance(300.milliseconds)
        assertEquals(State.Ended(EndReason.Disconnected, canRetry = true), session.state.value)
    }

    @Test
    fun inputIsHeldAroundADisplayChange() = withSession(
        timing = quick.copy(displayChangeInputHold = 400.milliseconds),
        script = { it.copy(layoutDelay = 300.milliseconds) },
    ) {
        streaming(320, 200)
        advance(150.milliseconds)
        val requestedAt = clock.markNow()
        session.requestDisplaySize(400, 240, 1)
        advance(50.milliseconds)
        session.key(0x63, down = true)
        advance(200.milliseconds)
        assertTrue(mac.record { r -> r.messages.none { it is Received.Key } })

        advanceUntil("key after display change") { mac.record { r -> r.messages.any { it == Received.Key(0x63u, true) } } }
        assertTrue(requestedAt.elapsedNow() >= 600.milliseconds)
    }

    @Test
    fun teardownLetsGoOfHeldInputAndClosesBeforeReturning() = runTest {
        val harness = Harness(this)
        try {
            harness.streaming(320, 200)
            harness.advance(200.milliseconds)
            harness.session.key(0x61, down = true)
            harness.session.pressPointer(HighPerformanceSession.PointerButton.Primary, 10, 20)
            harness.advanceUntil("held input sent") {
                harness.mac.record { r ->
                    r.messages.contains(Received.Key(0x61u, true)) && r.messages.contains(Received.Pointer(1, 10, 20))
                }
            }
        } finally {
            harness.shutDown()
        }
        harness.mac.record { r ->
            assertTrue(r.viewerClosed)
            assertTrue(r.messages.contains(Received.Key(0x61u, false)))
            assertTrue(r.messages.contains(Received.Pointer(0, 10, 20)))
        }
    }

    @Test
    fun aSessionEndedByAProtocolViolationStillLetsGoOfHeldKeys() = withSession {
        streaming(320, 200)
        advance(200.milliseconds)
        session.key(0x61, down = true)
        advanceUntil("key down sent") { mac.record { r -> r.messages.contains(Received.Key(0x61u, true)) } }
        mac.send(ScriptedMac.update(listOf(ScriptedMac.RectangleSpec(0, 0, 0, 0, Encoding.appleRekey.rawValue, ByteArray(36)))))
        assertIs<EndReason.Unexpected>(ended().reason)
        advanceUntil("key released") { mac.record { r -> r.messages.contains(Received.Key(0x61u, false)) } }
    }

    @Test
    fun mediaThatNeverArrivesIsReportedAsBlockedSoon() = withSession(
        timing = quick.copy(mediaArrivalLimit = 1.seconds, healthCheckInterval = 100.milliseconds),
        sendsMedia = false,
    ) {
        val startedAt = clock.markNow()
        assertEquals(EndReason.PicturesBlocked, ended().reason)
        assertTrue(startedAt.elapsedNow() < 8.seconds)
    }

    @Test
    fun aRestingPointerIsNudgedForItsCursorShape() = withSession(
        timing = quick.copy(pointerNudgeDelay = 150.milliseconds),
    ) {
        streaming(320, 200)
        advance(300.milliseconds)
        session.movePointer(100, 100)
        advance(300.milliseconds)
        mac.record { r ->
            val moves = r.messages.filterIsInstance<Received.Pointer>()
            assertEquals(3, moves.size)
            assertEquals(100 to 100, moves[0].x to moves[0].y)
            assertTrue(moves[1].x != 100 || moves[1].y != 100)
            assertEquals(100 to 100, moves[2].x to moves[2].y)
        }
    }

    @Test
    fun onlyTheRepeatsOfAHeldKeyRepeatIt() = withSession {
        streaming(320, 200)
        advance(200.milliseconds)
        session.key(0x61, down = true)
        advance(500.milliseconds)
        session.key(0x61, down = true)
        session.key(0x61, down = true, isRepeat = true)
        session.key(0xffe1, down = true)
        session.key(0xffe1, down = true, isRepeat = true)
        session.key(0x61, down = false)
        session.key(0x61, down = true, isRepeat = true)
        advanceUntil("keys recorded") { mac.record { r -> r.messages.count { it is Received.Key } == 4 } }
        assertEquals(
            listOf(
                Received.Key(0x61u, true),
                Received.Key(0x61u, true),
                Received.Key(0xffe1u, true),
                Received.Key(0x61u, false),
            ),
            mac.record { r -> r.messages.filterIsInstance<Received.Key>() },
        )
    }

    @Test
    fun inputIsSealedWhereTheMacTakesIt() = withSession(
        macOptions = Options(takesEncryptedInput = true),
    ) {
        streaming(320, 200)
        advance(200.milliseconds)
        session.key(0x61, down = true)
        session.movePointer(10, 20)
        advanceUntil("sealed input recorded") { mac.record { r -> r.sealedInput.size == 2 } }
        assertEquals(
            listOf(Received.Key(0x61u, true), Received.Pointer(0, 10, 20)),
            mac.record { r -> r.sealedInput.map { it.event } },
        )
    }

    @Test
    fun aWrongPasswordEndsWithTheCredentialsRejected() = withSession(password = "wrong") {
        val end = ended()
        assertEquals(EndReason.BadCredentials, end.reason)
        assertTrue(end.credentialsRejected)
        assertTrue(!end.canRetry)
    }

    @Test
    fun theLayoutFlagsDecideWhetherTheStreamIsOffered() = withSession(
        script = { it.copy(layoutFlags = DisplayLayout.Flags.onConsole) },
    ) {
        advanceUntil("first configuration") { mac.configurations.size == 1 }
        advance(600.milliseconds)
        assertEquals(0, mac.offerCount)
    }

    @Test
    fun aComputerThatCannotDoItIsNamed() {
        withSession(macOptions = Options(version = "RFB 003.008\n")) {
            assertEquals(EndReason.NotAMac, ended().reason)
        }
        withSession(macOptions = Options(virtualDisplays = 0)) {
            assertEquals(EndReason.NoHighPerformance, ended().reason)
        }
        withSession(macOptions = Options(refusal = "Too many viewers")) {
            assertEquals(EndReason.RefusedByMac("Too many viewers"), ended().reason)
        }
        withSession(macOptions = Options(answersInPlainForm = true)) {
            assertIs<EndReason.UnsupportedServer>(ended().reason)
        }
    }

    @Test
    fun heavyLossIsNamedWithItsShare() {
        assertEquals(EndReason.HeavyLoss(29), lossReason(0.286))
    }
}
