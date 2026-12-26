// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app

import android.content.Intent
import android.graphics.Bitmap
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckPreset
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResult.AccessibilityCheckResultType
import com.google.android.apps.common.testing.accessibility.framework.Parameters
import com.google.android.apps.common.testing.accessibility.framework.checks.TextContrastCheck
import com.google.android.apps.common.testing.accessibility.framework.uielement.AccessibilityHierarchyAndroid
import com.google.android.apps.common.testing.accessibility.framework.uielement.ViewHierarchyElement
import com.google.android.apps.common.testing.accessibility.framework.utils.contrast.BitmapImage
import dev.sebastiano.geppetto.app.debug.GalleryActivity
import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Google's accessibility checks (names, sizes of touch targets, contrast) on the screens of the debug gallery.
 * It also logs what a screen reader gets, with the tag "A11y".
 */
@RunWith(Parameterized::class)
class AccessibilityTest(private val scene: String) {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun passesTheChecks() {
        val context = instrumentation.targetContext
        context.startActivity(
            Intent(context, GalleryActivity::class.java).putExtra("scene", scene)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        Thread.sleep(SETTLE)
        describe(waitForWindow(), 0)

        // On a slow computer, colors can still be on their way to their final ones. A real problem stays.
        val problems = generateSequence(problems()) { Thread.sleep(SETTLE); problems() }.take(LOOKS).let { looks -> looks.firstOrNull { it.isEmpty() } ?: problems() }
        for (problem in problems) Log.i("A11y", "$scene PROBLEM $problem")
        assertEquals("", problems.joinToString("\n"))
    }

    private fun problems(): List<String> {
        val context = instrumentation.targetContext
        val root = waitForWindow()
        val picture = instrumentation.uiAutomation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false)
        val hierarchy = AccessibilityHierarchyAndroid.newBuilder(root, context).build()
        val parameters = Parameters().apply { putScreenCapture(BitmapImage(picture)) }
        return AccessibilityCheckPreset.getAccessibilityHierarchyChecksForPreset(AccessibilityCheckPreset.LATEST)
            .flatMap { it.runCheckOnHierarchy(hierarchy, null, parameters) }
            .filter { it.type == AccessibilityCheckResultType.ERROR || it.type == AccessibilityCheckResultType.WARNING }
            // Material's own: the area above a sheet, which closes it. Back does the same.
            .filterNot { it.element?.contentDescription?.toString() == closeSheet }
            // Buttons that cannot be used now are pale on purpose.
            .filterNot { it.sourceCheckClass == TextContrastCheck::class.java && isDisabled(it.element) }
            // Text that scrolls and is cut off at the bottom of the screen, behind Android's own buttons.
            .filterNot { it.sourceCheckClass == TextContrastCheck::class.java && isCutOff(it.element, picture.height) }
            .map { result ->
                val element = result.element
                "${result.type} ${result.sourceCheckClass.simpleName}: ${result.getMessage(Locale.ENGLISH)} " +
                    "[${element?.text ?: element?.contentDescription} ${element?.boundsInScreen?.toShortString()}]"
            }
    }

    /** On a slow computer, or just after a change of theme, the window can take longer. */
    private fun waitForWindow(): AccessibilityNodeInfo {
        val automation = instrumentation.uiAutomation
        repeat(TRIES) {
            automation.rootInActiveWindow?.takeIf { it.packageName == instrumentation.targetContext.packageName }?.let { return it }
            dismissAndroidsOwnMessage()
            Thread.sleep(500)
        }
        InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?.let { folder ->
            File(folder).mkdirs()
            File(folder, "accessibility-$scene.png").outputStream().use { automation.takeScreenshot()?.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val other = automation.rootInActiveWindow
        val texts = generateSequence(listOfNotNull(other)) { nodes -> nodes.flatMap { node -> (0 until node.childCount).mapNotNull(node::getChild) }.ifEmpty { null } }
            .flatten().mapNotNull { it.text }.toList()
        error("The app is not in front. In front is ${other?.packageName}, which says $texts")
    }

    private val closeSheet = instrumentation.targetContext.getString(androidx.compose.ui.R.string.close_sheet)

    private fun isDisabled(element: ViewHierarchyElement?): Boolean =
        generateSequence(element) { it.parentView }.any { !it.isEnabled }

    private fun isCutOff(element: ViewHierarchyElement?, screenHeight: Int): Boolean =
        element != null && element.boundsInScreen.bottom >= screenHeight && generateSequence(element) { it.parentView }.any { it.isScrollable == true }

    private fun describe(node: AccessibilityNodeInfo, depth: Int) {
        val said = listOfNotNull(node.contentDescription ?: node.text, node.stateDescription, node.extras.getCharSequence("AccessibilityNodeInfo.roleDescription"))
        val flags = listOfNotNull(
            "clickable".takeIf { node.isClickable }, "focusable".takeIf { node.isFocusable }, "heading".takeIf { node.isHeading },
            "checkable".takeIf { node.isCheckable }, "scrolls".takeIf { node.isScrollable }, "live".takeIf { node.liveRegion != 0 },
            "disabled".takeIf { !node.isEnabled },
        )
        if (said.isNotEmpty() || flags.isNotEmpty()) {
            Log.i("A11y", "$scene ${"  ".repeat(depth)}${node.className?.toString()?.substringAfterLast('.')} $said $flags")
        }
        for (index in 0 until node.childCount) node.getChild(index)?.let { describe(it, depth + 1) }
    }

    companion object {
        private const val SETTLE = 2_500L
        private const val TRIES = 40
        private const val LOOKS = 3

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun scenes() = listOf(
            "list", "empty", "shared", "vpn", "found", "sign-in", "add", "edit", "settings", "settings-tailnet", "tailnet", "tailnet-refused", "tailnet-key", "report", "connecting", "reconnecting",
            "ended", "unsupported", "decoder-failed", "someone", "session", "helper-offer", "helper-copy", "helper-open", "helper-pair",
            "helper-no-code", "helper-ask", "helper-update", "helper-refused",
        )
    }
}
