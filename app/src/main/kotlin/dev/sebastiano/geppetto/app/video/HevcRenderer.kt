// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.video

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import java.util.ArrayDeque

/**
 * Decodes the Mac's HEVC pictures to a [Surface] with the platform's hardware decoder.
 *
 * Input is one Annex B access unit per call (start codes included), as the depacketizer produces
 * them. Rules that keep MediaCodec honest, since it hides most errors:
 * - nothing is fed before the first keyframe, and nothing that the depacketizer marked broken;
 * - one access unit per input buffer, with its RTP timestamp as the presentation time, so a decoded
 *   picture can be acknowledged to the Mac by the timestamp it came with;
 * - low-latency mode where the decoder supports it, and every output is rendered at once.
 *
 * The renderer runs MediaCodec in asynchronous mode on its own thread. [onDecoded] is called on that
 * thread with the RTP timestamp of each picture that reached the surface.
 */
class HevcRenderer(
    private val onDecoded: (rtpTimestamp: Long) -> Unit,
    private val onFailure: (Exception) -> Unit,
    /** The decoder failed [MAX_FAILURES] times in a row without showing a picture: trying again will not help. */
    private val onGaveUp: (Exception) -> Unit,
    private val log: (String) -> Unit = {},
) {
    private val thread = HandlerThread("hevc-decoder").apply { start() }
    private val handler = Handler(thread.looper)
    private val lock = Any()
    private var codec: MediaCodec? = null
    private var surface: Surface? = null
    private var width = 0
    private var height = 0
    private var waitingForKeyframe = true
    private val pendingUnits = ArrayDeque<AccessUnit>()
    private val freeInputs = ArrayDeque<Int>()

    private class AccessUnit(val bytes: ByteArray, val rtpTimestamp: Long)

    /** Set by [close], under [lock]: from then on nothing builds a decoder again. */
    private var closed = false

    /** Decoder failures since a picture last reached the surface. Under [lock]. */
    private var failures = 0

    /**
     * Where to draw. Pass `null` when the surface goes away; the decoder is rebuilt when one returns.
     * With `null` the old decoder has stopped drawing to the surface when this returns.
     */
    fun setSurface(newSurface: Surface?) {
        val old = synchronized(lock) {
            if (closed || newSurface === surface) return
            surface = newSurface
            waitingForKeyframe = true
            detach()
        }
        dispose(old)
    }

    /** Called when the stream's picture size is known or changes. */
    fun setSize(newWidth: Int, newHeight: Int) {
        val old = synchronized(lock) {
            if (closed || (newWidth == width && newHeight == height)) return
            width = newWidth
            height = newHeight
            waitingForKeyframe = true
            detach()
        }
        dispose(old)
    }

    /** Feeds one access unit. Returns false while waiting for a keyframe, so the caller can ask for one. */
    fun feed(annexB: ByteArray, rtpTimestamp: Long, isKeyframe: Boolean): Boolean {
        var failure: Exception? = null
        var broken: MediaCodec? = null
        val fed = synchronized(lock) {
            if (closed) return false
            if (waitingForKeyframe && !isKeyframe) return false
            if (surface == null || width == 0) return false
            if (codec == null) {
                failure = start()
                if (codec == null) return@synchronized false
            }
            waitingForKeyframe = false
            pendingUnits.addLast(AccessUnit(annexB, rtpTimestamp))
            // Keep the queue short: a backlog only adds latency. Dropping inter pictures would break the
            // picture chain, so on a backlog wait for the next keyframe instead.
            if (pendingUnits.size > MAX_QUEUED) {
                pendingUnits.clear()
                waitingForKeyframe = true
                return@synchronized false
            }
            failure = drain()
            if (failure != null) {
                broken = detach()
                false
            } else {
                true
            }
        }
        dispose(broken)
        failure?.let(::fail)
        return fed
    }

    /** One decoder failure. Several in a row with nothing shown means this device cannot decode the stream. */
    private fun fail(error: Exception) {
        val gaveUp = synchronized(lock) {
            failures += 1
            if (failures >= MAX_FAILURES) closed = true
            closed
        }
        if (gaveUp) onGaveUp(error) else onFailure(error)
    }

    /**
     * Forgets the picture chain and the decoder that held it: the next picture fed must be a
     * keyframe, and builds a new decoder. The old one is released outside the lock, so that
     * [setSurface] on the main thread never waits for a decoder that does not answer.
     */
    fun resetChain() {
        val old = synchronized(lock) {
            waitingForKeyframe = true
            detach()
        }
        dispose(old)
    }

    /** The decoder took pictures and gave nothing back. Builds a new one, or gives up after a few times. */
    fun restartStalled() {
        resetChain()
        fail(IllegalStateException("the decoder took pictures and gave nothing back"))
    }

    fun close() {
        val old = synchronized(lock) {
            closed = true
            detach()
        }
        // Called on the main thread; a decoder can take long to stop. Nothing waits on the surface here.
        disposeElsewhere(old)
        thread.quitSafely()
    }

    /** Builds the decoder, under [lock]. Returns the failure, if any; [codec] is set on success. */
    private fun start(): Exception? {
        val target = surface ?: return null
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_HEVC, width, height).apply {
            setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            setInteger(MediaFormat.KEY_PRIORITY, 0)
            // Keyframes of a Retina desktop can be several hundred kilobytes.
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, maxOf(width * height, 2 * 1024 * 1024))
        }
        val names = decoderNames(format)
        if (names.isEmpty()) return IllegalStateException("This device has no HEVC decoder for ${width}x$height.")
        // Two failures in a row: maybe another decoder can do it, if only in software.
        val name = names[failures / TRIES_PER_DECODER % names.size]
        var created: MediaCodec? = null
        return try {
            created = MediaCodec.createByCodecName(name)
            created.setCallback(callback, handler)
            created.configure(format, target, null, 0)
            created.start()
            codec = created
            log("decoding ${width} × $height with $name")
            null
        } catch (failure: Exception) {
            created?.let { runCatching { it.release() } }
            failure
        }
    }

    /** Takes the decoder out of use, under [lock]. Its callbacks are ignored from here on. */
    private fun detach(): MediaCodec? {
        val old = codec
        codec = null
        freeInputs.clear()
        pendingUnits.clear()
        return old
    }

    /** Stops and releases a detached decoder, outside [lock]. */
    private fun dispose(old: MediaCodec?) {
        old ?: return
        runCatching { old.stop() }
        runCatching { old.release() }
    }

    /** [dispose], but not on the decoder's own callback thread, which must not wait for its own codec. */
    private fun disposeElsewhere(old: MediaCodec?) {
        old ?: return
        Thread({ dispose(old) }, "hevc-decoder-release").start()
    }

    /**
     * Moves queued pictures into free input buffers, under [lock]. Returns the failure of a decoder
     * that went bad meanwhile (MediaCodec throws IllegalStateException, CodecException among them),
     * after which the caller detaches it; the next keyframe builds a new one.
     */
    private fun drain(): Exception? {
        val active = codec ?: return null
        try {
            while (freeInputs.isNotEmpty() && pendingUnits.isNotEmpty()) {
                val index = freeInputs.removeFirst()
                val unit = pendingUnits.removeFirst()
                val buffer = active.getInputBuffer(index)
                if (buffer == null || unit.bytes.size > buffer.capacity()) {
                    // Cannot happen with KEY_MAX_INPUT_SIZE set. If it does, this picture is lost and
                    // the chain with it: hand the buffer back unused and restart from a keyframe.
                    if (buffer != null) active.queueInputBuffer(index, 0, 0, unit.rtpTimestamp, 0)
                    pendingUnits.clear()
                    waitingForKeyframe = true
                    return null
                }
                buffer.clear()
                buffer.put(unit.bytes)
                active.queueInputBuffer(index, 0, unit.bytes.size, unit.rtpTimestamp, 0)
            }
            return null
        } catch (failure: IllegalStateException) {
            waitingForKeyframe = true
            return failure
        }
    }

    private val callback = object : MediaCodec.Callback() {
        override fun onInputBufferAvailable(codec: MediaCodec, index: Int) {
            var broken: MediaCodec? = null
            val failure = synchronized(lock) {
                if (codec !== this@HevcRenderer.codec) return
                freeInputs.addLast(index)
                drain()?.also { broken = detach() }
            }
            disposeElsewhere(broken)
            failure?.let(::fail)
        }

        override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
            synchronized(lock) {
                if (codec !== this@HevcRenderer.codec) return
                runCatching { codec.releaseOutputBuffer(index, true) }
                failures = 0
            }
            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) onDecoded(info.presentationTimeUs)
        }

        override fun onError(codec: MediaCodec, error: MediaCodec.CodecException) {
            val broken = synchronized(lock) {
                if (codec !== this@HevcRenderer.codec) return
                waitingForKeyframe = true
                detach()
            }
            disposeElsewhere(broken)
            fail(error)
        }

        override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) = Unit
    }

    companion object {
        private const val MAX_QUEUED = 8
        private const val MAX_FAILURES = 5
        private const val TRIES_PER_DECODER = 2

        /** The device's HEVC decoders, listed once: building the list takes long enough to drop frames on the main thread. */
        private val hevcDecoders: List<MediaCodecInfo> by lazy {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { info ->
                !info.isEncoder && info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true) }
            }
        }

        /** Whether this device can decode HEVC at all. */
        val canDecode: Boolean get() = hevcDecoders.isNotEmpty()

        /**
         * The HEVC decoders that support [format], hardware ones first. When none says that it does, all of
         * them: some phones list lower limits than they have, so trying is better than giving up.
         */
        internal fun decoderNames(format: MediaFormat): List<String> {
            val fitting = hevcDecoders.filter { info ->
                runCatching { info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC).isFormatSupported(format) }.getOrDefault(false)
            }
            return fitting.ifEmpty { hevcDecoders }.sortedByDescending { it.isHardwareAccelerated }.map { it.name }
        }

        /**
         * Whether a hardware HEVC decoder here can show pictures of [width] × [height] pixels. Either
         * way round counts: phone decoders list a landscape limit and also take it in portrait.
         */
        fun supportsSize(width: Int, height: Int): Boolean = hevcDecoders.any { info ->
            info.isHardwareAccelerated &&
                runCatching {
                    val video = info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC).videoCapabilities ?: return@runCatching false
                    video.isSizeSupported(width, height) || video.isSizeSupported(height, width)
                }.getOrDefault(false)
        }

        /** Whether any decoder here can show 4:4:4. None on the Pixel 7 Pro, as measured on 2026-12-07. */
        fun supportsHevc444(): Boolean = hevcDecoders.any { info ->
            info.isHardwareAccelerated &&
                runCatching {
                    // HEVCProfileMain444 is a compile-time constant, so reading it is safe on older releases.
                    info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC).profileLevels.any {
                        @Suppress("InlinedApi")
                        it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain444
                    }
                }.getOrDefault(false)
        }
    }
}
