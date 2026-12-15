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
 * Puts a test picture, a picture over the Mac's limit with a caption (`-e copy big`), rich text
 * (`-e copy html`) or a text marked sensitive (`-e copy secret`)
 * on the phone's clipboard, as a copy in
 * another app would. It runs only when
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
        val what = InstrumentationRegistry.getArguments().getString("copy")
        assumeTrue("Pass -e copy picture, big, html or secret to copy", what in setOf("picture", "big", "html", "secret"))
        val context = InstrumentationRegistry.getInstrumentation().context
        val clip = if (what == "html") {
            ClipData.newHtmlText("Geppetto test text", "Geppetto bold test", "<p>Geppetto <b>bold</b> test</p>")
        } else if (what == "secret") {
            // Marked sensitive, as a password manager marks a copied password.
            ClipData.newPlainText("Geppetto test secret", "geppetto-not-a-real-secret").apply {
                description.extras = android.os.PersistableBundle().apply { putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true) }
            }
        } else if (what == "big") {
            // A picture over the Mac's limit, with text next to it.
            ClipData("Geppetto big picture", arrayOf("image/png", "text/plain"), ClipData.Item("Geppetto big picture caption", null, null, PictureProvider.BIG_URI))
        } else {
            ClipData.newUri(context.contentResolver, "Geppetto test picture", PictureProvider.URI)
        }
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

/**
 * Prints what the phone's clipboard holds, with the shell's right to read it in the background.
 * It runs only when asked:
 *
 *     adb shell am instrument -w -e read clipboard -e class dev.sebastiano.geppetto.gesture.ReadClipboard \
 *         dev.sebastiano.geppetto.gesture.test/androidx.test.runner.AndroidJUnitRunner
 */
@RunWith(AndroidJUnit4::class)
class ReadClipboard {
    @Test
    fun read() {
        assumeTrue("Pass -e read clipboard to read", InstrumentationRegistry.getArguments().getString("read") == "clipboard")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        automation.adoptShellPermissionIdentity("android.permission.READ_CLIPBOARD_IN_BACKGROUND")
        try {
            val lines = mutableListOf<String>()
            val done = CountDownLatch(1)
            Handler(Looper.getMainLooper()).post {
                val clipboard = instrumentation.context.getSystemService(ClipboardManager::class.java)
                val clip = clipboard.primaryClip
                if (clip == null) {
                    lines += "clipboard: empty or unreadable"
                } else {
                    lines += "types: " + (0 until clip.description.mimeTypeCount).joinToString { clip.description.getMimeType(it) }
                    for (index in 0 until clip.itemCount) {
                        val item = clip.getItemAt(index)
                        lines += "item $index text: ${item.text}"
                        lines += "item $index html: ${item.htmlText}"
                        lines += "item $index uri: ${item.uri}"
                    }
                }
                done.countDown()
            }
            done.await()
            instrumentation.sendStatus(0, android.os.Bundle().apply { putString("stream", lines.joinToString("\n", postfix = "\n")) })
        } finally {
            automation.dropShellPermissionIdentity()
        }
    }
}
