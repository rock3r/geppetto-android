// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.data.MacAddress
import dev.sebastiano.geppetto.app.ui.UiText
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    /** The first status of a link to a paired helper that is not a step on the way. */
    private fun statusWith(account: String?, signedInAs: String?): HelperStatus = runBlocking {
        val dir = Files.createTempDirectory("helper-link").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val nothingOnBonjour = object : HelperFinder {
            override fun found() = flowOf(emptyList<FoundHelper>())
            override suspend fun resolve(helper: FoundHelper): ResolvedHelper? = null
        }
        try {
            FakeHelper(code = "246810", account = account).use { helper ->
                val store = HelperPairingStore(File(dir, "pairing.json"))
                val pairing = HelperLink(store, nothingOnBonjour, scope, "Coso", { "127.0.0.1" }, signedInAs, ports = listOf(helper.port))
                pairing.start()
                withTimeout(5_000) { pairing.status.first { it is HelperStatus.CanPair } }
                assertNull(pairing.pair("246810"))
                withTimeout(5_000) { pairing.status.first { it is HelperStatus.Connected || it is HelperStatus.Failed } }.also { pairing.close() }
            }
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test
    fun aHelperOfAnotherUserIsNotUsed() {
        assertEquals(HelperStatus.Failed(UiText(R.string.helper_other_user, "Coso")), statusWith("other", "seb"))
    }

    /** Without an answer it could be anyone's helper. */
    @Test
    fun aHelperThatDoesNotSayWhoseItIsIsNotUsed() {
        assertEquals(HelperStatus.Failed(UiText(R.string.helper_not_connected, "Coso")), statusWith("error", "seb"))
    }

    @Test
    fun theSessionUsersHelperIsFoundAfterAnotherUsers() = runBlocking {
        val dir = Files.createTempDirectory("helper-link").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val nothingOnBonjour = object : HelperFinder {
            override fun found() = flowOf(emptyList<FoundHelper>())
            override suspend fun resolve(helper: FoundHelper): ResolvedHelper? = null
        }
        val store = HelperPairingStore(File(dir, "pairing.json"))
        suspend fun pairWith(helper: FakeHelper) = HelperPairing.pair("127.0.0.1", helper.port, "246810", "Phone", store, helper.id)
        val laterPort = java.net.ServerSocket(0).use { it.localPort }
        try {
            FakeHelper(code = "246810", account = "other").use { others ->
                pairWith(others)
                val link = HelperLink(store, nothingOnBonjour, scope, "Coso", { "127.0.0.1" }, "seb", ports = listOf(others.port, laterPort))
                link.start()
                withTimeout(5_000) { link.status.first { it == HelperStatus.Failed(UiText(R.string.helper_other_user, "Coso")) } }
                FakeHelper(code = "246810", port = laterPort).use { own ->
                    pairWith(own)
                    withTimeout(10_000) { link.status.first { it is HelperStatus.Connected && it.isSessionUsers } }
                }
                link.close()
            }
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test
    fun aMacWithTheSameNameIsNotTheSessionsMac() {
        val told = listOf(MacAddress("192.168.1.73", vpn = false), MacAddress("100.64.0.7", vpn = true))
        assertTrue(isOnSessionsMac("192.168.1.73", "192.168.1.73", setOf("192.168.1.73"), emptyList()))
        assertTrue(isOnSessionsMac("192.168.1.73", "coso.local", setOf("192.168.1.73"), emptyList()))
        // Bonjour finds it on the local network, while the session goes over the VPN.
        assertTrue(isOnSessionsMac("192.168.1.73", "100.64.0.7", setOf("100.64.0.7"), told))
        assertFalse(isOnSessionsMac("192.168.1.73", "192.168.1.10", setOf("192.168.1.10"), told))
    }

    @Test
    fun onlyAHelperKnownToBeTheSessionUsersIsTrustedWithTheActiveField() {
        assertEquals(true, (statusWith("same", "seb") as HelperStatus.Connected).isSessionUsers)
        assertEquals(false, (statusWith("unknown", "seb") as HelperStatus.Connected).isSessionUsers)
        assertEquals(false, (statusWith("same", null) as HelperStatus.Connected).isSessionUsers)
        // A helper from before 0.5.0 told only the short name of its user.
        assertEquals(true, (statusWith(null, "SEB") as HelperStatus.Connected).isSessionUsers)
        assertEquals(false, (statusWith(null, "someone@example.com") as HelperStatus.Connected).isSessionUsers)
    }
}
