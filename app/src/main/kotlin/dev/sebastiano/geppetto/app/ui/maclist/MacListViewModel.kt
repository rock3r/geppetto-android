// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.maclist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.util.Log
import dev.sebastiano.geppetto.app.AppGraph
import dev.sebastiano.geppetto.app.data.CredentialVault
import dev.sebastiano.geppetto.app.data.FoundMac
import dev.sebastiano.geppetto.app.data.SavedMac
import dev.sebastiano.geppetto.app.helper.HelperProbe
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.crypto.Cipher

class MacListViewModel(private val graph: AppGraph) : ViewModel() {
    private val resolving = MutableStateFlow<String?>(null)

    val state: StateFlow<MacListState> = combine(graph.macStore.macs, graph.discovery.found(), resolving, overVpn()) { saved, found, resolvingName, overVpn ->
        val savedNames = saved.map { it.name.lowercase() }.toSet()
        val foundNames = found.map { it.name.lowercase() }.toSet()
        MacListState(
            saved,
            found.filterNot { it.name.lowercase() in savedNames },
            resolvingName,
            nearby = saved.filter { it.name.lowercase() in foundNames }.map { it.id }.toSet(),
            overVpn = overVpn,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MacListState(graph.macStore.macs.value, emptyList()))

    /**
     * The saved Macs that answer at a VPN address, asked again while the list shows. Only a hint for
     * the list: a session checks for itself what is there.
     */
    private fun overVpn(): Flow<Set<String>> = flow {
        emit(emptySet())
        while (true) {
            val macs = if (graph.isOnVpn()) graph.macStore.macs.value.filter { it.worksOverVpn } else emptyList()
            emit(
                coroutineScope {
                    macs.map { mac ->
                        async {
                            mac.id.takeIf { answersOverVpn(mac) }
                        }
                    }.awaitAll().filterNotNull().toSet()
                },
            )
            delay(VPN_PAUSE)
        }
    }.distinctUntilChanged()

    private suspend fun answersOverVpn(mac: SavedMac): Boolean {
        val helperId = mac.helperId?.takeIf { graph.helperStore.helper(it) != null }
        if (helperId != null && mac.otherAddresses.any { it.vpn && HelperProbe.findById(it.address, helperId) != null }) return true
        val byHand = mac.vpnHost ?: return false
        return graph.macRoute.answers(byHand, mac.port)
    }

    fun hasPassword(mac: SavedMac): Boolean = graph.vault.hasPassword(mac.id)

    fun needsConfirmation(mac: SavedMac): Boolean = graph.vault.lockOf(mac.id) == CredentialVault.Lock.USER

    /** A cipher the user must confirm before [openPassword], or null if the saved password can no longer be opened. */
    fun cipherToOpen(mac: SavedMac): Cipher? = graph.vault.cipherToOpen(mac)

    /** Opens a saved password with a confirmed cipher and hands it to the next session. */
    fun openPassword(mac: SavedMac, confirmed: Cipher): Boolean {
        val password = graph.vault.password(mac, confirmed) ?: return false
        graph.holdPassword(mac.id, password)
        return true
    }

    fun save(mac: SavedMac) {
        // A new address is a machine not yet seen.
        val edited = mac.keepingLearned(graph.macStore.find(mac.id))
        viewModelScope.launch { graph.macStore.save(edited) }
    }

    fun remove(mac: SavedMac) {
        graph.vault.forget(mac.id)
        viewModelScope.launch { graph.macStore.remove(mac.id) }
    }

    /**
     * Signs in with the given details, keeping the password only if the user asked. When saved passwords
     * need a fingerprint check, returns a cipher to confirm and pass to [finishSaving]; otherwise null.
     */
    fun prepareSignIn(mac: SavedMac, username: String, password: String, remember: Boolean): Cipher? {
        if (username != mac.username) save(mac.copy(username = username))
        graph.vault.forget(mac.id)
        graph.holdPassword(mac.id, password)
        if (!remember) return null
        if (!graph.settings.confirmPasswords.value) {
            graph.vault.storePassword(mac, password)
            return null
        }
        return graph.vault.cipherToSeal().also { if (it == null) Log.w("MacList", "the password was not saved: no key to seal it") }
    }

    fun finishSaving(mac: SavedMac, password: String, confirmed: Cipher) {
        graph.vault.storePassword(mac, password, confirmed)
    }

    /** Looks up a found Mac's address, then hands back a draft for the editor. */
    fun pick(found: FoundMac, onDraft: (MacDraft) -> Unit) {
        viewModelScope.launch {
            resolving.value = found.name
            val resolved = graph.discovery.resolve(found)
            resolving.value = null
            onDraft(
                if (resolved != null) MacDraft(name = resolved.name, host = resolved.host, port = resolved.port.toString())
                else MacDraft(name = found.name),
            )
        }
    }

    private companion object {
        val VPN_PAUSE = 15.seconds
    }
}
