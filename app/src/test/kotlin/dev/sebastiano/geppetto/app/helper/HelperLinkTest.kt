// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HelperLinkTest {
    private fun helper(computer: String, user: String, host: String) = ResolvedHelper(host, 4000, computer, user, "$computer-$user")

    @Test
    fun theSessionUsersHelperWinsOnASharedMac() {
        val found = listOf(helper("Coso", "anna", "192.168.1.73"), helper("Coso", "seb", "192.168.1.73"))
        assertEquals("seb", matchHelper(found, "coso", emptySet(), "seb")?.userName)
        // Two users and no way to tell them apart: no guess.
        assertNull(matchHelper(found, "Coso", emptySet(), null))
    }

    @Test
    fun aRenamedMacIsFoundByItsAddress() {
        val found = listOf(helper("Studio", "seb", "192.168.1.10"), helper("Coso", "seb", "192.168.1.73"))
        assertEquals("Coso", matchHelper(found, "My laptop", setOf("192.168.1.73"), "seb")?.computerName)
        assertNull(matchHelper(found, "My laptop", setOf("192.168.1.99"), "seb"))
    }
}
