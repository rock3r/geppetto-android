// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app

import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry

/**
 * Taps away a message of Android itself that covers the app: how to leave full screen, which a new device shows
 * once, or that some other app does not respond, which happens on a slow emulator.
 */
internal fun dismissAndroidsOwnMessage() {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val window = instrumentation.uiAutomation.rootInActiveWindow ?: return
    if (window.packageName == instrumentation.targetContext.packageName) return
    listOf("android:id/ok", "com.android.systemui:id/ok", "android:id/aerr_wait")
        .firstNotNullOfOrNull { window.findAccessibilityNodeInfosByViewId(it).firstOrNull() }
        ?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
}
