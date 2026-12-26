// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import dev.sebastiano.geppetto.app.ScriptedStage.Companion.HOST
import dev.sebastiano.geppetto.app.ScriptedStage.Companion.MAC
import dev.sebastiano.geppetto.app.ScriptedStage.Companion.PASSWORD
import dev.sebastiano.geppetto.app.ScriptedStage.Companion.USER
import dev.sebastiano.geppetto.app.helper.FakeHelper
import dev.sebastiano.geppetto.app.helper.HelperProbe
import dev.sebastiano.geppetto.session.testing.ScriptedMac
import dev.sebastiano.geppetto.session.testing.ScriptedMediaPath
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** What people do with Geppetto, from the Mac list to the picture, with a scripted Mac (see [ScriptedStage]). */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class MainFlowsTest {
    @get:Rule(order = 0)
    val notifications: GrantPermissionRule =
        if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else GrantPermissionRule.grant()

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
        tap(R.string.save)

        signIn("wrong")
        see(R.string.ended_bad_credentials)
        tap(R.string.action_sign_in_again)
        see(R.string.sign_in_refused)
        type(R.string.password, PASSWORD)
        tap(R.string.connect)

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

    @Test
    fun pairWithTheHelperAfterAWrongCode() {
        stage.startMac()
        stage.saveMac()
        val helper = stage.use(FakeHelper("123456", ScriptedStage.ADDRESS, HelperProbe.PORTS.first(), version = "99.0"))
        signIn()

        see(R.string.setup_pair)
        type(R.string.pair_code, "654321")
        tap(R.string.pair)
        see(context.resources.getQuantityString(R.plurals.pair_wrong_code, 2, 2))
        type(R.string.pair_code, "123456")
        tap(R.string.pair)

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
        compose.onNode(hasText(MAC) and hasClickAction()).performClick()
        see(text(R.string.sign_in_title, MAC))
        type(R.string.user_name, USER)
        type(R.string.password, password)
        tap(R.string.connect)
    }

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun text(@StringRes id: Int, vararg args: Any): String = context.getString(id, *args)

    private fun see(@StringRes id: Int) = see(text(id))

    private fun see(text: String) = waitFor("“$text”") { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    /** Taps the button that shows this text, or that a screen reader calls so. */
    private fun tap(@StringRes id: Int) {
        val button = (hasText(text(id)) or hasContentDescription(text(id))) and hasClickAction() and isEnabled()
        waitFor("the button “${text(id)}”") { compose.onAllNodes(button).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(button).performClick()
    }

    private fun type(@StringRes label: Int, value: String) {
        val field = hasText(text(label)) and hasSetTextAction()
        waitFor("the field “${text(label)}”") { compose.onAllNodes(field).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(field).performTextReplacement(value)
    }

    /** Waits until the film of the scripted Mac is on the phone's screen: orange above blue. */
    private fun seePicture() = waitFor("the Mac's picture on the screen") {
        val screen = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()?.copy(Bitmap.Config.ARGB_8888, false)
            ?: return@waitFor false
        // Off the middle, where the pointer, the white square and the cards are.
        val x = screen.width / 8
        isNear(screen.getPixel(x, screen.height * 3 / 8), ORANGE) && isNear(screen.getPixel(x, screen.height * 5 / 8), BLUE)
    }

    private fun waitFor(what: String, condition: () -> Boolean) = try {
        compose.waitUntil(conditionDescription = what, timeoutMillis = PATIENCE) { condition() }
    } catch (error: ComposeTimeoutException) {
        throw AssertionError("Did not see $what.\n${stage.whatHappened()}", error)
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
