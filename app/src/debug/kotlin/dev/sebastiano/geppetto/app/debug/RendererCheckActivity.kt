// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.debug

import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.SurfaceHolder
import android.view.SurfaceView
import dev.sebastiano.geppetto.app.video.HevcRenderer
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Plays `mac-hp-420f.hevc`, a High Performance stream captured from a Mac (HEVC Main, 4:2:0, full
 * range, 2880x1800), through [HevcRenderer], and logs how many pictures reached the surface.
 *
 * Run: adb shell am start -n dev.sebastiano.geppetto.debug/dev.sebastiano.geppetto.app.debug.RendererCheckActivity
 * Read: adb logcat -s RendererCheck
 */
class RendererCheckActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Debug check only: draw over the lock screen so it can run unattended. It does not unlock.
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        val view = SurfaceView(this)
        setContentView(view)
        view.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                thread(name = "renderer-check") { play(holder) }
            }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
            override fun surfaceDestroyed(holder: SurfaceHolder) = Unit
        })
    }

    private fun play(holder: SurfaceHolder) {
        val stream = assets.open("mac-hp-420f.hevc").use { it.readBytes() }
        val units = AnnexB.accessUnits(stream)
        val decoded = AtomicInteger()
        var failure: Exception? = null
        val renderer = HevcRenderer(onDecoded = { decoded.incrementAndGet() }, onFailure = { failure = it }, onGaveUp = { failure = it })
        renderer.setSurface(holder.surface)
        renderer.setSize(2880, 1800)
        val started = SystemClock.elapsedRealtime()
        var fed = 0
        units.forEachIndexed { index, unit ->
            // Feed at about 60 pictures a second, as the Mac would send them.
            val due = started + index * 16L
            val wait = due - SystemClock.elapsedRealtime()
            if (wait > 0) Thread.sleep(wait)
            if (renderer.feed(unit.bytes, index * 16_667L, unit.isKeyframe)) fed++
        }
        Thread.sleep(1_000)
        val elapsed = SystemClock.elapsedRealtime() - started
        Log.i(TAG, "RESULT units=${units.size} keyframes=${units.count { it.isKeyframe }} fed=$fed decoded=${decoded.get()} ms=$elapsed failure=$failure decoder=${HevcRenderer.decoderNames(android.media.MediaFormat.createVideoFormat("video/hevc", 2880, 1800))} supports444=${HevcRenderer.supportsHevc444()}")
        renderer.close()
    }

    private companion object {
        const val TAG = "RendererCheck"
    }
}

/** Splits an HEVC Annex B byte stream into access units. Good enough for a captured test stream. */
object AnnexB {
    class Unit(val bytes: ByteArray, val isKeyframe: Boolean)

    fun accessUnits(stream: ByteArray): List<Unit> {
        val starts = mutableListOf<Int>()
        var i = 0
        while (i + 3 < stream.size) {
            if (stream[i].toInt() == 0 && stream[i + 1].toInt() == 0 && stream[i + 2].toInt() == 1) {
                starts += if (i > 0 && stream[i - 1].toInt() == 0) i - 1 else i
                i += 3
            } else {
                i++
            }
        }
        val units = mutableListOf<Unit>()
        var unitStart = -1
        var hasPicture = false
        var keyframe = false
        fun close(end: Int) {
            if (unitStart >= 0 && hasPicture) units += Unit(stream.copyOfRange(unitStart, end), keyframe)
        }
        for ((n, start) in starts.withIndex()) {
            val header = start + if (stream[start + 2].toInt() == 1) 3 else 4
            val type = (stream[header].toInt() shr 1) and 0x3f
            val isPicture = type < 32
            val firstSlice = isPicture && (stream[header + 2].toInt() and 0x80) != 0
            val startsUnit = if (isPicture) firstSlice && hasPicture else type in 32..35 || type == 39
            if (unitStart < 0 || (startsUnit && hasPicture)) {
                close(start)
                unitStart = start
                hasPicture = false
                keyframe = false
            }
            if (isPicture) {
                hasPicture = true
                if (type in 16..21) keyframe = true
            }
            if (n == starts.lastIndex) close(stream.size)
        }
        return units
    }
}
