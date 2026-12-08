// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.maclist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.util.Log
import dev.sebastiano.geppetto.app.AppGraph
import dev.sebastiano.geppetto.app.data.CredentialVault
import dev.sebastiano.geppetto.app.data.FoundMac
import dev.sebastiano.geppetto.app.data.SavedMac
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.crypto.Cipher

class MacListViewModel(private val graph: AppGraph) : ViewModel() {
    private val resolving = MutableStateFlow<String?>(null)

    val state: StateFlow<MacListState> = combine(graph.macStore.macs, graph.discovery.found(), resolving) { saved, found, resolvingName ->
        val savedNames = saved.map { it.name.lowercase() }.toSet()
        MacListState(saved, found.filterNot { it.name.lowercase() in savedNames }, resolvingName)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MacListState(graph.macStore.macs.value, emptyList()))

    val confirmPasswords: StateFlow<Boolean> = graph.settings.confirmPasswords

    fun canConfirmPasswords(): Boolean = graph.settings.canConfirm()

    /** Turns the fingerprint check on or off. Saved passwords were sealed for the old choice, so they are forgotten. */
    fun setConfirmPasswords(on: Boolean) {
        if (on == confirmPasswords.value) return
        graph.settings.setConfirmPasswords(on)
        graph.vault.forgetAll()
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
        // What a Mac proved belongs to its address: a new address is a machine not yet seen.
        val before = graph.macStore.find(mac.id)
        val proved = before != null && before.provedItself && before.host.equals(mac.host, ignoreCase = true) && before.port == mac.port
        viewModelScope.launch { graph.macStore.save(mac.copy(provedItself = proved)) }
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
        if (!confirmPasswords.value) {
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
}
