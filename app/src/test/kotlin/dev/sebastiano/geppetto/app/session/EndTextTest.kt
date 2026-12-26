// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.session

import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.ui.UiText
import dev.sebastiano.geppetto.session.engine.EndReason
import dev.sebastiano.geppetto.session.transport.TransportException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EndTextTest {
    @Test
    fun theWordsFitTheReason() {
        assertEquals(UiText(R.string.ended_no_high_performance), EndReason.NoHighPerformance.text())
        assertEquals(UiText(R.string.ended_someone_else, "Maria"), EndReason.SomeoneElseAtTheMac("Maria").text())
        assertEquals(UiText(R.string.ended_connection_lost), EndReason.ConnectionFailed(TransportException.Broken()).text())
        assertEquals(UiText(R.string.ended_no_answer), EndReason.ConnectionFailed(TransportException.TimedOut()).text())
    }

    @Test
    fun onlyFaultsOfGeppettoAskForAReport() {
        assertTrue(EndReason.Unexpected("a bad message").wantsReport)
        assertTrue(EndReason.MediaRefused("7").wantsReport)
        for (reason in listOf(EndReason.NoHighPerformance, EndReason.HeldByAnotherViewer, EndReason.BadCredentials, EndReason.NoAnswer)) {
            assertFalse("$reason", reason.wantsReport)
        }
    }

    /** The log goes into bug reports, which people share. */
    @Test
    fun theLogNamesNobody() {
        assertFalse("Maria" in EndReason.SomeoneElseAtTheMac("Maria").log)
    }
}
