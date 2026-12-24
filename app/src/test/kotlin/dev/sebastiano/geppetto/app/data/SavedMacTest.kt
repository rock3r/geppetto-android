// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SavedMacTest {
    private val mac = SavedMac(
        id = "1", name = "Coso", host = "192.168.1.20", username = "ada", provedItself = true,
        helperId = "abc", otherAddresses = listOf(MacAddress("100.64.0.7", true), MacAddress("10.0.0.2", false)),
    )

    @Test
    fun whatWasLearnedIsSaved() {
        assertEquals(listOf(mac), SavedMac.listFromJson(SavedMac.listToJson(listOf(mac))))
    }

    @Test
    fun aListFromAnOlderVersionStillOpens() {
        val old = """[{"id":"1","name":"Coso","host":"192.168.1.20","port":5900,"username":"ada","provedItself":true}]"""
        assertEquals(listOf(mac.copy(helperId = null, otherAddresses = emptyList())), SavedMac.listFromJson(old))
    }

    @Test
    fun whatWasLearnedBelongsToTheAddress() {
        val edited = SavedMac(id = "1", name = "Laptop", host = "192.168.1.20", username = "grace")
        assertEquals(mac.copy(name = "Laptop", username = "grace"), edited.keepingLearned(mac))
        val moved = edited.copy(host = "192.168.1.99")
        assertEquals(moved, moved.keepingLearned(mac))
        assertEquals(moved, moved.keepingLearned(null))
    }
}
