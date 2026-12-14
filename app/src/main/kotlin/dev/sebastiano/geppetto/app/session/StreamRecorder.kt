// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.session

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.FileDescriptor
import java.nio.ByteBuffer

/**
 * Writes the Mac's HEVC stream into an MP4 file as it arrives, without decoding it or encoding it
 * again. It records exactly the pictures the phone's decoder accepted, so the file plays wherever
 * the live picture did.
 *
 * The file starts at the first keyframe, which carries the parameter sets (VPS, SPS and PPS) the
 * MP4 header needs. A new picture size ends the recording: one MP4 track has one size.
 */
class StreamRecorder(private val output: FileDescriptor) {
    private var muxer: MediaMuxer? = null
    private var track = -1
    private var size = 0 to 0
    private var firstArrivalNanos = 0L
    private var lastPresentationUs = -1L
    private var stopped = false

    /** How many pictures are in the file. */
    var pictures = 0
        private set

    /** Whether the recording ended by itself (the picture size changed); the caller should finish it. */
    val hasStopped: Boolean @Synchronized get() = stopped

    /**
     * Adds one picture, as the decoder got it. Pictures are timed by when they arrived: the Mac's
     * RTP clock rate is not announced, and on Coso it is not 90 kHz (measured: a 9-second recording
     * came out 3.4 seconds long at 90 kHz). [arrivalNanos] is from [System.nanoTime].
     */
    @Synchronized
    fun write(annexB: ByteArray, arrivalNanos: Long, isKeyframe: Boolean, width: Int, height: Int) {
        if (stopped) return
        var muxer = muxer
        if (muxer == null) {
            if (!isKeyframe) return
            val parameterSets = parameterSets(annexB) ?: return
            muxer = MediaMuxer(output, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_HEVC, width, height).apply {
                setByteBuffer("csd-0", ByteBuffer.wrap(parameterSets))
            }
            track = muxer.addTrack(format)
            muxer.start()
            this.muxer = muxer
            size = width to height
            firstArrivalNanos = arrivalNanos
        } else if (size != (width to height)) {
            stopped = true
            return
        }
        // Times must go forwards, by at least a millisecond so that the file's 90 kHz timescale keeps them apart.
        val presentationUs = maxOf((arrivalNanos - firstArrivalNanos) / 1_000L, lastPresentationUs + MIN_STEP_US)
        lastPresentationUs = presentationUs
        val info = MediaCodec.BufferInfo().apply {
            set(0, annexB.size, presentationUs, if (isKeyframe) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
        }
        muxer.writeSampleData(track, ByteBuffer.wrap(annexB), info)
        pictures += 1
    }

    /** Closes the file. Returns whether it holds any picture; an empty file should be deleted. */
    @Synchronized
    fun finish(): Boolean {
        stopped = true
        val muxer = muxer ?: return false
        this.muxer = null
        return try {
            muxer.stop()
            pictures > 0
        } catch (_: IllegalStateException) {
            false
        } finally {
            muxer.release()
        }
    }

    companion object {
        private const val MIN_STEP_US = 1_000L

        /** The VPS, SPS and PPS of an access unit, each behind a start code, or `null` if one is missing. */
        internal fun parameterSets(annexB: ByteArray): ByteArray? {
            val found = HashMap<Int, ByteArray>()
            for ((start, end) in nalUnits(annexB)) {
                val type = (annexB[start].toInt() shr 1) and 0x3F
                if (type in VPS..PPS && type !in found) found[type] = START_CODE + annexB.copyOfRange(start, end)
            }
            if (found.size != 3) return null
            return found.getValue(VPS) + found.getValue(SPS) + found.getValue(PPS)
        }

        /** The NAL units of an Annex B access unit, as [start, end) ranges without their start codes. */
        internal fun nalUnits(annexB: ByteArray): List<Pair<Int, Int>> {
            val starts = ArrayList<Pair<Int, Int>>() // (code position, payload start)
            var index = 0
            while (index + 2 < annexB.size) {
                if (annexB[index].toInt() == 0 && annexB[index + 1].toInt() == 0 && annexB[index + 2].toInt() == 1) {
                    val codeStart = if (index > 0 && annexB[index - 1].toInt() == 0) index - 1 else index
                    starts += codeStart to index + 3
                    index += 3
                } else {
                    index += 1
                }
            }
            return starts.mapIndexed { i, (_, payload) ->
                val end = if (i + 1 < starts.size) starts[i + 1].first else annexB.size
                payload to end
            }.filter { (start, end) -> end > start }
        }

        private const val VPS = 32
        private const val SPS = 33
        private const val PPS = 34
        private val START_CODE = byteArrayOf(0, 0, 0, 1)
    }
}
