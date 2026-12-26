// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.report

import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.ui.UiText
import org.junit.Assert.assertEquals
import org.junit.Test

class ProblemReportTest {
    private fun report(vararg files: String) = ProblemReport("report", files.map { ReportPart(it, it, it, "") }, "")

    @Test
    fun saysHowManySessionsItHolds() {
        assertEquals(UiText(R.string.report_summary_no_sessions), report("phone.txt").contents)
        assertEquals(UiText.plural(R.plurals.report_summary, 1), report("phone.txt", "sessions/a.log").contents)
        assertEquals(UiText.plural(R.plurals.report_summary, 2), report("sessions/a.log", "sessions/b.log").contents)
    }
}
