// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app

import android.app.ActivityManager
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The service that keeps a session open in the background. */
@RunWith(AndroidJUnit4::class)
class SessionServiceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val keepAlive get() = context.graph.sessionKeepAlive

    /** Android stops the whole app if its service ends before it showed its notification. */
    @Test
    fun aSessionCanEndAsSoonAsItStarts() = whileInFront { scenario ->
        repeat(3) {
            scenario.onActivity {
                keepAlive.start("Mac")
                keepAlive.stop()
            }
        }
        waitUntilRunning(false)
    }

    @Test
    fun theLastWordCounts() = whileInFront { scenario ->
        scenario.onActivity {
            keepAlive.start("Mac")
            keepAlive.stop()
            keepAlive.start("Mac")
        }
        waitUntilRunning(true)
        scenario.onActivity { keepAlive.stop() }
        waitUntilRunning(false)
    }

    private fun whileInFront(test: (ActivityScenario<MainActivity>) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use(test)
    }

    private fun waitUntilRunning(expected: Boolean) {
        // Long enough for Android to stop the app, had it a reason to.
        Thread.sleep(2_000)
        val end = System.currentTimeMillis() + 20_000
        while (isServiceThere() != expected && System.currentTimeMillis() < end) Thread.sleep(100)
        assertEquals("the service is there", expected, isServiceThere())
        assertTrue("the service is in the foreground", keepAlive.isRunning == expected)
    }

    @Suppress("DEPRECATION") // For the app's own services it still answers.
    private fun isServiceThere() =
        context.getSystemService(ActivityManager::class.java).getRunningServices(10).any { it.service.className.endsWith(".SessionService") }
}
