// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.data

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where the key for the tailnet is kept. */
interface TailnetKeyStore {
    fun hasKey(): Boolean

    /** The key, or `null` if it cannot be read now. Then [hasKey] tells whether it is still there. */
    fun key(): String?

    /** Returns false, and saves nothing, if it failed. */
    fun save(key: String): Boolean

    fun forget()
}

/** What Geppetto knows about the user's tailnet. */
data class TailnetState(
    val hasKey: Boolean = false,
    val macs: List<TailnetMac> = emptyList(),
    /** Why [macs] is empty, or may be out of date. */
    val problem: TailnetProblem? = null,
)

/** The Macs in the user's tailnet, once the user gave Geppetto a key that can read the list. */
class Tailnet(
    private val store: TailnetKeyStore,
    private val log: (String, Throwable) -> Unit = { text, error ->
        // One line: without a network, this comes back every minute.
        Log.w("Tailnet", "$text: ${error.message}${error.cause?.let { " ($it)" }.orEmpty()}")
    },
    private val clientFor: (String) -> TailnetClient = { TailnetClient(it) },
) {
    private val _state = MutableStateFlow(TailnetState(store.hasKey()))
    val state: StateFlow<TailnetState> = _state.asStateFlow()

    private val lock = Any()
    private var client: TailnetClient? = null

    /** Tries [key], and keeps it only if it works. Returns what is wrong otherwise. */
    suspend fun connect(key: String): TailnetProblem? {
        val tried = clientFor(key)
        val macs = try {
            tried.macs()
        } catch (error: TailnetException) {
            log("a new key does not work", error)
            return error.problem
        }
        synchronized(lock) {
            if (!store.save(key)) return TailnetProblem.NotSaved
            client = tried
            _state.value = TailnetState(hasKey = true, macs)
        }
        return null
    }

    fun forget() = synchronized(lock) {
        store.forget()
        client = null
        _state.value = TailnetState()
    }

    /** Asks for the list again. Without a key, does nothing. */
    suspend fun refresh() {
        val asked = current() ?: return
        val (macs, problem) = try {
            asked.macs() to null
        } catch (error: TailnetException) {
            log("no new list", error)
            // The last list is still useful when Tailscale did not answer this once.
            (if (error.problem == TailnetProblem.NoAnswer) null else emptyList<TailnetMac>()) to error.problem
        }
        synchronized(lock) {
            // The user may have removed or replaced the key meanwhile.
            if (client === asked) _state.value = TailnetState(hasKey = true, macs ?: _state.value.macs, problem)
        }
    }

    private fun current(): TailnetClient? = synchronized(lock) {
        client?.let { return it }
        if (!_state.value.hasKey) return null
        val key = store.key()
        if (key == null) {
            if (!store.hasKey()) _state.value = TailnetState(problem = TailnetProblem.KeyLost)
            return null
        }
        clientFor(key).also { client = it }
    }
}

/** A Mac of the tailnet that the user could add, or whose address is missing from the [saved] Mac of the same name. */
data class TailnetOffer(val mac: TailnetMac, val saved: SavedMac? = null)

/** The Macs of the tailnet that no saved Mac leads to yet. Those that are online come first. */
fun tailnetOffers(macs: List<TailnetMac>, saved: List<SavedMac>): List<TailnetOffer> {
    val known = saved.flatMap { listOf(it.host) + it.otherHosts }.map { it.trimEnd('.').lowercase() }.toSet()
    return macs.filter { mac -> mac.hosts.none { it in known } }
        .sortedWith(compareByDescending<TailnetMac> { it.online }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        .map { mac ->
            val names = mac.names.map(::plain).toSet()
            TailnetOffer(mac, saved.singleOrNull { it.vpnHost == null && (plain(it.name) in names || it.host.endsWith(".local", ignoreCase = true) && plain(it.host.dropLast(6)) in names) })
        }
}

/** "Maria’s Mac Studio" and "marias-mac-studio" are the same name. */
private fun plain(name: String): String = name.lowercase().filter { it.isLetterOrDigit() }
