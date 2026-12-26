// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.maclist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.util.Log
import dev.sebastiano.geppetto.app.AppGraph
import dev.sebastiano.geppetto.app.data.CredentialVault
import dev.sebastiano.geppetto.app.data.FoundMac
import dev.sebastiano.geppetto.app.data.MacCode
import dev.sebastiano.geppetto.app.data.MacModelQuery
import dev.sebastiano.geppetto.app.helper.addScanned
import android.os.Build
import dev.sebastiano.geppetto.app.ui.UiText
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.asStateFlow
import dev.sebastiano.geppetto.app.data.PhoneVpn
import dev.sebastiano.geppetto.app.data.SavedMac
import dev.sebastiano.geppetto.app.data.tailnetOffers
import dev.sebastiano.geppetto.app.helper.HelperProbe
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.crypto.Cipher

/** A scanned Mac on its way into the list. With a [problem], it is there, but its helper is not paired. */
data class Adding(val name: String, val problem: UiText? = null)

class MacListViewModel(private val graph: AppGraph) : ViewModel() {
    private val resolving = MutableStateFlow<String?>(null)

    private val found = graph.discovery.found().shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    /** The models of the Macs found so far, by name. */
    private val models = MutableStateFlow<Map<String, String>>(emptyMap())

    private val listed: Flow<MacListState> = combine(graph.macStore.macs, foundWithModels(), resolving, overVpn(), models) { saved, found, resolvingName, overVpn, models ->
        val savedNames = saved.map { it.name.lowercase() }.toSet()
        val foundNames = found.map { it.name.lowercase() }.toSet()
        MacListState(
            saved,
            found.filterNot { it.name.lowercase() in savedNames },
            resolvingName,
            reach = overVpn + saved.filter { it.name.lowercase() in foundNames }.associate { it.id to Reach.ThisNetwork },
            models = models,
        )
    }

    val state: StateFlow<MacListState> = combine(listed, tailnet()) { list, tailnet -> list.copy(tailnet = tailnet) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MacListState(graph.macStore.macs.value, emptyList()))

    /** The found Macs. Meanwhile, asks each for its model, and keeps it with the saved Mac of that name. */
    private fun foundWithModels(): Flow<List<FoundMac>> = channelFlow {
        launch {
            combine(models, graph.macStore.macs) { models, saved ->
                saved.mapNotNull { mac -> models.entries.firstOrNull { it.key.equals(mac.name, ignoreCase = true) }?.let { mac.id to it.value } }
            }.collect { known -> for ((id, model) in known) graph.macStore.learnModel(id, model) }
        }
        val asking = mutableSetOf<String>()
        found.collect { macs ->
            send(macs)
            for (mac in macs) {
                if (mac.name in models.value || !asking.add(mac.name)) continue
                launch {
                    MacModelQuery.ask(mac)?.let { model -> models.update { it + (mac.name to model) } }
                    asking -= mac.name
                }
            }
        }
    }

    /** The Macs of the tailnet that are not in the list yet, asked for again while the list shows. */
    private fun tailnet(): Flow<TailnetSection> = channelFlow {
        launch {
            while (true) {
                graph.tailnet.refresh()
                delay(TAILNET_PAUSE)
            }
        }
        val phoneIsOn = flow {
            while (true) {
                emit(graph.vpn()?.isTailscale == true)
                delay(PHONE_PAUSE)
            }
        }.distinctUntilChanged()
        combine(graph.tailnet.state, graph.macStore.macs, phoneIsOn) { tailnet, saved, on ->
            TailnetSection(tailnetOffers(tailnet.macs, saved), tailnet.problem, phoneIsOn = on)
        }.collect { send(it) }
    }.onStart { emit(TailnetSection()) }.distinctUntilChanged()

    /**
     * The saved Macs that answer through a VPN, asked again while the list shows. Only a hint for the
     * list: a session checks for itself what is there.
     */
    private fun overVpn(): Flow<Map<String, Reach>> = flow {
        emit(emptyMap())
        while (true) {
            val vpn = graph.vpn()
            val macs = if (vpn != null) graph.macStore.macs.value else emptyList()
            val answering = coroutineScope { macs.map { mac -> async { mac.id.takeIf { vpn != null && answersOverVpn(mac, vpn) } } }.awaitAll().filterNotNull() }
            emit(answering.associateWith { if (vpn?.isTailscale == true) Reach.Tailscale else Reach.Vpn })
            delay(VPN_PAUSE)
        }
    }.distinctUntilChanged()

    private suspend fun answersOverVpn(mac: SavedMac, vpn: PhoneVpn): Boolean {
        val helperId = mac.helperId?.takeIf { graph.helperStore.helper(it) != null }
        if (helperId != null && mac.otherAddresses.any { it.vpn && HelperProbe.findById(it.address, helperId) != null }) return true
        if (mac.vpnHost != null && graph.macRoute.answers(mac.vpnHost, mac.port)) return true
        // A VPN can also put the phone on the Mac's own network. Then the usual address answers through it.
        return graph.macRoute.answersFrom(mac.host, mac.port) in vpn.addresses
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

    private val _adding = MutableStateFlow<Adding?>(null)

    /** A scanned Mac that is being added. */
    val adding: StateFlow<Adding?> = _adding.asStateFlow()
    private var addingJob: Job? = null

    /** Adds the Mac of a scanned code, and pairs with its helper. */
    fun addScanned(code: MacCode) {
        addingJob?.cancel()
        _adding.value = Adding(code.name)
        addingJob = viewModelScope.launch {
            val scanned = addScanned(code, graph.macStore.macs.value, Build.MODEL ?: "Android", graph.helperStore)
            graph.macStore.save(scanned.mac)
            _adding.value = scanned.problem?.let { Adding(scanned.mac.name, it) }
        }
    }

    /** The user closed the dialog: stop adding, if that still goes on. */
    fun stopAdding() {
        addingJob?.cancel()
        _adding.value = null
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
        val PHONE_PAUSE = 5.seconds
        val TAILNET_PAUSE = 60.seconds
    }
}
