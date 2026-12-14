// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.debug

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent

/**
 * Debug builds only: puts text on the phone's clipboard, so a test can check that Geppetto sends it
 * to the Mac. `adb shell am broadcast -n <package>/dev.sebastiano.geppetto.app.debug.SetClipboardReceiver --es text "…"`
 */
class SetClipboardReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val text = intent.getStringExtra("text") ?: return
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("test", text))
    }
}
