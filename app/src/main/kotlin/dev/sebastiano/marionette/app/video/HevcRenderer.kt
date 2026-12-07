// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.marionette.app.video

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

    /** Where to draw. Pass `null` when the surface goes away; the decoder is rebuilt when one returns. */
    fun setSurface(newSurface: Surface?) = synchronized(lock) {
        if (newSurface === surface) return
        surface = newSurface
        release()
        waitingForKeyframe = true
    }

    /** Called when the stream's picture size is known or changes. */
    fun setSize(newWidth: Int, newHeight: Int) = synchronized(lock) {
        if (newWidth == width && newHeight == height) return
        width = newWidth
        height = newHeight
        release()
        waitingForKeyframe = true
    }

    /** Feeds one access unit. Returns false while waiting for a keyframe, so the caller can ask for one. */
    fun feed(annexB: ByteArray, rtpTimestamp: Long, isKeyframe: Boolean): Boolean = synchronized(lock) {
        if (waitingForKeyframe && !isKeyframe) return false
        if (surface == null || width == 0) return false
        if (codec == null && !start()) return false
        waitingForKeyframe = false
        pendingUnits.addLast(AccessUnit(annexB, rtpTimestamp))
        // Keep the queue short: a backlog only adds latency. Dropping inter pictures would break the
        // picture chain, so on a backlog wait for the next keyframe instead.
        if (pendingUnits.size > MAX_QUEUED) {
            pendingUnits.clear()
            waitingForKeyframe = true
            return false
        }
        drain()
        true
    }

    /** Forgets the picture chain: the next picture fed must be a keyframe. */
    fun resetChain() = synchronized(lock) {
        pendingUnits.clear()
        waitingForKeyframe = true
        codec?.let { runCatching { it.flush(); it.start() } }
        freeInputs.clear()
    }

    fun close() {
        synchronized(lock) { release() }
        thread.quitSafely()
    }

    private fun start(): Boolean {
        val target = surface ?: return false
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_HEVC, width, height).apply {
            setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            setInteger(MediaFormat.KEY_PRIORITY, 0)
            // Keyframes of a Retina desktop can be several hundred kilobytes.
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, maxOf(width * height, 2 * 1024 * 1024))
        }
        val name = decoderName(format) ?: run {
            onFailure(IllegalStateException("This device has no HEVC decoder for ${width}x$height."))
            return false
        }
        return try {
            val created = MediaCodec.createByCodecName(name)
            created.setCallback(callback, handler)
            created.configure(format, target, null, 0)
            created.start()
            codec = created
            true
        } catch (failure: Exception) {
            onFailure(failure)
            false
        }
    }

    private fun release() {
        codec?.let { runCatching { it.stop() }; runCatching { it.release() } }
        codec = null
        freeInputs.clear()
        pendingUnits.clear()
    }

    private fun drain() {
        val active = codec ?: return
        while (freeInputs.isNotEmpty() && pendingUnits.isNotEmpty()) {
            val index = freeInputs.removeFirst()
            val unit = pendingUnits.removeFirst()
            val buffer = active.getInputBuffer(index) ?: continue
            if (unit.bytes.size > buffer.capacity()) {
                // Cannot happen with KEY_MAX_INPUT_SIZE set; if it does, restart from a keyframe.
                active.queueInputBuffer(index, 0, 0, 0, 0)
                pendingUnits.clear()
                waitingForKeyframe = true
                return
            }
            buffer.clear()
            buffer.put(unit.bytes)
            active.queueInputBuffer(index, 0, unit.bytes.size, unit.rtpTimestamp, 0)
        }
    }

    private val callback = object : MediaCodec.Callback() {
        override fun onInputBufferAvailable(codec: MediaCodec, index: Int) = synchronized(lock) {
            if (codec !== this@HevcRenderer.codec) return
            freeInputs.addLast(index)
            drain()
        }

        override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
            synchronized(lock) {
                if (codec !== this@HevcRenderer.codec) return
                runCatching { codec.releaseOutputBuffer(index, true) }
            }
            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) onDecoded(info.presentationTimeUs)
        }

        override fun onError(codec: MediaCodec, error: MediaCodec.CodecException) {
            synchronized(lock) {
                if (codec !== this@HevcRenderer.codec) return
                release()
                waitingForKeyframe = true
            }
            onFailure(error)
        }

        override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) = Unit
    }

    companion object {
        private const val MAX_QUEUED = 8

        /** A hardware HEVC decoder that supports [format], or a software one if there is no other. */
        fun decoderName(format: MediaFormat): String? {
            val decoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { info ->
                !info.isEncoder && info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true) } &&
                    runCatching { info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC).isFormatSupported(format) }.getOrDefault(false)
            }
            return (decoders.firstOrNull { it.isHardwareAccelerated } ?: decoders.firstOrNull())?.name
        }

        /** Whether any decoder here can show 4:4:4. None on the Pixel 7 Pro, as measured on 2026-12-07. */
        fun supportsHevc444(): Boolean = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
            !info.isEncoder && info.isHardwareAccelerated &&
                info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true) } &&
                // HEVCProfileMain444 is a compile-time constant, so reading it is safe on older releases.
                info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC).profileLevels.any {
                    @Suppress("InlinedApi")
                    it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain444
                }
        }
    }
}
