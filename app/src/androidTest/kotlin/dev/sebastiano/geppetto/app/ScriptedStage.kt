// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app

import androidx.test.platform.app.InstrumentationRegistry
import dev.sebastiano.geppetto.app.data.PointerMode
import dev.sebastiano.geppetto.app.data.SavedMac
import dev.sebastiano.geppetto.app.debug.AnnexB
import dev.sebastiano.geppetto.app.ui.session.DisplaySize
import dev.sebastiano.geppetto.session.testing.ScriptedMac
import dev.sebastiano.geppetto.session.testing.ScriptedMacServer
import dev.sebastiano.geppetto.session.testing.ScriptedMediaPath
import java.net.InetAddress
import kotlinx.coroutines.runBlocking
import org.junit.rules.ExternalResource

/**
 * The scripted Macs of one test, and an app without any data from an earlier test.
 *
 * The Mac runs in the test's own process, at 127.0.0.2. The app connects to it as it does to a real Mac: over TCP
 * and UDP, with the same port numbers at both ends. No code of the app is replaced.
 */
class ScriptedStage : ExternalResource() {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    val graph: AppGraph = context.graph
    private val open = mutableListOf<AutoCloseable>()

    /** The Mac's path for pictures. */
    lateinit var media: ScriptedMediaPath
        private set

    lateinit var server: ScriptedMacServer
        private set

    override fun before() {
        runBlocking { for (mac in graph.macStore.macs.value) graph.macStore.remove(mac.id) }
        context.noBackupFilesDir.resolve("session-log").listFiles()?.forEach { it.delete() }
        for (helper in graph.helperStore.helpers()) graph.helperStore.remove(helper.id)
        // Small, so that a decoder without hardware keeps up. The film has this size.
        graph.settings.setDisplaySize(DisplaySize.Fixed(1280, 720, retina = false))
        graph.settings.setPointerMode(PointerMode.Direct)
    }

    override fun after() {
        for (it in open.asReversed()) runCatching { it.close() }
        open.clear()
        graph.settings.setDisplaySize(DisplaySize.MatchPhone)
        graph.settings.setPointerMode(PointerMode.Direct)
    }

    fun <T : AutoCloseable> use(resource: T): T = resource.also { open += it }

    /** Starts a Mac that shows orange above blue. */
    fun startMac(
        options: ScriptedMac.Options = ScriptedMac.Options(),
        script: (ScriptedMac.HighPerformanceScript) -> ScriptedMac.HighPerformanceScript = { it },
    ) {
        val film = AnnexB.accessUnits(InstrumentationRegistry.getInstrumentation().context.assets.open("orange-over-blue.hevc").use { it.readBytes() })
        media = use(ScriptedMediaPath(macAddress = ADDRESS, film = film.map { nalUnits(it.bytes) }))
        val path = media
        server = use(
            ScriptedMacServer(
                options.copy(highPerformance = script(options.highPerformance.copy(ports = path.namedPorts))),
                onNewMac = { mac -> mac.onMediaStreamStarted = path::start },
                address = ADDRESS,
            ),
        )
    }

    /** Saves the Mac in the app, as if the user added it before. */
    fun saveMac(port: Int = server.port) = runBlocking {
        graph.macStore.save(SavedMac(name = MAC, host = HOST, port = port, username = USER))
    }

    /** For the message of a failed test: the app's own logs, and why the Mac gave up if it did. */
    fun whatHappened(): String {
        val logs = context.noBackupFilesDir.resolve("session-log").listFiles().orEmpty().sortedBy { it.name }.joinToString("\n") { it.readText() }
        val mac = if (::server.isInitialized) server.transport.failure?.stackTraceToString() else null
        val shown = if (::media.isInitialized) media.acknowledgements.size else 0
        return "The app told the Mac that it showed $shown pictures.\nThe app's log:\n$logs\nThe Mac's failure: $mac"
    }

    companion object {
        const val HOST = "127.0.0.2"
        val ADDRESS: InetAddress = InetAddress.getByName(HOST)
        const val MAC = "Stage Mac"
        const val USER = "tester"
        const val PASSWORD = "s3cret"

        /** The units between the start codes. */
        private fun nalUnits(annexB: ByteArray): List<ByteArray> {
            val starts = (0..annexB.size - 3).filter { annexB[it].toInt() == 0 && annexB[it + 1].toInt() == 0 && annexB[it + 2].toInt() == 1 }
            return starts.mapIndexed { index, start ->
                var end = starts.getOrElse(index + 1) { annexB.size }
                // A start code can have a third zero, which belongs to no unit.
                while (end > start + 3 && annexB[end - 1].toInt() == 0) end--
                annexB.copyOfRange(start + 3, end)
            }
        }
    }
}
