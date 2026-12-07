// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.marionette.app.ui.maclist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.sebastiano.marionette.app.AppGraph
import dev.sebastiano.marionette.app.data.FoundMac
import dev.sebastiano.marionette.app.data.SavedMac
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MacListViewModel(private val graph: AppGraph) : ViewModel() {
    private val resolving = MutableStateFlow<String?>(null)

    val state: StateFlow<MacListState> = combine(graph.macStore.macs, graph.discovery.found(), resolving) { saved, found, resolvingName ->
        val savedNames = saved.map { it.name.lowercase() }.toSet()
        MacListState(saved, found.filterNot { it.name.lowercase() in savedNames }, resolvingName)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MacListState(graph.macStore.macs.value, emptyList()))

    fun hasPassword(mac: SavedMac): Boolean = graph.vault.hasPassword(mac.id)

    fun save(mac: SavedMac) {
        viewModelScope.launch { graph.macStore.save(mac) }
    }

    fun remove(mac: SavedMac) {
        graph.vault.forget(mac.id)
        viewModelScope.launch { graph.macStore.remove(mac.id) }
    }

    /** Signs in with the given details, keeping the password only if the user asked. */
    fun prepareSignIn(mac: SavedMac, username: String, password: String, remember: Boolean) {
        if (username != mac.username) save(mac.copy(username = username))
        if (remember) graph.vault.storePassword(mac.id, password) else graph.vault.forget(mac.id)
        graph.holdPassword(mac.id, password)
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
