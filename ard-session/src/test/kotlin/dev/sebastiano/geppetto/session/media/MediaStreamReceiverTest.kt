// Copyright © 2026 Turing Software, LLC
// SPDX-License-Identifier: Apache-2.0
// Ported from Marionette Packages/AppleScreenSharing/Tests/AppleScreenSharingTests/MediaStreamReceiverTests.swift
// and TestSupport.swift (upstream 854290c).
// Changed: rewritten with TestTimeSource, explicit release/report pumping, and CountDownLatch
// synchronization instead of real-time waits.
package dev.sebastiano.geppetto.session.media

import dev.sebastiano.geppetto.ard.media.AccessUnit
import dev.sebastiano.geppetto.ard.media.MediaKey
import dev.sebastiano.geppetto.ard.media.MediaLegKeys
import dev.sebastiano.geppetto.ard.media.MediaOffer
import dev.sebastiano.geppetto.ard.media.MediaVideoCodec
import dev.sebastiano.geppetto.ard.srtp.SRTPSession
import dev.sebastiano.geppetto.session.transport.Datagram
import dev.sebastiano.geppetto.session.transport.DatagramChannel
import dev.sebastiano.geppetto.session.transport.DatagramOptions
import dev.sebastiano.geppetto.session.transport.TransportException
import dev.sebastiano.geppetto.session.transport.TransportProvider
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import kotlin.time.TimeSource

private class FakeChannel(
    override val localPort: UShort,
    private val clock: TimeSource.WithComparableMarks,
) : DatagramChannel {
    private val lock = Any()
    private var onReceive: ((Datagram) -> Unit)? = null
    private var closed = false
    private val sentPackets = ArrayList<Pair<ByteArray, ComparableTimeMark>>()

    val sent: List<ByteArray> get() = synchronized(lock) { sentPackets.map { it.first } }

    val sentWithTimes: List<Pair<ByteArray, ComparableTimeMark>> get() = synchronized(lock) { sentPackets.toList() }

    override fun start(onReceive: (Datagram) -> Unit, onClose: (TransportException?) -> Unit) {
        synchronized(lock) {
            this.onReceive = onReceive
        }
    }

    override fun send(payload: ByteArray) {
        synchronized(lock) {
            if (!closed) sentPackets += payload.copyOf() to clock.markNow()
        }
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

private class FakeTransport(private val clock: TimeSource.WithComparableMarks) : TransportProvider {
    override val isTunnelled = false
    override val supportsDatagrams = true
    private val channels = HashMap<Int, FakeChannel>()

    override fun openDatagramChannel(options: DatagramOptions): DatagramChannel {
        val channel = FakeChannel(options.localPort ?: options.remotePort, clock)
        channels[options.remotePort.toInt()] = channel
        return channel
    }

    fun channel(port: Int): FakeChannel = channels.getValue(port)
}

private fun key(seed: Int): MediaKey = MediaKey(ByteArray(MediaKey.LENGTH) { (seed + it).toByte() })

private fun nal(type: Int, size: Int = 6): ByteArray =
    byteArrayOf((type shl 1).toByte(), 0x01) + ByteArray(size) { type.toByte() }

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

private fun u16(bytes: ByteArray, offset: Int): Int =
    ((bytes[offset].toInt() and 0xff) shl 8) or (bytes[offset + 1].toInt() and 0xff)

private class EventLog {
    private val lock = Any()
    val entries = ArrayList<String>()
    val units = ArrayList<AccessUnit>()
    val audio = ArrayList<UInt>()
    val receiver = AtomicReference<MediaStreamReceiver?>()
    val onPictureHook = AtomicReference<(() -> Unit)?>()
    val onPictureRecorded = AtomicReference<(() -> Unit)?>()

    fun addEntry(entry: String) = synchronized(lock) { entries += entry }

    fun addPicture(entry: String, unit: AccessUnit) = synchronized(lock) {
        entries += entry
        units += unit
    }

    fun addAudio(timestamp: UInt) = synchronized(lock) { audio += timestamp }

    fun snapshotEntries(): List<String> = synchronized(lock) { entries.toList() }

    fun snapshotAudio(): List<UInt> = synchronized(lock) { audio.toList() }
}

private class FakeMac(
    timing: MediaStreamReceiver.Timing = quick,
    decodes: Boolean = true,
    acknowledgesOnAssembly: Boolean = false,
    val clock: TestTimeSource = TestTimeSource(),
) {
    val log = EventLog()
    private val transport = FakeTransport(clock)
    val initialOffer = MediaOffer(
        sessionID = UUID.fromString("00112233-4455-6677-8899-AABBCCDDEEFF"),
        flags = MediaOffer.Flags.OMIT_CURSOR,
        audioSSRC = AUDIO_VIEWER_SSRC,
        audioKeys = MediaLegKeys(viewerToServer = key(1), serverToViewer = key(60)),
        videos = listOf(
            MediaOffer.Video(
                ssrc = VIEWER_SSRC,
                keys = MediaLegKeys(viewerToServer = key(120), serverToViewer = key(180)),
                width = 1280u,
                height = 800u,
                codec = MediaVideoCodec.HEVC,
                tilesPerFrame = 1,
            ),
        ),
    )

    val receiver = MediaStreamReceiver(
        transport = transport,
        ports = MediaStreamReceiver.Ports(audio = AUDIO_PORT, video = listOf(VIDEO_PORT)),
        offer = initialOffer,
        timing = timing,
        acknowledgesOnAssembly = acknowledgesOnAssembly,
        timeSource = clock,
        runTimers = false,
    ) { event ->
        when (event) {
            is MediaStreamEvent.Picture -> {
                log.onPictureHook.get()?.invoke()
                val unit = event.unit
                val label = when {
                    unit.isKeyframe -> "keyframe ${unit.timestamp}"
                    unit.isRefresh -> "refresh ${unit.timestamp}"
                    else -> "picture ${unit.timestamp}"
                }
                log.addPicture(label, unit)
                log.onPictureRecorded.get()?.invoke()
                if (decodes) log.receiver.get()?.acknowledge(event.leg, unit.ssrc, unit.timestamp)
            }
            is MediaStreamEvent.PictureLoss -> log.addEntry("loss")
            is MediaStreamEvent.Failed -> log.addEntry("failed")
            is MediaStreamEvent.Audio -> log.addAudio(event.timestamp)
        }
    }

    val audioChannel: FakeChannel = transport.channel(AUDIO_PORT.toInt())
    val videoChannel: FakeChannel = transport.channel(VIDEO_PORT.toInt())

    private var outbound = SRTPSession(SRTPSession.Direction.OUTBOUND, initialOffer.videos[0].keys.serverToViewer.bytes)
    private var inbound = SRTPSession(SRTPSession.Direction.INBOUND, initialOffer.videos[0].keys.viewerToServer.bytes)
    private var reportsInbound = SRTPSession(SRTPSession.Direction.INBOUND, initialOffer.videos[0].keys.viewerToServer.bytes)
    private var audioOutbound = SRTPSession(SRTPSession.Direction.OUTBOUND, initialOffer.audioKeys.serverToViewer.bytes)
    var audioInbound = SRTPSession(SRTPSession.Direction.INBOUND, initialOffer.audioKeys.viewerToServer.bytes)
        private set

    var mediaSSRC: UInt = MEDIA_SSRC
    var sequence: UShort = 1000u
    var lastSequence: UShort = 999u
        private set
    private var frameSequence: Int = 1
    private var timestamp: UInt = 600u
    val currentTimestamp: UInt get() = timestamp

    private var audioSequence: UShort = 500u
    private var audioFrame: Int = 7000

    private val origin: ComparableTimeMark
    private var elapsed: Duration = Duration.ZERO
    private var nextReportAt: Duration = MediaStreamReceiver.REPORT_INTERVAL
    private var tick: Int = 0
    private var readRequests: Int = 0

    val events: List<String> get() = log.snapshotEntries()

    init {
        log.receiver.set(receiver)
        receiver.start()
        origin = clock.markNow()
    }

    fun takeUp(offer: MediaOffer, newSSRC: UInt) {
        val video = offer.videos[0]
        mediaSSRC = newSSRC
        outbound = SRTPSession(SRTPSession.Direction.OUTBOUND, video.keys.serverToViewer.bytes)
        inbound = SRTPSession(SRTPSession.Direction.INBOUND, video.keys.viewerToServer.bytes)
        reportsInbound = SRTPSession(SRTPSession.Direction.INBOUND, video.keys.viewerToServer.bytes)
        audioOutbound = SRTPSession(SRTPSession.Direction.OUTBOUND, offer.audioKeys.serverToViewer.bytes)
        audioInbound = SRTPSession(SRTPSession.Direction.INBOUND, offer.audioKeys.viewerToServer.bytes)
        readRequests = videoChannel.sentWithTimes.size
    }

    fun skipAhead(count: Int) {
        var remaining = count
        while (remaining > 0) {
            val step = minOf(remaining, 16_384)
            sequence = (sequence.toInt() + step).toUShort()
            remaining -= step
            if (remaining > 0) {
                val dummy = ByteArray(12)
                dummy[0] = 0x80.toByte()
                dummy[1] = MediaVideoCodec.HEVC.payloadType.toByte()
                dummy[2] = (sequence.toInt() shr 8).toByte()
                dummy[3] = sequence.toByte()
                dummy[8] = (mediaSSRC shr 24).toByte()
                dummy[9] = (mediaSSRC shr 16).toByte()
                dummy[10] = (mediaSSRC shr 8).toByte()
                dummy[11] = mediaSSRC.toByte()
                outbound.protect(dummy)
            }
        }
    }

    fun audioPacket(payloadType: Int = 101, sequence: UShort? = null): ByteArray {
        val seq = sequence ?: audioSequence.also { audioSequence++ }
        val ts = (audioFrame++).toUInt() * 480u
        val packet = ByteArrayOutputStream()
        packet.write(0x80)
        packet.write(payloadType)
        packet.write(seq.toInt() shr 8)
        packet.write(seq.toInt() and 0xff)
        writeU32(packet, ts)
        writeU32(packet, AUDIO_MEDIA_SSRC)
        packet.write(byteArrayOf(0x01, 0x02, 0x03, 0x04))
        return audioOutbound.protect(packet.toByteArray())
    }

    fun audioReports(): List<ByteArray> =
        audioChannel.sent.mapNotNull { runCatching { audioInbound.unprotectRTCP(it) }.getOrNull() }

    fun picture(
        keyframe: Boolean = false,
        refresh: Boolean = false,
        fragments: Int = 6,
        sender: SRTPSession = outbound,
    ): List<ByteArray> {
        timestamp += 400u
        val payloads = ArrayList<ByteArray>()
        if (keyframe) {
            val parameters = ByteArrayOutputStream()
            parameters.write(48 shl 1)
            parameters.write(0x01)
            for (unit in listOf(nal(32), nal(33), nal(34))) {
                parameters.write(0)
                parameters.write(unit.size)
                parameters.write(unit)
            }
            payloads += parameters.toByteArray()
        }
        val sliceType = if (keyframe) 19 else 1
        for (index in 0 until fragments) {
            var header = sliceType
            if (index == 0) header = header or 0x80
            if (index == fragments - 1) header = header or 0x40
            payloads += byteArrayOf((49 shl 1).toByte(), 0x01, header.toByte()) + ByteArray(200) { index.toByte() }
        }
        val frameSeq = frameSequence++
        val profile = 0x9301 or 0x0010 or (if (refresh) 0x0020 else 0)
        return payloads.mapIndexed { index, payload ->
            val seq = sequence++
            lastSequence = seq
            val packet = ByteArrayOutputStream()
            packet.write(0x90)
            packet.write((if (index == payloads.lastIndex) 0x80 else 0) or MediaVideoCodec.HEVC.payloadType.toInt())
            packet.write(seq.toInt() shr 8)
            packet.write(seq.toInt() and 0xff)
            writeU32(packet, timestamp)
            writeU32(packet, mediaSSRC)
            packet.write(profile shr 8)
            packet.write(profile and 0xff)
            packet.write(0)
            packet.write(1)
            packet.write(payloads.size shr 8)
            packet.write(payloads.size and 0xff)
            packet.write(frameSeq shr 8)
            packet.write(frameSeq and 0xff)
            packet.write(payload)
            sender.protect(packet.toByteArray())
        }
    }

    fun send(packets: List<ByteArray>) {
        for (packet in packets) videoChannel.arrive(packet)
    }

    fun sendSenderReport(ntpSeconds: UInt, ntpFraction: UInt) {
        val output = ByteArrayOutputStream()
        output.write(0x80)
        output.write(200)
        output.write(0)
        output.write(6)
        writeU32(output, mediaSSRC)
        writeU32(output, ntpSeconds)
        writeU32(output, ntpFraction)
        writeU32(output, timestamp)
        writeU32(output, 0u)
        writeU32(output, 0u)
        videoChannel.arrive(outbound.protectRTCP(output.toByteArray()))
    }

    fun settle() {
        receiver.waitUntilIdle()
    }

    fun advance(delta: Duration) {
        elapsed += delta
        val target = origin + elapsed
        while (true) {
            receiver.waitUntilIdle()
            val nextDeadline = receiver.nextReleaseDeadline()
            val reportMark = origin + nextReportAt
            val next = listOfNotNull(nextDeadline, reportMark).minOrNull()?.takeIf { it <= target } ?: break
            val step = (next - clock.markNow()).coerceAtLeast(Duration.ZERO)
            if (step > Duration.ZERO) clock += step
            if (nextDeadline != null && next == nextDeadline) {
                receiver.releaseDue()
            }
            if (next == reportMark) {
                tick += 1
                receiver.sendPeriodicReports(tick)
                receiver.waitUntilIdle()
                nextReportAt += MediaStreamReceiver.REPORT_INTERVAL
            }
        }
        val remaining = (target - clock.markNow()).coerceAtLeast(Duration.ZERO)
        if (remaining > Duration.ZERO) clock += remaining
        receiver.releaseDue()
    }

    fun timedRequests(): List<Pair<String, ComparableTimeMark>> {
        val all = videoChannel.sentWithTimes
        val fresh = if (readRequests < all.size) all.subList(readRequests, all.size) else emptyList()
        readRequests = all.size
        return fresh.mapNotNull { (bytes, at) ->
            describe(bytes, inbound)?.let { it to at }
        }
    }

    fun requests(): List<String> = timedRequests().map { it.first }

    fun receptionReports(): List<List<UInt>> {
        val blocks = ArrayList<List<UInt>>()
        for (datagram in videoChannel.sent) {
            val clear = runCatching { reportsInbound.unprotectRTCP(datagram) }.getOrNull() ?: continue
            if (clear.size < 32) continue
            val count = clear[0].toInt() and 0x1f
            val type = clear[1].toInt() and 0xff
            if (type != 201 || count < 1) continue
            val block = List(6) { index -> u32(clear, 8 + index * 4) }
            blocks += block
        }
        return blocks
    }

    private fun describe(protected: ByteArray, session: SRTPSession): String? {
        val clear = runCatching { session.unprotectRTCP(protected) }.getOrNull() ?: return "unreadable"
        if (clear.size < 8) return "short rtcp"
        val format = clear[0].toInt() and 0x1f
        val type = clear[1].toInt() and 0xff
        if (type == 201) return null
        if (type == 204) {
            if (clear.size >= 12 && clear.copyOfRange(8, 12).contentEquals("RCTL".toByteArray())) return null
            if (clear.size >= 16) return "ack ${u32(clear, 12)}"
        }
        if (type == 206 && format == 1) return "keyframe request"
        if (type == 206 && format == 2 && clear.size >= 16) return "refresh request ${u16(clear, 12)}x${u16(clear, 14)}"
        return "rtcp $type/$format"
    }

    companion object {
        val AUDIO_PORT: UShort = 5900u
        val VIDEO_PORT: UShort = 5901u
        const val AUDIO_VIEWER_SSRC: UInt = 0x1111_2222u
        const val AUDIO_MEDIA_SSRC: UInt = 0x5150_5150u
        const val VIEWER_SSRC: UInt = 0x3333_4444u
        const val MEDIA_SSRC: UInt = 0x0BAD_CAFEu
        val quick = MediaStreamReceiver.Timing(serverGap = 150.milliseconds, repeatInterval = 100.milliseconds)
    }
}

private inline fun withMac(mac: FakeMac, body: (FakeMac) -> Unit) {
    try {
        body(mac)
    } finally {
        mac.receiver.stop()
    }
}

class MediaStreamReceiverTest {
    @Test
    fun picturesAreDeliveredInOrderAndEachIsAcknowledgedOnceDecoded() = withMac(FakeMac()) { mac ->
        mac.send(mac.picture(keyframe = true))
        val first = mac.currentTimestamp
        mac.send(mac.picture())
        mac.send(mac.picture())
        mac.advance(20.milliseconds)

        assertEquals(
            listOf("keyframe $first", "picture ${first + 400u}", "picture ${first + 800u}"),
            mac.events,
        )
        assertEquals(
            listOf("ack $first", "ack ${first + 400u}", "ack ${first + 800u}"),
            mac.requests(),
        )
        val stats = mac.receiver.videoStatistics(0)
        assertEquals(19L, stats.packets)
        assertEquals(19L, stats.expectedPackets)
        assertEquals(3, stats.pictures)
        assertEquals(1, stats.keyframes)
        assertEquals(0, stats.losses)
    }

    @Test
    fun aPictureThatIsNotDecodedIsNotAcknowledged() = withMac(FakeMac(decodes = false)) { mac ->
        mac.send(mac.picture(keyframe = true))
        mac.send(mac.picture())
        mac.advance(20.milliseconds)

        assertEquals(2, mac.events.size)
        assertTrue(mac.requests().isEmpty())

        val broken = mac.picture(fragments = 8).toMutableList().apply { removeAt(1) }
        mac.send(broken)
        mac.advance(200.milliseconds)

        val requests = mac.requests()
        assertTrue(requests.isNotEmpty())
        assertTrue(requests.all { it == "keyframe request" })
    }

    @Test
    fun aToolThatDoesNotDecodeMayHavePicturesAcknowledgedWhole() = withMac(
        FakeMac(decodes = false, acknowledgesOnAssembly = true),
    ) { mac ->
        mac.send(mac.picture(keyframe = true))
        val ts = mac.currentTimestamp
        mac.advance(20.milliseconds)

        assertEquals(listOf("ack $ts"), mac.requests())
    }

    @Test
    fun picturesBeforeTheFirstKeyframeAreNotDelivered() = withMac(FakeMac()) { mac ->
        mac.send(mac.picture())
        mac.send(mac.picture())
        mac.advance(20.milliseconds)
        assertTrue(mac.events.isEmpty())

        mac.advance(180.milliseconds)
        val requests = mac.requests()
        assertTrue(requests.isNotEmpty())
        assertTrue(requests.all { it == "keyframe request" })
    }

    @Test
    fun packetsThatOvertookEachOtherStillMakeTheirPicture() = withMac(FakeMac()) { mac ->
        val keyframe = mac.picture(keyframe = true).toMutableList()
        val first = mac.currentTimestamp
        fun MutableList<ByteArray>.swap(a: Int, b: Int) {
            val tmp = this[a]
            this[a] = this[b]
            this[b] = tmp
        }
        keyframe.swap(0, 1)
        keyframe.swap(2, 5)
        keyframe.swap(5, 6)
        mac.send(keyframe)

        val next = mac.picture().toMutableList()
        next.swap(0, 4)
        mac.send(next)
        mac.advance(20.milliseconds)

        assertEquals(listOf("keyframe $first", "picture ${first + 400u}"), mac.events)
        assertEquals(listOf("ack $first", "ack ${first + 400u}"), mac.requests())
        assertEquals(0, mac.receiver.videoStatistics(0).losses)
    }

    @Test
    fun aBrokenFirstKeyframeIsAskedForAgainAsAKeyframe() = withMac(FakeMac()) { mac ->
        val broken = mac.picture(keyframe = true).toMutableList().apply { removeAt(3) }
        mac.send(broken)
        mac.send(mac.picture())
        mac.advance(20.milliseconds)
        assertTrue(mac.events.isEmpty())

        mac.advance(180.milliseconds)
        val requests = mac.requests()
        assertTrue(requests.isNotEmpty())
        assertTrue(requests.all { it == "keyframe request" })

        mac.send(mac.picture(keyframe = true))
        val restart = mac.currentTimestamp
        mac.send(mac.picture())
        mac.advance(20.milliseconds)

        assertEquals(listOf("keyframe $restart", "picture ${restart + 400u}"), mac.events)
        assertEquals(listOf("ack $restart", "ack ${restart + 400u}"), mac.requests())
    }

    @Test
    fun aLossAfterAnAcknowledgedPictureIsMendedByARefresh() = withMac(FakeMac()) { mac ->
        mac.send(mac.picture(keyframe = true))
        val first = mac.currentTimestamp
        mac.advance(20.milliseconds)

        val broken = mac.picture(fragments = 8).toMutableList().apply { removeAt(1) }
        mac.send(broken)
        mac.advance(20.milliseconds)

        assertEquals(listOf("keyframe $first", "loss"), mac.events)
        assertEquals(listOf("ack $first"), mac.requests())

        mac.advance(180.milliseconds)
        val repairRequests = mac.requests()
        assertTrue(repairRequests.isNotEmpty())
        assertTrue(repairRequests.all { it == "refresh request 1280x800" })

        mac.send(mac.picture())
        mac.send(mac.picture())
        mac.advance(100.milliseconds)
        assertEquals(2, mac.events.size)
        assertTrue(mac.requests().all { it == "refresh request 1280x800" })

        mac.send(mac.picture(refresh = true))
        val refresh = mac.currentTimestamp
        mac.send(mac.picture())
        mac.advance(20.milliseconds)

        assertEquals(listOf("refresh $refresh", "picture ${refresh + 400u}"), mac.events.takeLast(2))
        assertEquals(listOf("ack $refresh", "ack ${refresh + 400u}"), mac.requests().filter { it.startsWith("ack") })
        val stats = mac.receiver.videoStatistics(0)
        assertEquals(1, stats.losses)
        assertEquals(stats.packets + 1L, stats.expectedPackets)
    }

    @Test
    fun aSkippedPictureIsMendedByARefresh() = withMac(FakeMac()) { mac ->
        mac.send(mac.picture(keyframe = true))
        mac.send(mac.picture())
        mac.advance(20.milliseconds)
        mac.requests()

        mac.receiver.requestRefresh(0)
        mac.advance(180.milliseconds)
        val requests = mac.requests()
        assertTrue(requests.isNotEmpty())
        assertTrue(requests.all { it == "refresh request 1280x800" })

        mac.send(mac.picture())
        mac.advance(20.milliseconds)
        assertEquals(2, mac.events.size)

        mac.send(mac.picture(refresh = true))
        val refresh = mac.currentTimestamp
        mac.advance(20.milliseconds)
        assertEquals("refresh $refresh", mac.events.last())
    }

    @Test
    fun aLossJustBeforeAStillScreenIsNoticedWithoutMorePackets() = withMac(FakeMac()) { mac ->
        mac.send(mac.picture(keyframe = true))
        mac.advance(20.milliseconds)

        val broken = mac.picture(fragments = 6).toMutableList().apply { removeAt(4) }
        mac.send(broken)
        mac.advance(20.milliseconds)
        assertEquals("loss", mac.events.lastOrNull())

        mac.advance(180.milliseconds)
        assertTrue("refresh request 1280x800" in mac.requests())
    }

    @Test
    fun aRequestIsRepeatedUntilThePictureComes() = withMac(FakeMac()) { mac ->
        val streamBegan = mac.clock.markNow()
        val broken = mac.picture(keyframe = true).toMutableList().apply { removeAt(2) }
        mac.send(broken)
        mac.send(mac.picture())

        val collected = ArrayList<Pair<String, ComparableTimeMark>>()
        var ticks = 0
        while (collected.size < 4 && ticks < 40) {
            mac.advance(50.milliseconds)
            collected += mac.timedRequests()
            ticks += 1
        }
        assertTrue(collected.size >= 4, "expected at least 4 requests, got ${collected.size}")
        val firstFour = collected.take(4)
        assertTrue(firstFour.all { it.first == "keyframe request" })
        for ((index, request) in firstFour.withIndex()) {
            val expectedDelay = (150 + 100 * index).milliseconds
            assertTrue(
                request.second - streamBegan >= expectedDelay,
                "request $index came at ${request.second - streamBegan}, expected >= $expectedDelay",
            )
        }

        mac.send(mac.picture(keyframe = true))
        mac.advance(20.milliseconds)
        mac.requests()
        mac.advance(400.milliseconds)
        assertTrue(mac.requests().all { it.startsWith("ack") })
    }

    @Test
    fun aDecoderThatMustStartOverGetsAFullKeyframeAndNothingBeforeIt() = withMac(FakeMac()) { mac ->
        mac.send(mac.picture(keyframe = true))
        mac.send(mac.picture())
        mac.advance(20.milliseconds)
        mac.requests()
        val before = mac.events.size

        mac.receiver.requestKeyframe(0)
        mac.advance(180.milliseconds)
        val initial = mac.requests()
        assertTrue(initial.isNotEmpty())
        assertTrue(initial.all { it == "keyframe request" })

        mac.send(mac.picture())
        mac.send(mac.picture(refresh = true))
        mac.advance(20.milliseconds)
        assertEquals(before, mac.events.size)
        assertTrue(mac.requests().all { it == "keyframe request" })

        mac.advance(350.milliseconds)
        val repeats = mac.requests()
        assertTrue(repeats.isNotEmpty())
        assertTrue(repeats.all { it == "keyframe request" })

        mac.send(mac.picture(keyframe = true))
        val restart = mac.currentTimestamp
        mac.advance(20.milliseconds)
        assertEquals("keyframe $restart", mac.events.last())
        assertEquals(listOf("ack $restart"), mac.requests())

        val broken = mac.picture(fragments = 8).toMutableList().apply { removeAt(1) }
        mac.send(broken)
        mac.advance(200.milliseconds)
        val afterRepair = mac.requests()
        assertTrue(afterRepair.isNotEmpty())
        assertTrue(afterRepair.all { it == "refresh request 1280x800" })
    }

    @Test
    fun aLateAcknowledgementDoesNotLetARefreshThroughWhileAKeyframeIsRequired() = withMac(FakeMac(decodes = false)) { mac ->
        mac.send(mac.picture(keyframe = true))
        val first = mac.currentTimestamp
        mac.advance(20.milliseconds)
        mac.receiver.acknowledge(0, mac.mediaSSRC, first)
        mac.requests()
        val before = mac.events.size

        mac.receiver.requestKeyframe(0)
        mac.advance(180.milliseconds)
        val requests = mac.requests()
        assertTrue(requests.isNotEmpty())
        assertTrue(requests.all { it == "keyframe request" })

        mac.receiver.acknowledge(0, mac.mediaSSRC, first)
        mac.send(mac.picture(refresh = true))
        mac.advance(20.milliseconds)
        assertEquals(before, mac.events.size)

        mac.advance(350.milliseconds)
        val nonAck = mac.requests().filterNot { it.startsWith("ack") }
        assertTrue(nonAck.isNotEmpty())
        assertTrue(nonAck.all { it == "keyframe request" })

        mac.send(mac.picture(keyframe = true))
        val restart = mac.currentTimestamp
        mac.advance(20.milliseconds)
        assertEquals("keyframe $restart", mac.events.last())
    }

    @Test
    fun requestsWaitOutTheMacsSecond() = withMac(FakeMac(timing = MediaStreamReceiver.Timing())) { mac ->
        mac.send(mac.picture(keyframe = true))
        mac.advance(20.milliseconds)

        val broken = mac.picture(fragments = 8).toMutableList().apply { removeAt(1) }
        mac.send(broken)
        mac.advance(20.milliseconds)
        assertEquals("loss", mac.events.last())

        // Still before the default 1050 ms serverGap.
        mac.advance(910.milliseconds)
        assertTrue(mac.requests().all { it.startsWith("ack") })

        mac.advance(200.milliseconds)
        val nonAck = mac.requests().filterNot { it.startsWith("ack") }
        assertTrue(nonAck.isNotEmpty())
        assertTrue(nonAck.all { it == "refresh request 1280x800" })
    }

    @Test
    fun receiverReportsSayWhatArrivedAndEchoTheSendersReport() = withMac(FakeMac()) { mac ->
        val broken = mac.picture(keyframe = true).toMutableList().apply {
            removeAt(5)
            removeAt(2)
        }
        mac.send(broken)
        mac.sendSenderReport(0xAAAA_1234u, 0x5678_BBBBu)
        mac.advance(1000.milliseconds)

        val block = mac.receptionReports().lastOrNull { it[4] != 0u }
        assertNotNull(block)
        assertEquals(FakeMac.MEDIA_SSRC, block[0])
        assertEquals(2u, block[1] and 0x00ff_ffffu)
        assertEquals(mac.lastSequence.toUInt(), block[2] and 0xffffu)
        assertEquals(0x1234_5678u, block[4])
        assertTrue(block[5] > 0u && block[5] < 3u * 65_536u, "unexpected DLSR ${block[5]}")
    }

    @Test
    fun packetsUnderAnotherKeyAreCountedAndIgnored() = withMac(FakeMac()) { mac ->
        val stranger = SRTPSession(SRTPSession.Direction.OUTBOUND, key(7).bytes)
        mac.send(listOf(mac.picture(keyframe = true, sender = stranger)[0]))
        mac.send(listOf(byteArrayOf(1, 2, 3)))
        val valid = mac.picture(keyframe = true)
        mac.send(valid)
        mac.send(listOf(valid[0]))
        mac.advance(20.milliseconds)

        assertEquals(1, mac.events.size)
        assertEquals(3, mac.receiver.videoStatistics(0).rejected)
    }

    @Test
    fun aStragglerOfAReplacedStreamIsTurnedAwayUnread() = withMac(FakeMac()) { mac ->
        mac.send(mac.picture(keyframe = true))
        mac.advance(20.milliseconds)
        val straggler = mac.picture()

        mac.mediaSSRC = 0x0D15_EA5Eu
        mac.sequence = 30_000u
        mac.send(mac.picture(keyframe = true))
        val fresh = mac.currentTimestamp
        mac.advance(20.milliseconds)

        mac.send(straggler)
        mac.send(mac.picture())
        mac.advance(20.milliseconds)

        assertEquals(listOf("keyframe $fresh", "picture ${fresh + 400u}"), mac.events.takeLast(2))
        val stats = mac.receiver.videoStatistics(0)
        assertEquals(straggler.size, stats.stalePackets)
        assertEquals(0, stats.rejected)
        assertEquals(0, stats.losses)
    }

    @Test
    fun aNewOfferStartsEveryLegAfresh() = withMac(FakeMac()) { mac ->
        mac.send(mac.picture(keyframe = true))
        mac.advance(20.milliseconds)

        val newOffer = MediaOffer(
            sessionID = mac.initialOffer.sessionID,
            flags = MediaOffer.Flags.OMIT_CURSOR,
            audioSSRC = mac.initialOffer.audioSSRC,
            audioKeys = mac.initialOffer.audioKeys,
            videos = listOf(
                MediaOffer.Video(
                    ssrc = 0x7777_8888u,
                    keys = MediaLegKeys(viewerToServer = key(90), serverToViewer = key(150)),
                    width = 2880u,
                    height = 1800u,
                    codec = MediaVideoCodec.HEVC,
                    tilesPerFrame = 1,
                ),
            ),
        )
        val late = mac.picture()
        mac.receiver.beginStream(newOffer)
        mac.takeUp(newOffer, 0x0D15_EA5Eu)

        mac.send(late)
        mac.send(mac.picture())
        mac.send(mac.picture(keyframe = true))
        val fresh = mac.currentTimestamp
        mac.advance(20.milliseconds)

        assertEquals("keyframe $fresh", mac.events.last())
        assertEquals(2, mac.events.size)
        assertEquals(late.size, mac.receiver.videoStatistics(0).stalePackets)
        mac.requests()

        mac.send(mac.picture(fragments = 8).drop(2))
        mac.advance(200.milliseconds)
        val requests = mac.requests()
        assertTrue(requests.isNotEmpty())
        assertTrue(requests.all { it == "refresh request 2880x1800" })
    }

    @Test
    fun aJumpAheadOfMoreThanHalfTheNumberSpaceIsFollowed() = withMac(FakeMac()) { mac ->
        mac.sequence = 60_000u
        mac.send(mac.picture(keyframe = true))
        mac.send(mac.picture())
        mac.advance(20.milliseconds)

        mac.skipAhead(40_000)
        mac.advance(600.milliseconds)

        mac.send(mac.picture())
        mac.send(mac.picture(keyframe = true))
        val resumed = mac.currentTimestamp
        mac.send(mac.picture())
        mac.advance(20.milliseconds)

        assertEquals(listOf("loss", "keyframe $resumed", "picture ${resumed + 400u}"), mac.events.takeLast(3))
    }

    @Test
    fun aSlowHandlerDoesNotHoldUpTheSocket() = withMac(
        FakeMac(timing = FakeMac.quick.copy(startupHold = Duration.ZERO)),
    ) { mac ->
        val handlerEntered = CountDownLatch(1)
        val releaseHandler = CountDownLatch(1)
        val allDelivered = CountDownLatch(6)
        val firstPicture = AtomicBoolean(true)

        mac.log.onPictureHook.set {
            if (firstPicture.compareAndSet(true, false)) {
                handlerEntered.countDown()
                releaseHandler.await(5, TimeUnit.SECONDS)
            }
        }
        mac.log.onPictureRecorded.set { allDelivered.countDown() }

        try {
            mac.send(mac.picture(keyframe = true))
            assertTrue(handlerEntered.await(2, TimeUnit.SECONDS))

            repeat(5) { mac.send(mac.picture()) }
            assertTrue(mac.events.isEmpty())
        } finally {
            releaseHandler.countDown()
        }

        assertTrue(allDelivered.await(2, TimeUnit.SECONDS))
        assertEquals(6, mac.events.size)
    }

    @Test
    fun soundIsPutInOrderAndOtherPayloadsAreRefused() = withMac(FakeMac()) { mac ->
        val packets = List(6) { mac.audioPacket() }
        val wrongPayload = mac.audioPacket(payloadType = 100)
        for (index in listOf(0, 2, 1, 3, 5, 4)) {
            mac.audioChannel.arrive(packets[index])
        }
        mac.audioChannel.arrive(wrongPayload)
        mac.advance(20.milliseconds)

        assertEquals((7000 until 7006).map { it.toUInt() * 480u }, mac.log.snapshotAudio())
        assertEquals(1, mac.receiver.audioStatistics.rejected)
    }

    @Test
    fun theSoundLegReportsLikeApplesViewer() = withMac(FakeMac()) { mac ->
        repeat(4) { mac.audioChannel.arrive(mac.audioPacket()) }
        mac.audioPacket() // dropped in transit
        mac.audioChannel.arrive(mac.audioPacket())
        mac.advance(1000.milliseconds)

        assertTrue(mac.audioChannel.sent.any { it.size == 58 })
        val report = mac.audioReports().last()
        assertEquals(44, report.size)
        assertTrue(report.copyOfRange(0, 4).contentEquals(byteArrayOf(0x81.toByte(), 201.toByte(), 0, 7)))
        assertTrue(report.copyOfRange(8, 12).contentEquals(byteArrayOf(0x51, 0x50, 0x51, 0x50)))
        assertTrue(report.copyOfRange(13, 16).contentEquals(byteArrayOf(0, 0, 1)))
        assertTrue(
            report.copyOfRange(32, 44).contentEquals(
                byteArrayOf(0x81.toByte(), 202.toByte(), 0, 2, 0x11, 0x11, 0x22, 0x22, 1, 0, 0, 0),
            ),
        )
    }

    @Test
    fun nothingIsDeliveredAfterStop() = withMac(FakeMac()) { mac ->
        mac.send(mac.picture(keyframe = true))
        mac.advance(20.milliseconds)
        assertEquals(1, mac.events.size)

        mac.receiver.stop()
        mac.send(mac.picture())
        mac.advance(20.milliseconds)
        assertEquals(1, mac.events.size)
    }

    @Test
    fun theReceiverKeepsTimeByTheClockItIsGiven() {
        val clock = TestTimeSource()
        withMac(FakeMac(clock = clock)) { mac ->
            mac.send(mac.picture(keyframe = true))
            mac.settle()
            assertTrue(mac.events.isEmpty())

            mac.advance(20.milliseconds)
            assertEquals(1, mac.events.size)

            mac.sendSenderReport(0u, 0x1111_0000u)
            mac.settle()
            clock += 1500.milliseconds
            mac.receiver.sendPeriodicReports(20)

            val block = mac.receptionReports().lastOrNull { it[4] != 0u }
            assertNotNull(block)
            assertEquals(98_304u, block[5])
        }
    }
}

class MediaHealthTest {
    private val base = TestTimeSource().markNow()
    private val silenceLimit = 8.seconds
    private val repairLimit = 15.seconds

    private fun health(
        nowSeconds: Int,
        epochSeconds: Int = 0,
        heardSeconds: Int? = null,
        waitingSeconds: Int? = null,
    ): MediaLegStatistics.Health = MediaLegStatistics(
        lastAuthenticPacket = heardSeconds?.let { base + it.seconds },
        waitingForRestartSince = waitingSeconds?.let { base + it.seconds },
    ).health(
        now = base + nowSeconds.seconds,
        epoch = base + epochSeconds.seconds,
        silenceLimit = silenceLimit,
        repairLimit = repairLimit,
    )

    @Test
    fun aLegThatKeepsReportingIsHealthyHoweverStillTheScreen() {
        assertEquals(MediaLegStatistics.Health.HEALTHY, health(nowSeconds = 100, heardSeconds = 99))
        assertEquals(MediaLegStatistics.Health.HEALTHY, health(nowSeconds = 100, heardSeconds = 93))
    }

    @Test
    fun silenceIsCountedFromTheLastAuthenticPacket() {
        assertEquals(MediaLegStatistics.Health.SILENT, health(nowSeconds = 100, heardSeconds = 92))
        assertEquals(MediaLegStatistics.Health.SILENT, health(nowSeconds = 100, heardSeconds = 10))
    }

    @Test
    fun aLegThatNeverSpokeIsGivenItsTimeFromTheEpoch() {
        assertEquals(MediaLegStatistics.Health.HEALTHY, health(nowSeconds = 7, epochSeconds = 0, heardSeconds = null))
        assertEquals(MediaLegStatistics.Health.SILENT, health(nowSeconds = 8, epochSeconds = 0, heardSeconds = null))
    }

    @Test
    fun timeInTheBackgroundDoesNotCount() {
        assertEquals(MediaLegStatistics.Health.HEALTHY, health(nowSeconds = 105, epochSeconds = 100, heardSeconds = 10))
        assertEquals(MediaLegStatistics.Health.SILENT, health(nowSeconds = 108, epochSeconds = 100, heardSeconds = 10))
        assertEquals(
            MediaLegStatistics.Health.HEALTHY,
            health(nowSeconds = 105, epochSeconds = 100, heardSeconds = 104, waitingSeconds = 20),
        )
    }

    @Test
    fun picturesBrokenForTooLongAreUnrepaired() {
        assertEquals(
            MediaLegStatistics.Health.HEALTHY,
            health(nowSeconds = 100, heardSeconds = 99, waitingSeconds = 90),
        )
        assertEquals(
            MediaLegStatistics.Health.UNREPAIRED,
            health(nowSeconds = 100, heardSeconds = 99, waitingSeconds = 85),
        )
        assertEquals(
            MediaLegStatistics.Health.SILENT,
            health(nowSeconds = 100, heardSeconds = 80, waitingSeconds = 70),
        )
    }

    @Test
    fun lossIsTheShareOfNumberedPacketsThatNeverCame() {
        val stats = MediaLegStatistics(packets = 3296, expectedPackets = 4618)
        assertTrue(abs(stats.lostShareSince() - 0.286) < 0.001)
    }

    @Test
    fun tooFewPacketsSayNothingAboutLoss() {
        val stats = MediaLegStatistics(packets = 100, expectedPackets = 199)
        assertEquals(0.0, stats.lostShareSince())
    }

    @Test
    fun lossCanBeMeasuredFromALaterPoint() {
        val stats = MediaLegStatistics(packets = 100_700, expectedPackets = 101_000)
        assertTrue(stats.lostShareSince() < MediaLegStatistics.HEAVY_LOSS)
        assertTrue(abs(stats.lostShareSince(packetsBefore = 100_000, expectedBefore = 100_000) - 0.3) < 0.001)
    }

    @Test
    fun moreArrivingThanNumberedIsNoLoss() {
        val stats = MediaLegStatistics(packets = 520, expectedPackets = 500)
        assertEquals(0.0, stats.lostShareSince())
    }
}
