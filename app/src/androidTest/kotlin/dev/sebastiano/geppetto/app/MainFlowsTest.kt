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
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import dev.sebastiano.geppetto.app.ScriptedStage.Companion.HOST
import dev.sebastiano.geppetto.app.ScriptedStage.Companion.MAC
import dev.sebastiano.geppetto.app.ScriptedStage.Companion.PASSWORD
import dev.sebastiano.geppetto.app.ScriptedStage.Companion.USER
import dev.sebastiano.geppetto.app.data.PointerMode
import dev.sebastiano.geppetto.app.helper.FakeHelper
import dev.sebastiano.geppetto.app.helper.HelperProbe
import dev.sebastiano.geppetto.session.testing.ScriptedMac
import dev.sebastiano.geppetto.session.testing.ScriptedMediaPath
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

/** What people do with Geppetto, from the Mac list to the picture, with a scripted Mac (see [ScriptedStage]). */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class MainFlowsTest {
    @get:Rule(order = 0)
    val notifications: GrantPermissionRule =
        if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else GrantPermissionRule.grant()

    @get:Rule(order = 0)
    val test = TestName()

    @get:Rule(order = 1)
    val stage = ScriptedStage()

    @get:Rule(order = 2)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun addAMacAndSignInAfterAWrongPassword() {
        // With SRP, the login of a real Mac.
        stage.startMac(ScriptedMac.Options(securityTypes = listOf(30, 33, 35, 36)))
        tap(R.string.add_mac)
        type(R.string.mac_address, HOST)
        type(R.string.mac_name, MAC)
        type(R.string.mac_port, stage.server.port.toString())
        tapUntil(R.string.save, "the sheet for a new Mac to close") { !isShown(hasText(text(R.string.mac_port))) }

        signIn("wrong")
        see(R.string.ended_bad_credentials)
        tap(R.string.action_sign_in_again)
        see(R.string.sign_in_refused)
        type(R.string.password, PASSWORD)
        connect()

        seePicture()
        waitFor("the Mac to hear that its pictures are shown") { stage.media.acknowledgements.isNotEmpty() }
        assertTrue("the Mac proved itself with SRP", stage.graph.macStore.macs.value.single().provedItself)

        tap(R.string.controls_show)
        tap(R.string.disconnect)
        see(MAC)
        waitFor("the Mac to be free again") { stage.server.transport.latest.record { it.viewerClosed } }
    }

    @Test
    fun aLostConnectionComesBack() {
        stage.startMac()
        stage.saveMac()
        signIn()
        seePicture()

        stage.media.sendsMedia = false
        stage.media.stopMedia()
        see(R.string.stage_reconnecting)
        stage.media.sendsMedia = true

        waitFor("a second connection to the Mac") { stage.server.transport.macs.size > 1 }
        val shown = stage.media.acknowledgements.size
        waitFor("new pictures to be shown") { stage.media.acknowledgements.size > shown }
        seePicture()
    }

    /** Every key goes to the Mac but one, which gives the keyboard to Geppetto's own controls. */
    @Test
    fun aHardwareKeyboardReachesTheControls() {
        stage.startMac()
        stage.saveMac()
        signIn()
        seePicture()
        press(KeyEvent.KEYCODE_A)
        waitFor("the A on the Mac") { ('a'.code.toUInt() to false) in keysOnTheMac() }

        // A shortcut, with Control let go first.
        key(KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.ACTION_DOWN)
        key(KeyEvent.KEYCODE_C, KeyEvent.ACTION_DOWN, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
        key(KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.ACTION_UP)
        key(KeyEvent.KEYCODE_C, KeyEvent.ACTION_UP)
        waitFor("Control-C on the Mac") { ('c'.code.toUInt() to false) in keysOnTheMac() }

        val controlAndShift = listOf(KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_SHIFT_LEFT)
        for (key in controlAndShift) key(key, KeyEvent.ACTION_DOWN)
        press(KeyEvent.KEYCODE_ESCAPE, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON)
        for (key in controlAndShift) key(key, KeyEvent.ACTION_UP)
        // Android may show a small bar for typing with a hardware keyboard, which counts as an open keyboard.
        waitFor("the focus on the first control") { isShown((hasText(text(R.string.controls_keyboard)) or hasText(text(R.string.controls_hide_keyboard))) and isFocused()) }
        press(KeyEvent.KEYCODE_TAB)
        waitFor("the focus on the second control") { isShown(hasText(text(R.string.controls_shortcuts)) and isFocused()) }

        press(KeyEvent.KEYCODE_ESCAPE)
        waitFor("the controls to close") { !isShown(hasText(text(R.string.controls_shortcuts))) }
        press(KeyEvent.KEYCODE_B)
        waitFor("the B on the Mac") { ('b'.code.toUInt() to false) in keysOnTheMac() }

        val keys = keysOnTheMac()
        val control = 0xffe3u
        val shift = 0xffe1u
        assertEquals("keys pressed on the Mac", listOf('a'.code.toUInt(), control, 'c'.code.toUInt(), control, shift, 'b'.code.toUInt()), keys.filter { it.second }.map { it.first })
        assertEquals("keys still held on the Mac", emptySet<UInt>(), keys.toMap().filterValues { it }.keys)
    }

    /** Letters go through the phone's keyboard, which takes a moment. A capital must not lose those on their way. */
    @Test
    fun fastTypingWithCapitalsLosesNothing() {
        stage.startMac()
        stage.saveMac()
        signIn()
        seePicture()
        // Gboard takes the first letter to open its bar, and gives it back late. Here it is only about what comes after.
        press(KeyEvent.KEYCODE_X)
        waitFor("the first letter on the Mac") { textOnTheMac() == "x" }
        val typed = "xGeppetto Helper Geppetto Helper"
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("input text ${typed.drop(1).replace(" ", "%s")}").close()
        waitFor("the text on the Mac", { "The Mac got \"${textOnTheMac()}\", from the keys ${keysOnTheMac().filter { it.second }.map { it.first.toString(16) }}.\n" }) { textOnTheMac().equals(typed, ignoreCase = true) }
    }

    /** A busy phone sees the release of a key late. That is not a key that is held. */
    @Test
    fun onlyAHeldKeyRepeats() {
        stage.startMac()
        stage.saveMac()
        signIn()
        seePicture()
        press(KeyEvent.KEYCODE_X)
        waitFor("the first letter on the Mac") { textOnTheMac() == "x" }
        key(KeyEvent.KEYCODE_A, KeyEvent.ACTION_DOWN)
        SystemClock.sleep(1_000)
        key(KeyEvent.KEYCODE_A, KeyEvent.ACTION_UP)
        press(KeyEvent.KEYCODE_B)
        waitFor("one a on the Mac", { "The Mac got \"${textOnTheMac()}\".\n" }) { textOnTheMac() == "xab" }
    }

    /** Gboard can pass on that Backspace went down, and keep that it went up. The Mac must not go on holding it. */
    @Test
    fun everyBackspaceDeletesAndIsLetGo() {
        stage.startMac()
        stage.saveMac()
        signIn()
        seePicture()
        for ((index, letter) in "xyz".withIndex()) {
            press(KeyEvent.keyCodeFromString("KEYCODE_${letter.uppercase()}"))
            waitFor("letter ${index + 1} on the Mac") { textOnTheMac() == "xyz".take(index + 1) }
        }
        repeat(2) { press(KeyEvent.KEYCODE_DEL) }
        val details = { "The Mac got ${keysOnTheMac().map { it.first.toString(16) to it.second }}.\n" }
        waitFor("two letters deleted", details) { textOnTheMac() == "x" }
        waitFor("all keys let go", details) { keysOnTheMac().toMap().values.none { it } }
    }

    /** What the keys that went down leave in an empty document. */
    private fun textOnTheMac(): String = keysOnTheMac().filter { it.second }.fold("") { text, (keysym, _) ->
        when (keysym.toInt()) {
            0xff08 -> text.dropLast(1)
            in 0x20..0x7e -> text + keysym.toInt().toChar()
            else -> text
        }
    }

    /** With TalkBack, a touch does not reach the Mac's picture. What TalkBack does there instead has to. */
    @Test
    fun aScreenReaderCanClickAndOpenTheControls() {
        stage.startMac()
        stage.saveMac()
        signIn()
        seePicture()
        val picture = compose.onNodeWithContentDescription(text(R.string.picture_description, "Stage Mac"))
        picture.performSemanticsAction(SemanticsActions.OnClick)
        waitFor("a click on the Mac") { buttonsOnTheMac().containsAll(listOf(1, 0)) }
        val open = picture.fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == text(R.string.controls_show) }
        compose.runOnUiThread { open.action() }
        see(R.string.disconnect)
    }

    /** Without a pointer in the picture, nobody could see where a trackpad tap clicks. */
    @Test
    fun aTrackpadTapFirstShowsThePointer() {
        stage.graph.settings.setPointerMode(PointerMode.Trackpad)
        stage.startMac()
        stage.saveMac()
        signIn()
        seePicture()
        val picture = compose.onNodeWithContentDescription(text(R.string.picture_description, "Stage Mac"))
        picture.performTouchInput { click() }
        waitFor("the pointer in the middle of the Mac's screen") { pointersOnTheMac().any { it.x == 640 && it.y == 360 } }
        // Longer than a tap waits for a drag that may follow it.
        Thread.sleep(1_000)
        assertTrue("the first tap did not click", buttonsOnTheMac().all { it == 0 })
        picture.performTouchInput { click() }
        waitFor("a click on the Mac") { 1 in buttonsOnTheMac() }
        assertEquals(640 to 360, pointersOnTheMac().first { it.mask == 1 }.let { it.x to it.y })
    }

    private fun buttonsOnTheMac() = pointersOnTheMac().map { it.mask }

    private fun pointersOnTheMac() = stage.server.transport.latest.record { record ->
        record.messages.filterIsInstance<ScriptedMac.Received.Pointer>()
    }

    /** Each key that the Mac got, and whether it went down. */
    private fun keysOnTheMac(): List<Pair<UInt, Boolean>> = stage.server.transport.latest.record { record ->
        record.messages.filterIsInstance<ScriptedMac.Received.Key>().map { it.keysym to it.isDown }
    }

    private fun press(keyCode: Int, modifiers: Int = 0) {
        key(keyCode, KeyEvent.ACTION_DOWN, modifiers)
        key(keyCode, KeyEvent.ACTION_UP, modifiers)
    }

    private fun key(keyCode: Int, action: Int, modifiers: Int = 0) {
        val time = SystemClock.uptimeMillis()
        val event = KeyEvent(time, time, action, keyCode, 0, modifiers, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD)
        InstrumentationRegistry.getInstrumentation().uiAutomation.injectInputEvent(event, true)
    }

    @Test
    fun pairWithTheHelperAfterAWrongCode() {
        stage.startMac()
        stage.saveMac()
        val helper = stage.use(FakeHelper("123456", ScriptedStage.ADDRESS, HelperProbe.PORTS.first(), version = "99.0"))
        signIn()

        see(R.string.setup_pair)
        typeCode("654321")
        see(context.resources.getQuantityString(R.plurals.pair_wrong_code, 2, 2))
        typeCode("123456")

        waitFor("the notice that the helper is connected") {
            compose.onAllNodes(hasContentDescription(text(R.string.island_connected))).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(helper.id, stage.graph.helperStore.helpers().single().id)
    }

    @Test
    fun someoneElseIsUsingTheMac() {
        stage.startMac(ScriptedMac.Options(consoleUser = "Ada"))
        stage.saveMac()
        signIn()
        see(text(R.string.someone_title, "Ada"))
        tap(R.string.someone_own_session)
        seePicture()
    }

    @Test
    fun aComputerThatIsNotAMac() = endsWith(R.string.ended_not_a_mac, options = ScriptedMac.Options(version = "RFB 003.008\n"))

    @Test
    fun aMacWithoutHighPerformanceMode() = endsWith(R.string.ended_no_high_performance, options = ScriptedMac.Options(virtualDisplays = 0))

    @Test
    fun aMacThatIsTooOld() = endsWith(R.string.ended_unsupported_server, options = ScriptedMac.Options(answersInPlainForm = true))

    @Test
    fun aMacThatRefuses() = endsWith(R.string.ended_refused_by_mac, "Too many viewers", options = ScriptedMac.Options(refusal = "Too many viewers"))

    @Test
    fun aMacThatAnotherDeviceUses() = endsWith(R.string.ended_held_by_another_viewer) { it.copy(refusedOffers = mapOf(0 to (1u to 1u))) }

    @Test
    fun aMacWhosePortsAreTaken() = endsWith(R.string.ended_mac_ports_taken) { it.copy(refusedOffers = mapOf(0 to (2u to 0u))) }

    @Test
    fun aMacThatRefusesForAnUnknownReason() = endsWith(R.string.ended_media_refused) { it.copy(refusedOffers = mapOf(0 to (9u to 9u))) }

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
        stage.saveMac(port = java.net.ServerSocket(0).use { it.localPort })
        signIn()
        see(R.string.ended_unreachable)
        see(R.string.action_back_to_macs)
    }

    /** Signs in to a Mac with these [options], and expects the session to end with this message. */
    private fun endsWith(
        @StringRes message: Int,
        vararg args: Any,
        options: ScriptedMac.Options = ScriptedMac.Options(),
        script: (ScriptedMac.HighPerformanceScript) -> ScriptedMac.HighPerformanceScript = { it },
    ) {
        stage.startMac(options, script)
        stage.saveMac()
        signIn()
        see(text(message, *args))
        tap(R.string.action_back_to_macs)
        see(MAC)
    }

    private fun signIn(password: String = PASSWORD) {
        see(MAC)
        tapUntil(hasText(MAC) and hasClickAction(), "the sign-in sheet") { isShown(hasText(text(R.string.sign_in_title, MAC))) }
        type(R.string.user_name, USER)
        type(R.string.password, password)
        connect()
    }

    private fun connect() = tapUntil(R.string.connect, "the sign-in sheet to close") { !isShown(hasText(text(R.string.sign_in_title, MAC))) }

    private fun tapUntil(@StringRes id: Int, what: String, done: () -> Boolean) =
        tapUntil(hasText(text(id)) and hasClickAction() and isEnabled(), what, done)

    /**
     * Taps until the result is there. A sheet or a keyboard that is still moving can hide the button or take the tap,
     * so one tap can miss. A person would tap again too.
     */
    private fun tapUntil(button: SemanticsMatcher, what: String, done: () -> Boolean) = waitFor(what) {
        val isDone = done()
        if (!isDone) {
            // Not everything scrolls, and the button can go away between the look and the tap.
            runCatching { compose.onNode(button).performScrollTo() }
            runCatching { compose.onNode(button).performClick() }
        }
        isDone
    }

    /** Whether the button is there and no animation or keyboard is moving it. */
    private fun standsStill(button: SemanticsMatcher): Boolean {
        fun place() = compose.onAllNodes(button).fetchSemanticsNodes().singleOrNull()?.boundsInWindow
        val before = place() ?: return false
        Thread.sleep(150)
        return place() == before
    }

    private fun isShown(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun text(@StringRes id: Int, vararg args: Any): String = context.getString(id, *args)

    private fun see(@StringRes id: Int) = see(text(id))

    private fun see(text: String) = waitFor("“$text”") { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    /** Taps the button that shows this text, or that a screen reader calls so. */
    private fun tap(@StringRes id: Int) {
        val button = (hasText(text(id)) or hasContentDescription(text(id))) and hasClickAction() and isEnabled()
        waitFor("the button “${text(id)}” to stand still") { standsStill(button) }
        compose.onNode(button).performClick()
    }

    private fun type(@StringRes label: Int, value: String) {
        val field = hasText(text(label)) and hasSetTextAction()
        waitFor("the field “${text(label)}”") { compose.onAllNodes(field).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(field).performTextReplacement(value)
    }

    /** The keyboard's Done key pairs too. The Pair button moves while the keyboard opens, and a tap can miss it. */
    private fun typeCode(code: String) {
        type(R.string.pair_code, code)
        compose.onNode(hasText(text(R.string.pair_code)) and hasSetTextAction()).performImeAction()
    }

    /** Waits until the film of the scripted Mac is on the phone's screen: orange above blue. */
    private fun seePicture() {
        var last = "nothing"
        waitFor("the Mac's picture on the screen", { "At the last look there was $last.\n" }) {
            // A screenshot is a lot of work for an emulator without a graphics card. It also has to draw the pictures.
            Thread.sleep(500)
            val screen = screenshot() ?: return@waitFor false
            // Off the middle, where the pointer, the white square and the cards are.
            val x = screen.width / 8
            val upper = screen.getPixel(x, screen.height * 3 / 8)
            val lower = screen.getPixel(x, screen.height * 5 / 8)
            last = "#%08x above #%08x, on a screen of %d × %d".format(upper, lower, screen.width, screen.height)
            val seen = isNear(upper, ORANGE) && isNear(lower, BLUE)
            if (!seen) dismissAndroidsOwnMessage()
            seen
        }
    }

    private fun screenshot(): Bitmap? =
        InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()?.copy(Bitmap.Config.ARGB_8888, false)

    private fun waitFor(what: String, details: () -> String = { "" }, condition: () -> Boolean) = try {
        compose.waitUntil(conditionDescription = what, timeoutMillis = PATIENCE) { condition() }
    } catch (error: ComposeTimeoutException) {
        keepScreenshot()
        throw AssertionError("Did not see $what.\n${details()}${stage.whatHappened()}", error)
    }

    /** Gradle copies this folder to app/build/outputs/connected_android_test_additional_output. */
    private fun keepScreenshot() {
        val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        runCatching {
            File(folder).mkdirs()
            File(folder, "${test.methodName}.png").outputStream().use { screenshot()?.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private companion object {
        /** Long, for a slow computer in CI. A test goes on as soon as it sees what it waits for. */
        const val PATIENCE = 60_000L
        val ORANGE = Color.rgb(0xff, 0x77, 0x00)
        val BLUE = Color.rgb(0x00, 0x44, 0xcc)

        fun isNear(color: Int, wanted: Int) = abs(Color.red(color) - Color.red(wanted)) < 40 &&
            abs(Color.green(color) - Color.green(wanted)) < 40 && abs(Color.blue(color) - Color.blue(wanted)) < 40
    }
}
