// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.report

import org.junit.Assert.assertTrue
import org.junit.Test

class ProblemReportTest {
    private fun report(vararg files: String) = ProblemReport("report", files.map { ReportPart(it, it, it, "") }, "")

    @Test
    fun saysHowManySessionsItHolds() {
        assertTrue("no sessions yet" in report("phone.txt").contents)
        assertTrue("the last session," in report("phone.txt", "sessions/a.log").contents)
        assertTrue("the last 2 sessions," in report("sessions/a.log", "sessions/b.log").contents)
    }
}
