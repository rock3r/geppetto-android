// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.report

import java.time.ZonedDateTime
import java.util.zip.ZipFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SessionLogTest {
    @get:Rule val folder = TemporaryFolder()

    private var time = ZonedDateTime.parse("2026-12-24T19:00:00Z")

    private fun log(keep: Int = 3, partBytes: Int = 1000) =
        SessionLog(folder.root, Scrubber { listOf(PrivateName("anna", "user")) }::scrub, keep, partBytes) { time.also { time = time.plusSeconds(1) } }

    @Test
    fun everyLineIsOnDiskAtOnceWithoutNames() {
        log().open("a session").note("anna at 192.168.1.5")
        // As after a crash: nothing was closed or read through the log that wrote it.
        val onDisk = folder.root.listFiles()!!.single().readText()
        assertTrue(onDisk, onDisk.contains("a session\n") && onDisk.contains("[user] at [address 1, local network]\n"))
        assertFalse(onDisk.contains("anna"))
    }

    @Test
    fun aLongSessionKeepsItsStartAndItsEnd() {
        val log = log()
        val entry = log.open("start")
        repeat(500) { entry.note("line $it") }
        val text = log.read().single().second
        assertTrue(text.contains("start\n") && text.contains("line 0\n") && text.endsWith("line 499\n"))
        assertTrue("has ${text.length}", text.length < 3200)
        assertTrue(folder.root.listFiles()!!.sumOf { it.length() } <= 3000)
    }

    @Test
    fun aLineThatRepeatsIsCounted() {
        val log = log()
        val entry = log.open("start")
        repeat(60) { entry.note("waiting") }
        entry.note("done")
        val lines = log.read().single().second.trim().lines().map { it.substringAfter("  ") }
        assertEquals(listOf("start", "waiting", "(the line above came 59 more times)", "done"), lines)
    }

    @Test
    fun onlyTheLastSessionsStayNewestFirst() {
        val log = log(keep = 3)
        repeat(5) { log.open("session $it") }
        assertEquals(listOf("session 4", "session 3", "session 2"), log.read().map { it.second.trim().substringAfter("  ") })
    }

    @Test
    fun anEarlierSessionCanStillEndInItsOwnLog() {
        val log = log()
        val first = log.open("first")
        log.open("second")
        first.note("ended")
        log.note("helper")
        val (second, earlier) = log.read().map { it.second }
        assertTrue(earlier.contains("ended") && !earlier.contains("helper"))
        assertTrue(second.contains("helper"))
    }

    @Test
    fun theZipHoldsWhatTheUserSaw() {
        val report = ProblemReport("report", listOf(ReportPart("a.txt", "A", "", "one"), ReportPart("sessions/b.log", "B", "", "two")), "Geppetto")
        report.writeZip(folder.root)
        val zip = report.writeZip(folder.root)
        assertEquals(listOf(zip), folder.root.listFiles()!!.toList())
        ZipFile(zip).use { file ->
            val held = file.entries().toList().associate { it.name to file.getInputStream(it).readBytes().decodeToString() }
            assertEquals(mapOf("a.txt" to "one", "sessions/b.log" to "two"), held)
        }
    }
}
