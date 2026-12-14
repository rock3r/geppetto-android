// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.gesture

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Puts a test picture on the phone's clipboard, as a copy in another app would. It runs only when
 * asked:
 *
 *     adb shell am instrument -w -e copy picture -e class dev.sebastiano.geppetto.gesture.CopyPicture \
 *         dev.sebastiano.geppetto.gesture.test/androidx.test.runner.AndroidJUnitRunner
 *
 * The picture is 320 × 200 pixels: orange, with a blue square in the top-left corner.
 */
@RunWith(AndroidJUnit4::class)
class CopyPicture {
    @Test
    fun copy() {
        assumeTrue("Pass -e copy picture to copy", InstrumentationRegistry.getArguments().getString("copy") == "picture")
        val context = InstrumentationRegistry.getInstrumentation().context
        val clip = ClipData.newUri(context.contentResolver, "Geppetto test picture", PictureProvider.URI)
        val done = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
            done.countDown()
        }
        done.await()
        // Stay alive while the app under test reads the picture: pass -e hold 0 to end at once.
        Thread.sleep((InstrumentationRegistry.getArguments().getString("hold")?.toLong() ?: 5) * 1000)
    }
}

/**
 * Shares the test picture with Geppetto, as the share sheet would. It runs only when asked:
 *
 *     adb shell am instrument -w -e share picture -e class dev.sebastiano.geppetto.gesture.SharePicture \
 *         dev.sebastiano.geppetto.gesture.test/androidx.test.runner.AndroidJUnitRunner
 */
@RunWith(AndroidJUnit4::class)
class SharePicture {
    @Test
    fun share() {
        assumeTrue("Pass -e share picture to share", InstrumentationRegistry.getArguments().getString("share") == "picture")
        val context = InstrumentationRegistry.getInstrumentation().context
        val target = InstrumentationRegistry.getArguments().getString("package") ?: "dev.sebastiano.geppetto.debug"
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            setPackage(target)
            putExtra(Intent.EXTRA_STREAM, PictureProvider.URI)
            clipData = ClipData.newRawUri(PictureProvider.NAME, PictureProvider.URI)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        // Stay alive while Geppetto reads the picture's name.
        Thread.sleep((InstrumentationRegistry.getArguments().getString("hold")?.toLong() ?: 5) * 1000)
    }
}
