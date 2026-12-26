// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import dev.sebastiano.geppetto.app.data.MacAddress
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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

    /** The card with the code goes away as soon as the helper is connected, and its coroutine with it. */
    @Test
    fun whatFollowsPairingSurvivesTheCard() = runBlocking {
        val dir = Files.createTempDirectory("helper-link").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val told = CompletableDeferred<List<MacAddress>>()
        val nothingOnBonjour = object : HelperFinder {
            override fun found() = flowOf(emptyList<FoundHelper>())
            override suspend fun resolve(helper: FoundHelper): ResolvedHelper? = null
        }
        try {
            FakeHelper(code = "246810").use { helper ->
                val link = HelperLink(
                    HelperPairingStore(File(dir, "pairing.json")), nothingOnBonjour, scope, "Coso", { "127.0.0.1" }, "seb",
                    onAddresses = { _, addresses -> told.complete(addresses) }, ports = listOf(helper.port),
                )
                link.start()
                withTimeout(5_000) { link.status.first { it is HelperStatus.CanPair } }
                val card = scope.launch(start = CoroutineStart.LAZY) { link.pair("246810") }
                scope.launch(Dispatchers.Unconfined) {
                    link.status.first { it is HelperStatus.Connected }
                    card.cancel()
                }
                card.start()
                assertEquals(listOf(MacAddress("127.0.0.1", vpn = true)), withTimeout(5_000) { told.await() })
                link.close()
            }
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    /** The answer "unknown phone" is not proof of anything, so the pairing stays, and the user can pair again. */
    @Test
    fun aHelperThatDoesNotKnowThePhoneKeepsItsPairing() = runBlocking {
        val dir = Files.createTempDirectory("helper-link").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val nothingOnBonjour = object : HelperFinder {
            override fun found() = flowOf(emptyList<FoundHelper>())
            override suspend fun resolve(helper: FoundHelper): ResolvedHelper? = null
        }
        try {
            FakeHelper(code = "246810").use { helper ->
                val store = HelperPairingStore(File(dir, "pairing.json"))
                val key = P256.encode(helper.identity.public as java.security.interfaces.ECPublicKey)
                store.save(PairedHelper(helper.id, key, "Coso", "seb"))
                val link = HelperLink(store, nothingOnBonjour, scope, "Coso", { "127.0.0.1" }, "seb", ports = listOf(helper.port))
                link.start()
                // The code shows only after the next look, which must not try the old pairing again.
                withTimeout(10_000) { link.status.first { it is HelperStatus.CanPair && it.showsCode } }
                assertEquals(helper.id, store.helpers().single().id)
                assertNull(link.pair("246810"))
                withTimeout(5_000) { link.status.first { it is HelperStatus.Connected } }
                link.close()
            }
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }
}
