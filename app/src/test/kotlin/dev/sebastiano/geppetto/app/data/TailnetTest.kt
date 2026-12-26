// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.data

import dev.sebastiano.geppetto.app.session.SharedClip
import dev.sebastiano.geppetto.app.ui.maclist.MacDraft
import dev.sebastiano.geppetto.app.ui.session.hasTailnetKey
import java.util.concurrent.CountDownLatch
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

// In two parts, so that secret scanners do not take it for a real key.
private const val KEY = "tskey-" + "client-kTest1CNTRL-secretPart"

private val DEVICES = """{"devices":[
    {"id":"1","name":"mac-studio.tail1.ts.net","hostname":"Maria's Mac Studio","os":"macOS","authorized":true,"connectedToControl":true,
     "addresses":["fd7a:115c:a1e0::1","100.64.0.1"]},
    {"id":"2","name":"laptop.tail1.ts.net","hostname":"Laptop","os":"macOS","authorized":true,"connectedToControl":false,"lastSeen":"2026-12-01T10:00:00Z","addresses":["100.64.0.2"]},
    {"id":"3","name":"phone.tail1.ts.net","hostname":"phone","os":"android","authorized":true,"connectedToControl":true,"addresses":["100.64.0.3"]},
    {"id":"4","name":"new.tail1.ts.net","hostname":"new","os":"macOS","authorized":false,"addresses":["100.64.0.4"]},
    {"id":"5","name":"no-address.tail1.ts.net","hostname":"x","os":"macOS","authorized":true}
]}"""

class TailnetTest {
    private val tailscale = FakeTailscale().apply { devices = DEVICES }
    private val store = MemoryStore()
    private val tailnet = Tailnet(store, log = { _, _ -> }) { TailnetClient(it, tailscale.url) }

    @After
    fun stop() = tailscale.close()

    @Test
    fun listsOnlyTheMacs() = runBlocking {
        val macs = TailnetClient(KEY, tailscale.url).macs()
        assertEquals(listOf("mac-studio", "laptop"), macs.map { it.name })
        assertEquals(listOf("100.64.0.1", "100.64.0.2"), macs.map { it.host })
        assertEquals(listOf(true, false), macs.map { it.online })
    }

    @Test
    fun asksOnlyToReadAndKeepsTheToken() = runBlocking {
        val client = TailnetClient(KEY, tailscale.url)
        client.macs()
        client.macs()
        val (tokens, lists) = tailscale.requests.partition { it.line.startsWith("POST") }
        assertEquals(1, tokens.size)
        assertEquals(2, lists.size)
        val form = tokens.single().body.split('&')
        assertTrue("scope=devices%3Acore%3Aread" in form)
        assertTrue("client_id=kTest1CNTRL" in form)
        assertTrue("client_secret=$KEY" in form)
        assertTrue("the secret goes only to the token page", lists.none { KEY in it.headers })
    }

    @Test
    fun aTokenThatEndedEarlyIsReplaced() = runBlocking {
        val client = TailnetClient(KEY, tailscale.url)
        client.macs()
        tailscale.valid = "second"
        tailscale.token = "second"
        assertEquals(2, client.macs().size)
    }

    @Test
    fun everyFailureHasItsReason() {
        fun problem(change: FakeTailscale.() -> Unit): TailnetProblem = FakeTailscale().use { server ->
            server.devices = DEVICES
            server.change()
            try {
                runBlocking { TailnetClient(KEY, server.url).macs() }
                error("it worked")
            } catch (error: TailnetException) {
                val all = generateSequence<Throwable>(error) { it.cause }.joinToString { it.toString() }
                assertFalse(all, "secretPart" in all || "mac-studio" in all)
                error.problem
            }
        }
        assertEquals(TailnetProblem.KeyRefused, problem { tokenStatus = 401 })
        assertEquals(TailnetProblem.KeyRefused, problem { valid = "other" })
        assertEquals(TailnetProblem.NotAllowed, problem { tokenStatus = 403 })
        assertEquals(TailnetProblem.NotAllowed, problem { devicesStatus = 403 })
        assertEquals(TailnetProblem.NoAnswer, problem { devicesStatus = 504 })
        assertEquals(TailnetProblem.NoAnswer, problem { devices = "mac-studio" })
        assertEquals(TailnetProblem.NoAnswer, problem { close() })
    }

    @Test
    fun doesNotFollowARedirect() = runBlocking {
        tailscale.tokenStatus = 302
        try {
            TailnetClient(KEY, tailscale.url).macs()
            fail("it followed the redirect")
        } catch (error: TailnetException) {
            assertEquals(TailnetProblem.NoAnswer, error.problem)
        }
        assertEquals(1, tailscale.requests.size)
    }

    @Test
    fun aKeyIsKeptOnlyIfItWorks() = runBlocking {
        tailscale.tokenStatus = 401
        assertEquals(TailnetProblem.KeyRefused, tailnet.connect(KEY))
        assertNull(store.saved)
        assertFalse(tailnet.state.value.hasKey)

        tailscale.tokenStatus = 200
        assertNull(tailnet.connect(KEY))
        assertEquals(KEY, store.saved)
        assertEquals(2, tailnet.state.value.macs.size)

        tailnet.forget()
        assertNull(store.saved)
        assertEquals(TailnetState(), tailnet.state.value)
    }

    @Test
    fun aRemovedKeyClearsTheListButATimeoutDoesNot() = runBlocking {
        tailnet.connect(KEY)
        tailscale.devicesStatus = 504
        tailnet.refresh()
        assertEquals(TailnetProblem.NoAnswer, tailnet.state.value.problem)
        assertEquals(2, tailnet.state.value.macs.size)

        tailscale.valid = "none"
        tailscale.tokenStatus = 401
        tailnet.refresh()
        assertEquals(TailnetState(hasKey = true, problem = TailnetProblem.KeyRefused), tailnet.state.value)
    }

    @Test
    fun aKeyThatThePhoneLostIsSaidSo() = runBlocking {
        store.saved = KEY
        val restarted = Tailnet(store, log = { _, _ -> }) { TailnetClient(it, tailscale.url) }
        store.readable = false
        restarted.refresh()
        assertEquals("busy, so nothing changes", TailnetState(hasKey = true), restarted.state.value)
        store.saved = null
        restarted.refresh()
        assertEquals(TailnetState(problem = TailnetProblem.KeyLost), restarted.state.value)
    }

    @Test
    fun tellsTheKindsOfKeysApart() {
        assertEquals(TailnetKeyKind.OAuthClient, TailnetKeyKind.of(KEY))
        assertEquals(TailnetKeyKind.OtherKey, TailnetKeyKind.of("tskey-" + "api-kTest1CNTRL-secret"))
        assertEquals(TailnetKeyKind.OtherKey, TailnetKeyKind.of("tskey-" + "auth-kTest1CNTRL-secret"))
        for (text in listOf("", "tskey-client-", "tskey-" + "client-kTest1CNTRL", "$KEY&scope=all", "hello")) assertEquals(text, TailnetKeyKind.Unknown, TailnetKeyKind.of(text))
    }

    @Test
    fun offersWhatIsNotSavedYet() {
        val macs = TailnetMac.listFromJson(DEVICES)
        assertEquals(listOf("mac-studio" to null, "laptop" to null), tailnetOffers(macs, emptyList()).map { it.mac.name to it.saved })
        assertEquals("online first", listOf("mac-studio", "laptop"), tailnetOffers(macs.reversed(), emptyList()).map { it.mac.name })

        // Saved with an address of the tailnet, in any form.
        for (host in listOf("100.64.0.1", "FD7A:115C:A1E0::1", "mac-studio", "Mac-Studio.tail1.ts.net", "mac-studio.tail1.ts.net.")) {
            assertEquals(host, listOf("laptop"), tailnetOffers(macs, listOf(SavedMac(name = "x", host = host))).map { it.mac.name })
            assertEquals(host, listOf("laptop"), tailnetOffers(macs, listOf(SavedMac(name = "x", host = "10.0.0.1", vpnHost = host))).map { it.mac.name })
        }
        val fromHelper = SavedMac(name = "x", host = "10.0.0.1", otherAddresses = listOf(MacAddress("100.64.0.1", vpn = true)))
        assertEquals(listOf("laptop"), tailnetOffers(macs, listOf(fromHelper)).map { it.mac.name })
    }

    @Test
    fun offersToCompleteTheSavedMacOfTheSameName() {
        val macs = TailnetMac.listFromJson(DEVICES)
        fun saved(vararg saved: SavedMac) = tailnetOffers(macs, saved.toList()).first { it.mac.id == "1" }.saved
        val byName = SavedMac(name = "Maria’s Mac Studio", host = "10.0.0.1")
        assertEquals(byName, saved(byName))
        val byHost = SavedMac(name = "Work", host = "mac-studio.local")
        assertEquals(byHost, saved(byHost))
        assertNull("which one?", saved(byName, byHost))
        assertNull("it has another VPN address", saved(byName.copy(vpnHost = "10.8.0.2")))
        assertNull(saved(SavedMac(name = "Other", host = "10.0.0.2")))
    }

    @Test
    fun twoDevicesOfOneNameCompleteNothing() {
        fun device(id: String, name: String, hostName: String) = TailnetMac(id, name, "100.64.0.$id", setOf("100.64.0.$id"), setOf(name, hostName), online = true)
        val saved = SavedMac(name = "Mac 1", host = "10.0.0.1")
        for (macs in listOf(
            listOf(device("1", "mac-1", "x"), device("2", "mac1", "y")),
            listOf(device("1", "a", "Mac 1"), device("2", "b", "Mac 1")),
        )) assertTrue(tailnetOffers(macs, listOf(saved)).all { it.saved == null })
    }

    @Test
    fun aNewMacHasToProveItselfFromTheFirstLogin() {
        val macs = TailnetMac.listFromJson(DEVICES)
        val draft = MacDraft.of(tailnetOffers(macs, emptyList()).first())
        val mac = draft.toSavedMac().keepingLearned(null)
        assertEquals("100.64.0.1", mac.host)
        assertTrue(mac.provedItself)
        val otherPort = mac.copy(port = 5901, provedItself = false).keepingLearned(mac)
        assertTrue("another port changes nothing", otherPort.provedItself)
        assertFalse(mac.copy(host = "10.0.0.1", provedItself = false).keepingLearned(mac).provedItself)
        assertFalse("the user typed another address", draft.copy(host = "10.0.0.1").toSavedMac().keepingLearned(null).provedItself)
        assertFalse(MacDraft(host = "10.0.0.1").toSavedMac().keepingLearned(null).provedItself)
    }

    @Test
    fun aKeyThatWasForgottenMeanwhileStaysForgotten() = runBlocking {
        val asked = CompletableDeferred<Unit>()
        val answer = CountDownLatch(1)
        tailscale.beforeAnswer = { asked.complete(Unit); answer.await() }
        val connecting = async(Dispatchers.Default) { tailnet.connect(KEY) }
        asked.await()
        tailnet.forget()
        answer.countDown()
        connecting.await()
        assertNull(store.saved)
        assertEquals(TailnetState(), tailnet.state.value)
    }

    @Test
    fun aSlowOlderKeyDoesNotReplaceANewerOne() = runBlocking {
        val newer = KEY + "2"
        FakeTailscale().use { slow ->
            val asked = CompletableDeferred<Unit>()
            val answer = CountDownLatch(1)
            slow.beforeAnswer = { asked.complete(Unit); answer.await() }
            val both = Tailnet(store, log = { _, _ -> }) { TailnetClient(it, if (it == newer) tailscale.url else slow.url) }
            val older = async(Dispatchers.Default) { both.connect(KEY) }
            asked.await()
            assertNull(both.connect(newer))
            answer.countDown()
            older.await()
            assertEquals(newer, store.saved)
            assertEquals(2, both.state.value.macs.size)
        }
    }

    @Test
    fun aCancelledKeyIsNotSaved() = runBlocking {
        val saving = CompletableDeferred<Unit>()
        val go = CountDownLatch(1)
        store.beforeSave = { saving.complete(Unit); go.await() }
        val first = async(Dispatchers.Default) { tailnet.connect(KEY) }
        saving.await()
        // This one waits for its turn to save.
        val second = async(Dispatchers.Default) { tailnet.connect(KEY + "2") }
        while (tailscale.requests.size < 4) delay(10)
        delay(100)
        second.cancel()
        go.countDown()
        first.await()
        second.join()
        assertEquals(KEY, store.saved)
    }

    @Test
    fun cancellingAtAnyMomentOnlyCancels() = runBlocking {
        repeat(150) { round ->
            val request = async(Dispatchers.Default + SupervisorJob()) { TailnetClient(KEY, tailscale.url).macs() }
            delay((round % 15).milliseconds)
            request.cancelAndJoin()
            val error = request.getCompletionExceptionOrNull()
            assertTrue("$error", error == null || error is CancellationException)
        }
    }

    @Test
    fun aRequestEndsWhenItIsCancelledOrTakesTooLong() = runBlocking {
        val asked = CompletableDeferred<Unit>()
        val answer = CountDownLatch(1)
        tailscale.beforeAnswer = { asked.complete(Unit); answer.await() }
        val request = async(Dispatchers.Default) { TailnetClient(KEY, tailscale.url).macs() }
        asked.await()
        val time = measureTime { request.cancelAndJoin() }
        assertTrue("took $time", time < 3.seconds)

        val limited = measureTime {
            try {
                TailnetClient(KEY, tailscale.url, limit = 300.milliseconds).macs()
                fail("it did not end")
            } catch (error: TailnetException) {
                assertEquals(TailnetProblem.NoAnswer, error.problem)
            }
        }
        assertTrue("took $limited", limited < 3.seconds)
        answer.countDown()
        assertTrue("nothing more was asked", tailscale.requests.none { "devices" in it.line })
    }

    @Test
    fun theKeyIsRecognisedOnTheClipboard() {
        assertTrue(SharedClip(text = " $KEY\n").hasTailnetKey)
        assertTrue(SharedClip(text = "tskey-cli\nent-kTest1CNTRL-secretPart").hasTailnetKey)
        assertTrue(SharedClip(text = null, html = "<code>$KEY</code>").hasTailnetKey)
        assertFalse(SharedClip(text = "about tskey keys").hasTailnetKey)
    }

    private class MemoryStore : TailnetKeyStore {
        var saved: String? = null
        var readable = true
        var beforeSave: () -> Unit = {}

        override fun hasKey() = saved != null
        override fun key() = saved.takeIf { readable }
        override fun save(key: String): Boolean {
            beforeSave()
            saved = key
            return true
        }

        override fun forget() {
            saved = null
        }
    }
}
