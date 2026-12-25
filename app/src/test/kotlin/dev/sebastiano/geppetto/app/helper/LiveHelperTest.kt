// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import dev.sebastiano.geppetto.app.data.MacAddress
import dev.sebastiano.geppetto.app.data.MacCode
import dev.sebastiano.geppetto.app.data.SavedMac
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Runs the Android client against the real Swift helper, in its headless mode (loopback only, no
 * Bonjour, no login item, no Accessibility prompt). Skipped unless the helper was built on this Mac
 * with `swift build` or `swift build -c release` in mac-helper/, and unless this process can see the
 * Mac's desktop.
 */
class LiveHelperTest {
    private fun binary(): File? {
        if (!System.getProperty("os.name").orEmpty().contains("Mac")) return null
        val root = SharedVectors.file?.parentFile?.parentFile ?: return null
        return listOf(".build/release/GeppettoHelper", ".build/debug/GeppettoHelper").map { File(root, it) }.firstOrNull { it.canExecute() }
    }

    /**
     * Whether programs started from here can see the Mac's displays. A Gradle daemon loses that when
     * the app that started it quits, and the helper would then report no displays.
     */
    private fun hasDesktop(): Boolean {
        val process = ProcessBuilder("/bin/launchctl", "managername").redirectErrorStream(true).start()
        return process.inputStream.bufferedReader().readText().trim() == "Aqua"
    }

    @Test
    fun pairsAndTalksToTheSwiftHelper() = runBlocking {
        val binary = binary()
        assumeTrue("the Swift helper is not built", binary != null)
        assumeTrue("this process has no link to the Mac's desktop", hasDesktop())
        val dir = Files.createTempDirectory("live-helper").toFile()
        val process = ProcessBuilder(
            binary!!.path, "--headless", "--state-dir", File(dir, "helper").path, "--pair-code", "271828", "--exit-after", "60",
        ).redirectErrorStream(true).start()
        try {
            val output = process.inputStream.bufferedReader()
            val port = output.readLine()?.removePrefix("LISTENING ")?.trim()?.toIntOrNull() ?: error("helper did not start")
            val scan = MacCode.parse(output.readLine().removePrefix("SCAN "))
            assertEquals("271828", scan?.pairingCode)
            val store = HelperPairingStore(File(dir, "phone.json"))
            val probed = HelperProbe.find("127.0.0.1", System.getProperty("user.name"), listOf(port))
            assertEquals(port, probed?.port)
            assertTrue("pairing is open, for this user", probed!!.pairing && probed.sameUser)

            try {
                HelperPairing.pair("127.0.0.1", port, "999999", "Live test", store)
                fail("expected a wrong code")
            } catch (expected: HelperException.WrongCode) {
                assertEquals(2, expected.triesLeft)
            }
            // As after a scan. The headless helper listens only on this computer.
            val here = scan!!.copy(addresses = listOf(MacAddress("127.0.0.1", false), MacAddress("127.0.0.9", true)))
            val old = SavedMac(name = "Known", host = "127.0.0.1", username = "ada")
            val unreachable = addScanned(here, listOf(old), "Live test", store, ports = listOf(1))
            assertTrue("not paired", unreachable.problem != null && unreachable.mac.helperId == null)
            assertEquals("the scanned VPN address is kept", "127.0.0.9", unreachable.mac.vpnHost)
            val added = addScanned(here, emptyList(), "Live test", store, listOf(port))
            assertEquals(null, added.problem)
            assertEquals(listOf(probed.id, "127.0.0.1", scan.user), added.mac.run { listOf(helperId, host, username) })
            assertTrue("only a safe login", added.mac.provedItself)
            val again = addScanned(here, listOf(old), "Live test", store, listOf(port))
            assertEquals("a known Mac is updated, not added twice", old.copy(helperId = probed.id, otherAddresses = here.addresses.drop(1), model = scan.model, provedItself = true), again.mac)
            val paired = store.helper(probed.id)!!
            assertEquals("the same helper as the one asked", probed.id, paired.id)
            val client = HelperClient.connect("127.0.0.1", port, paired, store)
            try {
                assertTrue(client.features.containsAll(listOf("shortcuts", "displays", "spaces", "focus")))
                assertTrue(client.shortcutsJson().has("AppleSymbolicHotKeys"))
                val displays = client.displays()
                assertTrue("at least one display", displays.isNotEmpty())
                println("live helper displays: $displays")
                try {
                    println("live helper spaces: ${client.spaces()}")
                } catch (unsupported: HelperException.Unsupported) {
                    println("live helper spaces: unsupported (${unsupported.message})")
                }
                assertTrue("addresses" in client.features)
                val addresses = client.addresses()
                println("live helper addresses: ${addresses.size}, ${addresses.count { it.vpn }} for a VPN")
                assertTrue("this computer's own link is not an address for a phone", addresses.none { it.address.startsWith("127.") })
                assertTrue("report" in client.features)
                val report = client.report()
                assertTrue(report.about, "macOS: Version" in report.about && " × " in report.about)
                assertTrue("a log, or why there is none", report.log.isNotBlank())
                println("live helper report: ${report.about}\nlog: ${report.log.length} characters")
                println("live helper focus active: ${client.watchFocus()}")
                client.unwatchFocus()
                try {
                    client.switchSpace(1)
                    fail("expected unsupported")
                } catch (expected: HelperException.Unsupported) {
                }
            } finally {
                client.close()
            }
        } finally {
            process.outputStream.close() // the headless helper exits when its standard input closes
            if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly()
            dir.deleteRecursively()
        }
    }
}
