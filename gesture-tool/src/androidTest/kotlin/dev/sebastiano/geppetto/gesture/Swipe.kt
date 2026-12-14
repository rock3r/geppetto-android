// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.gesture

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Injects a swipe with several fingers into whatever is on screen. It runs only when asked:
 *
 *     adb shell am instrument -w -e fingers 3 -e dx -400 -e dy 0 \
 *         dev.sebastiano.geppetto.gesture.test/androidx.test.runner.AndroidJUnitRunner
 *
 * The test package instruments only itself, so the app under test keeps running.
 */
@RunWith(AndroidJUnit4::class)
class Swipe {
    @Test
    fun swipe() {
        val args = InstrumentationRegistry.getArguments()
        val dx = args.getString("dx")?.toFloat()
        val dy = args.getString("dy")?.toFloat()
        assumeTrue("Pass -e dx and -e dy to swipe", dx != null && dy != null)
        val fingers = args.getString("fingers")?.toInt() ?: 3
        val startX = args.getString("x")?.toFloat() ?: 300f
        val startY = args.getString("y")?.toFloat() ?: 1200f
        val steps = args.getString("steps")?.toInt() ?: 15
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val down = SystemClock.uptimeMillis()
        val properties = Array(fingers) { MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        fun coords(progress: Float) = Array(fingers) { finger ->
            MotionEvent.PointerCoords().apply {
                x = startX + finger * 160f + dx!! * progress
                y = startY + dy!! * progress
                pressure = 1f
                size = 1f
            }
        }
        fun send(action: Int, count: Int, progress: Float, time: Long) {
            val event = MotionEvent.obtain(
                down, time, action, count, properties.copyOf(count).requireNoNulls(), coords(progress).copyOf(count).requireNoNulls(),
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
            )
            check(automation.injectInputEvent(event, true)) { "The phone refused the event" }
            event.recycle()
        }
        var time = down
        send(MotionEvent.ACTION_DOWN, 1, 0f, time)
        for (finger in 1 until fingers) {
            time += 10
            send(MotionEvent.ACTION_POINTER_DOWN or (finger shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), finger + 1, 0f, time)
        }
        for (step in 1..steps) {
            time += 16
            SystemClock.sleep(16)
            send(MotionEvent.ACTION_MOVE, fingers, step / steps.toFloat(), time)
        }
        for (finger in fingers - 1 downTo 1) {
            time += 10
            send(MotionEvent.ACTION_POINTER_UP or (finger shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), finger + 1, 1f, time)
        }
        send(MotionEvent.ACTION_UP, 1, 1f, time + 10)
    }
}
