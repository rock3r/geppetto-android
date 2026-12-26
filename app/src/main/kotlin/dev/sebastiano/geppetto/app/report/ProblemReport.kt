// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.report

import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.ui.UiText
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
    val contents: UiText
        get() {
            val count = parts.count { it.fileName.startsWith("sessions/") }
            return if (count == 0) UiText(R.string.report_summary_no_sessions) else UiText.plural(R.plurals.report_summary, count)
        }

    /** The message an email starts with. */
    val emailText: UiText get() = UiText(R.string.report_email_text, about)

    companion object {
        const val EMAIL = "geppetto@sebastiano.dev"
        const val EMAIL_SUBJECT = "Geppetto problem report"
    }
}
