// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.report

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** One file of a report. */
data class ReportPart(
    /** The file's name in the zip. */
    val fileName: String,
    val title: String,
    /** What it holds, in a few words. */
    val summary: String,
    val text: String,
)

/** What a user can send when something goes wrong: a few text files, which they can read first. */
data class ProblemReport(val name: String, val parts: List<ReportPart>, val about: String) {
    /** Writes the report to [folder] as a zip, in place of any earlier one. */
    fun writeZip(folder: File): File {
        folder.mkdirs()
        folder.listFiles().orEmpty().forEach { it.delete() }
        val file = File(folder, "$name.zip")
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            for (part in parts) {
                zip.putNextEntry(ZipEntry(part.fileName))
                zip.write(part.text.encodeToByteArray())
                zip.closeEntry()
            }
        }
        return file
    }

    /** What it holds, in one sentence. */
    val contents: String
        get() {
            val sessions = when (val count = parts.count { it.fileName.startsWith("sessions/") }) {
                0 -> "no sessions yet"
                1 -> "a log of the last session"
                else -> "logs of the last $count sessions"
            }
            return "Details of this phone, Geppetto's settings, $sessions, and Android's notes about Geppetto."
        }

    /** The message an email starts with. */
    val emailText: String
        get() = "What did you do?\n\n\nWhat did you expect?\n\n\nWhat happened instead?\n\n\n---\n$about\n"

    companion object {
        const val EMAIL = "geppetto@sebastiano.dev"
        const val EMAIL_SUBJECT = "Geppetto problem report"
    }
}
