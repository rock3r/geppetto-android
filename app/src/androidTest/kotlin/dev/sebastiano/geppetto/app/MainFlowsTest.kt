// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import dev.sebastiano.geppetto.app.data.PointerMode
import dev.sebastiano.geppetto.app.helper.FakeHelper
import dev.sebastiano.geppetto.app.helper.HelperProbe
import dev.sebastiano.geppetto.session.testing.ScriptedMac
import java.io.File
import java.net.ServerSocket
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

/** End-to-end UI flows against an in-process scripted Mac over loopback TCP and UDP. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class MainFlowsTest {
    @get:Rule(order = 0)
    val notifications: GrantPermissionRule = if (Build.VERSION.SDK_INT >= 33) {
        GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
    } else {
        GrantPermissionRule.grant()
    }

    @get:Rule(order = 0)
    val test = TestName()

    @get:Rule(order = 1)
    val stage = ScriptedStage()

    @get:Rule(order = 2)
    val compose = createAndroidComposeRule<MainActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private fun text(@StringRes id: Int, vararg args: Any): String = context.getString(id, *args)

    private fun plural(@PluralsRes id: Int, quantity: Int, vararg args: Any): String =
        context.resources.getQuantityString(id, quantity, *args)

    private fun screenshot(): Bitmap? =
        instrumentation.uiAutomation.takeScreenshot()?.copy(Bitmap.Config.ARGB_8888, false)

    private fun keepScreenshot() {
        val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        runCatching {
            File(folder).mkdirs()
            File(folder, "${test.methodName}.png").outputStream().use { screenshot()?.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun awaitRecord(
        what: String,
        details: () -> String = { "" },
        condition: (ScriptedMac.Record) -> Boolean,
    ) {
        if (!stage.server.transport.latest.awaitRecord(PATIENCE.milliseconds, condition)) {
            keepScreenshot()
            throw AssertionError("Did not see $what.\n${details()}${stage.whatHappened()}")
        }
    }

    private fun awaitMacCount(minCount: Int, what: String) {
        if (!stage.server.transport.awaitMacCount(minCount, PATIENCE.milliseconds)) {
            keepScreenshot()
            throw AssertionError("Did not see $what.\n${stage.whatHappened()}")
        }
    }

    private fun awaitAcks(minCount: Int, what: String) {
        if (!stage.media.awaitAcknowledgements(minCount, PATIENCE.milliseconds)) {
            keepScreenshot()
            throw AssertionError("Did not see $what.\n${stage.whatHappened()}")
        }
    }

    private fun waitForShown(matcher: SemanticsMatcher, what: String) {
        try {
            compose.waitUntilAtLeastOneExists(matcher, PATIENCE)
        } catch (error: ComposeTimeoutException) {
            keepScreenshot()
            throw AssertionError("Did not see $what.\n${stage.whatHappened()}", error)
        }
    }

    private fun waitForGone(matcher: SemanticsMatcher, what: String) {
        try {
            compose.waitUntilDoesNotExist(matcher, PATIENCE)
        } catch (error: ComposeTimeoutException) {
            keepScreenshot()
            throw AssertionError("Still saw $what.\n${stage.whatHappened()}", error)
        }
    }

    private fun waitForExactlyOne(matcher: SemanticsMatcher, what: String) {
        try {
            compose.waitUntilExactlyOneExists(matcher, PATIENCE)
        } catch (error: ComposeTimeoutException) {
            keepScreenshot()
            throw AssertionError("Expected exactly one $what.\n${stage.whatHappened()}", error)
        }
    }

    private fun see(@StringRes id: Int, vararg args: Any) = see(text(id, *args))

    private fun see(label: String) {
        waitForShown(hasText(label), "“$label”")
    }

    private fun tap(@StringRes id: Int, vararg args: Any) {
        val label = text(id, *args)
        val button = (hasText(label) or hasContentDescription(label)) and hasClickAction() and isEnabled()
        waitForExactlyOne(button, "“$label”")
        compose.waitForIdle()
        runCatching { compose.onNode(button).performScrollTo() }
        compose.onNode(button).performClick()
    }

    private fun tapSheetAction(@StringRes id: Int, sheetTitle: String) {
        val label = text(id)
        val button = (hasText(label) or hasContentDescription(label)) and hasClickAction() and isEnabled()
        waitForShown(button, "“$label”")
        compose.waitForIdle()
        compose.onNode(button).performSemanticsAction(SemanticsActions.OnClick)
        waitForGone(hasText(sheetTitle), "sheet “$sheetTitle”")
    }

    private fun type(@StringRes label: Int, value: String) {
        val field = hasText(text(label)) and hasSetTextAction()
        waitForShown(field, "field “${text(label)}”")
        compose.onNode(field).performTextReplacement(value)
    }

    private fun typeCode(code: String) {
        type(R.string.pair_code, code)
        compose.onNode(hasText(text(R.string.pair_code)) and hasSetTextAction()).performImeAction()
    }

    private fun signIn(password: String = ScriptedStage.PASSWORD, expectMac: String = ScriptedStage.MAC) {
        val title = text(R.string.sign_in_title, expectMac)
        val macButton = hasText(expectMac) and hasClickAction()
        waitForShown(macButton, "“$expectMac”")
        compose.waitForIdle()
        compose.onNode(macButton).performSemanticsAction(SemanticsActions.OnClick)
        waitForShown(hasText(title), "“$title”")
        type(R.string.user_name, ScriptedStage.USER)
        type(R.string.password, password)
        tapSheetAction(R.string.connect, title)
    }

    private fun addAndSignIn(password: String = ScriptedStage.PASSWORD) {
        tap(R.string.add_mac)
        waitForShown(hasText(text(R.string.mac_address)), "address field")
        type(R.string.mac_address, ScriptedStage.HOST)
        type(R.string.mac_name, ScriptedStage.MAC)
        type(R.string.mac_user, ScriptedStage.USER)
        type(R.string.mac_port, stage.server.port.toString())
        tapSheetAction(R.string.save, text(R.string.mac_port))
        signIn(password)
    }

    private fun startAndSignIn(
        options: ScriptedMac.Options = ScriptedMac.Options(),
        script: (ScriptedMac.HighPerformanceScript) -> ScriptedMac.HighPerformanceScript = { it },
    ) {
        stage.startMac(options, script)
        stage.saveMac()
        signIn()
    }

    private fun endsWith(
        @StringRes expected: Int,
        vararg args: Any,
        options: ScriptedMac.Options = ScriptedMac.Options(),
        script: (ScriptedMac.HighPerformanceScript) -> ScriptedMac.HighPerformanceScript = { it },
    ) {
        startAndSignIn(options, script)
        see(expected, *args)
        tap(R.string.action_back_to_macs)
        see(ScriptedStage.MAC)
    }

    private fun seePicture(baseAcks: Int = 0) {
        val deadline = SystemClock.elapsedRealtime() + PATIENCE
        var remaining = deadline - SystemClock.elapsedRealtime()
        if (remaining <= 0L || !stage.media.awaitAcknowledgements(baseAcks + 1, remaining.milliseconds)) {
            keepScreenshot()
            throw AssertionError("Did not see an acknowledged decoded frame.\n${stage.whatHappened()}")
        }
        while (true) {
            compose.waitForIdle()
            val shot = screenshot()
            if (shot != null && isOrangeOverBlue(shot)) return
            dismissAndroidsOwnMessage()
            val current = stage.media.acknowledgements.size
            remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0L) break
            stage.media.awaitAcknowledgements(current + 1, remaining.milliseconds)
        }
        keepScreenshot()
        throw AssertionError("Did not see orange over blue.\n${stage.whatHappened()}")
    }

    private fun isOrangeOverBlue(bitmap: Bitmap): Boolean {
        val x = bitmap.width / 8
        val upper = bitmap.getPixel(x, bitmap.height * 3 / 8)
        val lower = bitmap.getPixel(x, bitmap.height * 5 / 8)
        return matches(upper, ORANGE) && matches(lower, BLUE)
    }

    private fun matches(actual: Int, expected: Int): Boolean =
        abs(Color.red(actual) - Color.red(expected)) < 40 &&
            abs(Color.green(actual) - Color.green(expected)) < 40 &&
            abs(Color.blue(actual) - Color.blue(expected)) < 40

    private fun injectKey(action: Int, keyCode: Int, downTime: Long, eventTime: Long, metaState: Int = 0) {
        val event = KeyEvent(
            downTime, eventTime, action, keyCode, 0, metaState,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD,
        )
        instrumentation.uiAutomation.injectInputEvent(event, true)
    }

    private fun press(keyCode: Int, metaState: Int = 0) {
        val now = SystemClock.uptimeMillis()
        injectKey(KeyEvent.ACTION_DOWN, keyCode, now, now, metaState)
        injectKey(KeyEvent.ACTION_UP, keyCode, now, now, metaState)
    }

    private fun buttonsOnTheMac(): List<Int> =
        stage.server.transport.latest.record { r ->
            r.messages.filterIsInstance<ScriptedMac.Received.Pointer>().map { it.mask }
        }

    private fun textFromRecord(record: ScriptedMac.Record): String {
        val builder = StringBuilder()
        for (message in record.messages) {
            if (message is ScriptedMac.Received.Key && message.isDown) {
                when (message.keysym) {
                    0xff08u -> if (builder.isNotEmpty()) builder.deleteCharAt(builder.lastIndex)
                    0x20u -> builder.append(' ')
                    in 0x21u..0x7eu -> builder.append(message.keysym.toInt().toChar())
                }
            }
        }
        return builder.toString()
    }

    private fun pressedKeys(record: ScriptedMac.Record): List<UInt> =
        record.messages.filterIsInstance<ScriptedMac.Received.Key>().filter { it.isDown }.map { it.keysym }

    private fun heldKeys(record: ScriptedMac.Record): Set<UInt> {
        val held = LinkedHashSet<UInt>()
        for (message in record.messages) {
            if (message is ScriptedMac.Received.Key) {
                if (message.isDown) held.add(message.keysym) else held.remove(message.keysym)
            }
        }
        return held
    }

    @Test
    fun addAMacAndSignInAfterAWrongPassword() {
        stage.startMac(ScriptedMac.Options(securityTypes = listOf(30, 33, 35, 36)))
        addAndSignIn(password = "wrong")
        see(R.string.ended_bad_credentials)

        tap(R.string.action_sign_in_again)
        val signInTitle = text(R.string.sign_in_title, ScriptedStage.MAC)
        see(R.string.sign_in_refused)
        type(R.string.password, ScriptedStage.PASSWORD)
        tapSheetAction(R.string.connect, signInTitle)

        seePicture()
        awaitAcks(1, "acknowledged decoded pictures")
        assertTrue(stage.graph.macStore.macs.value.single().provedItself)

        tap(R.string.controls_show)
        tap(R.string.disconnect)
        see(ScriptedStage.MAC)
        awaitRecord("viewer closed") { it.viewerClosed }
    }

    @Test
    fun aLostConnectionComesBack() {
        startAndSignIn()
        seePicture()
        stage.media.sendsMedia = false
        stage.media.stopMedia()
        see(R.string.stage_reconnecting)

        stage.media.sendsMedia = true
        awaitMacCount(2, "reconnecting Mac")
        val shown = stage.media.acknowledgements.size
        // Keep Compose pumping frames so RemoteSurface attaches to the reconnected session
        // before blocking on the acknowledgement condition variable.
        waitForGone(hasText(text(R.string.stage_reconnecting)), "reconnecting stage")
        awaitAcks(shown + 1, "pictures after reconnecting")
        seePicture(baseAcks = shown)
    }

    @Test
    fun aHardwareKeyboardReachesTheControls() {
        startAndSignIn()
        seePicture()

        press(KeyEvent.KEYCODE_A)
        awaitRecord("A released") { r -> r.messages.any { it == ScriptedMac.Received.Key('a'.code.toUInt(), false) } }

        val ctrlMeta = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        val now = SystemClock.uptimeMillis()
        injectKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CTRL_LEFT, now, now, ctrlMeta)
        injectKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_C, now, now, ctrlMeta)
        injectKey(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_CTRL_LEFT, now, now, 0)
        injectKey(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_C, now, now, 0)
        awaitRecord("C released") { r -> r.messages.any { it == ScriptedMac.Received.Key('c'.code.toUInt(), false) } }

        val ctrlShiftMeta = ctrlMeta or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        val combo = SystemClock.uptimeMillis()
        injectKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CTRL_LEFT, combo, combo, ctrlMeta)
        injectKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT, combo, combo, ctrlShiftMeta)
        injectKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE, combo, combo, ctrlShiftMeta)
        injectKey(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE, combo, combo, ctrlShiftMeta)
        injectKey(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT, combo, combo, ctrlMeta)
        injectKey(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_CTRL_LEFT, combo, combo, 0)

        val keyboardControl = (
            hasText(text(R.string.controls_keyboard)) or
                hasContentDescription(text(R.string.controls_keyboard)) or
                hasText(text(R.string.controls_hide_keyboard)) or
                hasContentDescription(text(R.string.controls_hide_keyboard))
            )
        waitForShown(keyboardControl and isFocused(), "keyboard control focused")

        press(KeyEvent.KEYCODE_TAB)
        val shortcutsControl = hasText(text(R.string.controls_shortcuts)) or
            hasContentDescription(text(R.string.controls_shortcuts))
        waitForShown(shortcutsControl and isFocused(), "shortcuts control focused")

        press(KeyEvent.KEYCODE_ESCAPE)
        waitForGone(shortcutsControl, "shortcuts control closed")

        press(KeyEvent.KEYCODE_B)
        awaitRecord("B released") { r -> r.messages.any { it == ScriptedMac.Received.Key('b'.code.toUInt(), false) } }

        stage.server.transport.latest.record { r ->
            assertEquals(
                listOf('a'.code.toUInt(), 0xffe3u, 'c'.code.toUInt(), 0xffe3u, 0xffe1u, 'b'.code.toUInt()),
                pressedKeys(r),
            )
            assertTrue(heldKeys(r).isEmpty())
        }
    }

    @Test
    fun fastTypingWithCapitalsLosesNothing() {
        startAndSignIn()
        seePicture()
        press(KeyEvent.KEYCODE_X)
        awaitRecord("x") { r -> textFromRecord(r) == "x" }
        instrumentation.uiAutomation.executeShellCommand("input text Geppetto%sHelper%sGeppetto%sHelper").close()
        val expected = "xGeppetto Helper Geppetto Helper"
        awaitRecord(expected, { "Saw: ${stage.server.transport.latest.record(::textFromRecord)}\n" }) { r ->
            textFromRecord(r).equals(expected, ignoreCase = true)
        }
    }

    @Test
    fun onlyAHeldKeyRepeats() {
        startAndSignIn()
        seePicture()
        press(KeyEvent.KEYCODE_X)
        awaitRecord("x") { r -> textFromRecord(r) == "x" }

        val downTime = SystemClock.uptimeMillis()
        injectKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A, downTime, downTime)
        awaitRecord("the A down on the Mac") { r ->
            r.messages.any { it == ScriptedMac.Received.Key('a'.code.toUInt(), true) }
        }
        compose.mainClock.advanceTimeBy(1_000L)
        compose.waitForIdle()
        injectKey(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_A, downTime, downTime + 1_000L)

        press(KeyEvent.KEYCODE_B)
        awaitRecord("one a on the Mac", { "Saw: ${stage.server.transport.latest.record(::textFromRecord)}\n" }) { r ->
            textFromRecord(r) == "xab"
        }
    }

    @Test
    fun everyBackspaceDeletesAndIsLetGo() {
        startAndSignIn()
        seePicture()
        press(KeyEvent.KEYCODE_X)
        awaitRecord("x") { r -> textFromRecord(r) == "x" }
        press(KeyEvent.KEYCODE_Y)
        awaitRecord("xy") { r -> textFromRecord(r) == "xy" }
        press(KeyEvent.KEYCODE_Z)
        awaitRecord("xyz") { r -> textFromRecord(r) == "xyz" }

        press(KeyEvent.KEYCODE_DEL)
        press(KeyEvent.KEYCODE_DEL)
        awaitRecord("x after two backspaces") { r ->
            textFromRecord(r) == "x" && heldKeys(r).isEmpty()
        }
    }

    @Test
    fun aScreenReaderCanClickAndOpenTheControls() {
        startAndSignIn()
        seePicture()
        val picture = hasContentDescription(text(R.string.picture_description, ScriptedStage.MAC))
        compose.onNode(picture).performSemanticsAction(SemanticsActions.OnClick)
        awaitRecord("click and release on the Mac") { r ->
            val buttons = r.messages.filterIsInstance<ScriptedMac.Received.Pointer>().map { it.mask }
            1 in buttons && 0 in buttons
        }

        val openControls = text(R.string.controls_show)
        val action = compose.onNode(picture)
            .fetchSemanticsNode()
            .config[SemanticsActions.CustomActions]
            .first { it.label == openControls }
        compose.runOnUiThread { action.action() }
        waitForShown(
            hasText(text(R.string.disconnect)) or hasContentDescription(text(R.string.disconnect)),
            "disconnect control",
        )
    }

    @Test
    fun aTrackpadTapFirstShowsThePointer() {
        stage.graph.settings.setPointerMode(PointerMode.Trackpad)
        startAndSignIn()
        seePicture()
        val picture = compose.onNode(hasContentDescription(text(R.string.picture_description, ScriptedStage.MAC)))
        picture.performTouchInput { click() }
        awaitRecord("the pointer in the middle of the Mac's screen") { r ->
            r.messages.filterIsInstance<ScriptedMac.Received.Pointer>().any { it.x == 360 && it.y == 640 }
        }
        compose.mainClock.advanceTimeBy(1_000L)
        compose.waitForIdle()
        assertTrue(buttonsOnTheMac().all { it == 0 })

        picture.performTouchInput { click() }
        compose.mainClock.advanceTimeBy(1_000L)
        compose.waitForIdle()
        awaitRecord("a click on the Mac") { r ->
            r.messages.filterIsInstance<ScriptedMac.Received.Pointer>().any { it.mask == 1 }
        }
        val clicks = stage.server.transport.latest.record { r ->
            r.messages.filterIsInstance<ScriptedMac.Received.Pointer>().filter { it.mask == 1 }
        }
        assertEquals(360 to 640, clicks.first().x to clicks.first().y)
        assertEquals(1, buttonsOnTheMac().count { it == 1 })
    }

    @Test
    fun pairWithTheHelperAfterAWrongCode() {
        val helper = stage.use(FakeHelper("123456", ScriptedStage.ADDRESS, HelperProbe.PORTS.first(), version = "99.0"))
        startAndSignIn()
        see(R.string.setup_pair)
        typeCode("654321")
        see(plural(R.plurals.pair_wrong_code, 2, 2))
        typeCode("123456")
        waitForShown(hasContentDescription(text(R.string.island_connected)), "helper connected island")
        assertEquals(helper.id, stage.graph.helperStore.helpers().single().id)
    }

    @Test
    fun someoneElseIsUsingTheMac() {
        startAndSignIn(ScriptedMac.Options(consoleUser = "Ada"))
        see(R.string.someone_title, "Ada")
        tap(R.string.someone_own_session)
        seePicture()
    }

    @Test
    fun aComputerThatIsNotAMac() {
        endsWith(R.string.ended_not_a_mac, options = ScriptedMac.Options(version = "RFB 003.008\n"))
    }

    @Test
    fun aMacWithoutHighPerformanceMode() {
        endsWith(R.string.ended_no_high_performance, options = ScriptedMac.Options(virtualDisplays = 0))
    }

    @Test
    fun aMacThatIsTooOld() {
        endsWith(R.string.ended_unsupported_server, options = ScriptedMac.Options(answersInPlainForm = true))
    }

    @Test
    fun aMacThatRefuses() {
        endsWith(
            R.string.ended_refused_by_mac,
            "Too many viewers",
            options = ScriptedMac.Options(refusal = "Too many viewers"),
        )
    }

    @Test
    fun aMacThatAnotherDeviceUses() {
        endsWith(
            R.string.ended_held_by_another_viewer,
            script = { it.copy(refusedOffers = mapOf(0 to (1u to 1u))) },
        )
    }

    @Test
    fun aMacWhosePortsAreTaken() {
        endsWith(
            R.string.ended_mac_ports_taken,
            script = { it.copy(refusedOffers = mapOf(0 to (2u to 0u))) },
        )
    }

    @Test
    fun aMacThatRefusesForAnUnknownReason() {
        endsWith(
            R.string.ended_media_refused,
            script = { it.copy(refusedOffers = mapOf(0 to (9u to 9u))) },
        )
    }

    @Test
    fun aFirewallThatBlocksThePictures() {
        stage.startMac()
        stage.media.sendsMedia = false
        stage.saveMac()
        signIn()
        see(R.string.ended_pictures_blocked)
        see(R.string.action_try_again)
    }

    @Test
    fun aMacThatIsNotThere() {
        val closedPort = ServerSocket(0).use { it.localPort }
        stage.saveMac(port = closedPort)
        signIn()
        see(R.string.ended_unreachable)
        see(R.string.action_back_to_macs)
    }

    private companion object {
        const val PATIENCE = 60_000L
        val ORANGE = Color.rgb(0xff, 0x77, 0x00)
        val BLUE = Color.rgb(0x00, 0x44, 0xcc)
    }
}
