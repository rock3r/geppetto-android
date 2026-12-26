// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.data

import dev.sebastiano.geppetto.app.ui.maclist.MacDraft
import org.junit.Assert.assertEquals
import org.junit.Test

class SavedMacTest {
    private val mac = SavedMac(
        id = "1", name = "Coso", host = "192.168.1.20", username = "ada", provedItself = true,
        vpnHost = "coso.example.ts.net",
        helperId = "abc", otherAddresses = listOf(MacAddress("100.64.0.7", true), MacAddress("10.0.0.2", false)),
    )

    @Test
    fun aTailnetAddressIsRecognised() {
        for (host in listOf("100.64.0.1", "100.127.3.4", "Coso.example.ts.net", "coso.example.ts.net.", "fd7a:115c:a1e0::7"))
            assertEquals(host, true, mac.copy(host = host).isAtTailnetAddress)
        for (host in listOf("192.168.1.20", "100.63.0.1", "100.128.0.1", "coso.local", "100.64", "fd00::1"))
            assertEquals(host, false, mac.copy(host = host).isAtTailnetAddress)
    }

    @Test
    fun whatWasLearnedIsSaved() {
        assertEquals(listOf(mac), SavedMac.listFromJson(SavedMac.listToJson(listOf(mac))))
    }

    @Test
    fun aListFromAnOlderVersionStillOpens() {
        val old = """[{"id":"1","name":"Coso","host":"192.168.1.20","port":5900,"username":"ada","provedItself":true}]"""
        assertEquals(listOf(mac.copy(vpnHost = null, helperId = null, otherAddresses = emptyList())), SavedMac.listFromJson(old))
    }

    @Test
    fun whatWasLearnedBelongsToTheAddress() {
        val edited = SavedMac(id = "1", name = "Laptop", host = "192.168.1.20", username = "grace", vpnHost = "coso.example.ts.net")
        assertEquals(mac.copy(name = "Laptop", username = "grace"), edited.keepingLearned(mac))
        val moved = edited.copy(host = "192.168.1.99")
        assertEquals(moved, moved.keepingLearned(mac))
        assertEquals(moved, moved.keepingLearned(null))
    }

    @Test
    fun theEditorKeepsTheVpnAddress() {
        assertEquals("coso.example.ts.net", MacDraft.of(mac).toSavedMac().vpnHost)
        assertEquals(null, MacDraft(host = "coso.local", vpnHost = "  ").toSavedMac().vpnHost)
        assertEquals("the usual address is not another one", null, MacDraft(host = "coso.local", vpnHost = "Coso.local ").toSavedMac().vpnHost)
    }

    @Test
    fun eachOtherAddressCountsOnce() {
        assertEquals(listOf("100.64.0.7", "10.0.0.2"), mac.copy(vpnHost = "100.64.0.7").otherHosts)
    }
}
