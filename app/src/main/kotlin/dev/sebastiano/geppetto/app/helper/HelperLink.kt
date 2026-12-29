// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import android.os.Build
import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.data.MacAddress
import dev.sebastiano.geppetto.app.shortcuts.ShortcutSet
import dev.sebastiano.geppetto.app.ui.UiText
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Where a session stands with the Mac's helper. */
sealed interface HelperStatus {
    /** No helper for this Mac has announced itself (yet). */
    data object NotFound : HelperStatus

    /** A helper for this Mac is open for pairing; this phone is not paired with it. */
    data class CanPair(
        val helper: ResolvedHelper,
        /** The Mac shows a pairing code right now. False also when that is not known. */
        val showsCode: Boolean = false,
        /** This session can ask it to show a code. Never for another user's helper. */
        val takesRequests: Boolean = false,
    ) : HelperStatus

    /** Connected; [focusWatched] is false while the Mac's Accessibility permission is missing. */
    data class Connected(
        val computerName: String,
        val focusWatched: Boolean,
        /** The helper app's version, or `null` for one from before it said so. */
        val version: String? = null,
        /** Whether it can install a newer version that this phone sends. */
        val updatesItself: Boolean = false,
        /** Whether it is known to run for the session's user, on the session's Mac. What it says of the active field counts only then. */
        val isSessionUsers: Boolean = false,
    ) : HelperStatus

    /** A paired helper could not be reached or refused this phone. */
    data class Failed(val message: UiText) : HelperStatus
}

/**
 * One session's link to the Geppetto Helper on its Mac (docs/HELPER.md, "Wiring"). It looks for the
 * helper for the whole session, so a helper that opens its pairing window later is still found. It
 * never holds the session up: everything it learns arrives as state.
 */
class HelperLink(
    private val store: HelperPairingStore,
    private val discovery: HelperFinder,
    private val scope: CoroutineScope,
    private val macName: String,
    /** The address that the session uses. */
    private val macHost: () -> String,
    private val userName: String?,
    /** Steps for the session's log. Never the pairing code or a key. */
    private val log: (String) -> Unit = {},
    /** The helper with this ID told the Mac's addresses, one of which the session uses. */
    private val onAddresses: suspend (String, List<MacAddress>) -> Unit = { _, _ -> },
    /** The helper told the Mac's model. */
    private val onModel: suspend (String) -> Unit = {},
    private val ports: List<Int> = HelperProbe.PORTS,
    private val phoneName: String = Build.MODEL ?: "Android",
) : HelperConnection {
    private val _status = MutableStateFlow<HelperStatus>(HelperStatus.NotFound)
    override val status: StateFlow<HelperStatus> = _status.asStateFlow()

    private val _shortcuts = MutableStateFlow<ShortcutSet?>(null)

    /** The Mac's shortcuts as the helper read them; `null` until then. */
    val shortcuts: StateFlow<ShortcutSet?> = _shortcuts.asStateFlow()

    private val _focus = MutableStateFlow<HelperFocus?>(null)

    /** What has keyboard focus on the Mac; `null` when unknown. */
    val focus: StateFlow<HelperFocus?> = _focus.asStateFlow()

    private val _displays = MutableStateFlow<List<HelperDisplay>>(emptyList())
    val displays: StateFlow<List<HelperDisplay>> = _displays.asStateFlow()

    private val _spaces = MutableStateFlow<List<HelperDisplaySpaces>>(emptyList())

    /** The Mac's desktops, per display. */
    val spaces: StateFlow<List<HelperDisplaySpaces>> = _spaces.asStateFlow()

    private val connecting = Mutex()
    private var client: HelperClient? = null
    private var looking: Job? = null
    private var macAddresses: Set<String>? = null

    /**
     * A paired helper that said it does not know this phone. Anyone on the network can say that, so the
     * pairing stays saved, and this session only offers to pair again.
     */
    @Volatile private var refusedBy: String? = null

    /** Paired helpers that run for another user of the Mac. They say nothing about this session. */
    private val othersHelpers = ConcurrentHashMap.newKeySet<String>()

    /** Whether the Mac's address answered the last time; `null` before the first. */
    private var answers: Boolean? = null

    fun start() {
        if (looking != null) return
        log("helper: looking for one")
        looking = scope.launch {
            launch { probe() }
            val resolved = LinkedHashMap<String, ResolvedHelper>()
            discovery.found().collect { found ->
                for (helper in found) {
                    if (helper.serviceName in resolved) continue
                    discovery.resolve(helper)?.let { resolved[helper.serviceName] = it }
                }
                resolved.keys.retainAll(found.map { it.serviceName }.toSet())
                log("helper: Bonjour found ${found.size}, ${resolved.size} with an address")
                // Another user's helper leaves the choice to the ones that remain.
                do {
                    val rest = resolved.values.filter { it.helperId !in othersHelpers }
                    val match = matchHelper(rest, macName, addresses(), userName) ?: return@collect
                    onFound(match)
                } while (match.helperId in othersHelpers)
            }
        }
    }

    /** Keeps asking the session's own address, which works on networks that Bonjour does not reach. */
    private suspend fun probe() {
        var asked = 0
        while (true) {
            // After a failure the user decides when to try again, and reads why until then.
            // Another user's helper is no reason to stop: the session's user can open theirs at any time.
            val status = _status.value
            val isOthers = status is HelperStatus.Failed && status.message.id == R.string.helper_other_user
            if (status is HelperStatus.NotFound || status is HelperStatus.CanPair || isOthers) askNow()
            delay(if (asked++ < PROBES_IN_A_HURRY) PROBE_PAUSE else PROBE_LONG_PAUSE)
        }
    }

    /** Asks once. Returns whether a helper answered. */
    private suspend fun askNow(): Boolean {
        val answer = HelperProbe.find(macHost(), userName, ports, except = othersHelpers)
        val known = _status.value as? HelperStatus.CanPair
        if (answers != (answer != null)) log("helper: the Mac's address ${if (answer == null) "does not answer" else "answers on port ${answer.port}"}")
        answers = answer != null
        if (answer == null) {
            // The code may be gone from the Mac's screen, but Bonjour may still see the helper.
            if (known?.showsCode == true) _status.compareAndSet(known, known.copy(showsCode = false))
            return false
        }
        val helper = known?.helper?.takeIf { it.helperId == answer.id && it.port == answer.port }
            ?: ResolvedHelper(macHost(), answer.port, macName, if (answer.sameUser) userName.orEmpty() else "", answer.id)
        onFound(helper, answer.pairing, answer.takesRequests && answer.sameUser)
        return true
    }

    /** Looks for the helper at the user's request. Returns a message for the user if none answers. */
    override suspend fun lookNow(): UiText? {
        if (askNow() || _status.value != HelperStatus.NotFound) return null
        return UiText(R.string.helper_no_answer, macHost(), HelperProbe.PORTS.first(), HelperProbe.PORTS.last())
    }

    private suspend fun addresses(): Set<String> = macAddresses ?: withContext(Dispatchers.IO) {
        try {
            InetAddress.getAllByName(macHost()).mapNotNull { it.hostAddress }.toSet()
        } catch (_: IOException) {
            setOf(macHost())
        }
    }.also { macAddresses = it }

    private suspend fun onFound(helper: ResolvedHelper, showsCode: Boolean? = null, takesRequests: Boolean? = null) {
        if (client?.isOpen == true || helper.helperId in othersHelpers) return
        val paired = store.helper(helper.helperId)?.takeIf { it.id != refusedBy }
        if (paired == null) {
            // Bonjour does not say whether the code shows: keep what the helper itself said.
            val before = (_status.value as? HelperStatus.CanPair)?.takeIf { it.helper.helperId == helper.helperId }
            _status.value = HelperStatus.CanPair(helper, showsCode ?: before?.showsCode ?: false, takesRequests ?: before?.takesRequests ?: false)
        } else {
            connect(helper, paired)
        }
    }

    /** Reads the code of the helper with this [id] from the Mac's picture; see [findPairingCode]. */
    suspend fun readCode(id: String, read: suspend () -> String?): String? {
        val (code, time) = measureTimedValue { findPairingCode(id, read = read) }
        log("helper: ${if (code != null) "read the code from the picture" else "found no code in the picture"} after ${time.inWholeMilliseconds} ms")
        return code
    }

    /** Pairs with the helper using the code its menu shows. Returns a message for the user on failure. */
    suspend fun pair(code: String): UiText? {
        val helper = (_status.value as? HelperStatus.CanPair)?.helper ?: return UiText(R.string.helper_not_pairing)
        val paired = try {
            log("helper: pairing on port ${helper.port}")
            HelperPairing.pair(helper.host, helper.port, code, phoneName, store, helper.helperId)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            log("helper: pairing failed: ${error.javaClass.simpleName}")
            return whyNotPaired(error)
        }
        log("helper: paired")
        // In the link's own scope: the caller is a card that goes away once the status says connected.
        scope.launch { connect(helper, paired) }.join()
        return null
    }

    private suspend fun connect(helper: ResolvedHelper, paired: PairedHelper) = connecting.withLock {
        if (client?.isOpen == true) return@withLock
        val connected = try {
            HelperClient.connect(helper.host, helper.port, paired, store)
        } catch (error: CancellationException) {
            throw error
        } catch (_: HelperException.NotPaired) {
            log("helper: it no longer knows this phone")
            refusedBy = paired.id
            // Someone probably removed the phone on the Mac. The next look at the helper says whether it can show a code.
            _status.value = HelperStatus.CanPair(helper)
            return@withLock
        } catch (error: Exception) {
            log("helper: could not connect: $error")
            _status.value = HelperStatus.Failed(UiText(R.string.helper_not_connected, paired.computerName))
            return@withLock
        }
        // Events are not replayed: listen before asking for focus events.
        scope.launch(start = CoroutineStart.UNDISPATCHED) { connected.events.collect { onEvent(connected, it) } }
        // Until it is known whose helper this is, `client` stays as it was, so that another one can take its place.
        val (isSessionUsers, addresses) = try {
            isSessionUsers(connected, paired) to if ("addresses" in connected.features) toldAddresses(connected) else null
        } catch (error: CancellationException) {
            connected.close()
            throw error
        } catch (error: Exception) {
            // No answer is not the answer "unknown": it could be anyone's helper.
            log("helper: did not say whose it is: ${error.javaClass.simpleName}")
            connected.close()
            _status.value = HelperStatus.Failed(UiText(R.string.helper_not_connected, paired.computerName))
            return@withLock
        }
        if (isSessionUsers == false) {
            log("helper: it runs for another user of the Mac")
            connected.close()
            othersHelpers += paired.id
            _status.value = HelperStatus.Failed(UiText(R.string.helper_other_user, paired.computerName))
            return@withLock
        }
        client = connected
        refusedBy = null
        if (!connected.isOpen) {
            // It went away before anyone listened for that.
            onEvent(connected, HelperEvent.Disconnected)
            return@withLock
        }
        val isOnThisMac = isOnSessionsMac(helper.host, macHost(), addresses(), addresses.orEmpty())
        val watching = runCatching { connected.watchFocus() }.getOrDefault(false)
        _status.value = HelperStatus.Connected(
            paired.computerName, watching, connected.version, "update" in connected.features, isSessionUsers == true && isOnThisMac,
        )
        log(
            "helper: connected, version ${connected.version ?: "unknown"}, sees focus: $watching, " +
                "for the session's user: ${isSessionUsers ?: "unknown"}, on the session's Mac: ${if (isOnThisMac) "yes" else "unknown"}",
        )
        refresh(connected, shortcuts = true, displays = true, spaces = true)
        connected.model?.let { onModel(it) }
        // Two Macs can have the same name. Only this session's Mac has the session's address.
        if (addresses != null && addresses.any { it.address in addresses() }) onAddresses(paired.id, addresses)
    }

    /**
     * Whether the helper runs for the user that the session signed in as. `null` when the Mac cannot tell, such as
     * for a name that it does not list. Throws when the helper does not answer.
     */
    private suspend fun isSessionUsers(client: HelperClient, paired: PairedHelper): Boolean? {
        val user = userName?.takeIf { it.isNotBlank() } ?: return null
        if ("account" in client.features) return client.isAccountOf(user)
        // A helper from before 0.5.0 told only its user's short name, when it was paired.
        return true.takeIf { paired.userName.equals(user, ignoreCase = true) }
    }

    private suspend fun toldAddresses(client: HelperClient): List<MacAddress>? = try {
        client.addresses().also { told -> log("helper: told ${told.size} addresses, ${told.count { it.vpn }} for a VPN") }
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        log("helper: did not tell its addresses: ${error.javaClass.simpleName}")
        null
    }

    private suspend fun onEvent(client: HelperClient, event: HelperEvent) {
        // The end of a connection that was already replaced says nothing about the new one.
        if (this.client !== client) return
        when (event) {
            is HelperEvent.Focus -> _focus.value = event.focus
            HelperEvent.ShortcutsChanged -> refresh(client, shortcuts = true)
            HelperEvent.DisplaysChanged -> refresh(client, displays = true)
            HelperEvent.SpacesChanged -> refresh(client, spaces = true)
            HelperEvent.Disconnected -> {
                this.client = null
                _focus.value = null
                log("helper: disconnected")
                _status.value = HelperStatus.Failed(UiText(R.string.helper_disconnected))
            }
            is HelperEvent.Other -> Unit
        }
    }

    private suspend fun refresh(client: HelperClient, shortcuts: Boolean = false, displays: Boolean = false, spaces: Boolean = false) {
        // Each answer is optional: a helper that cannot read one thing still helps with the rest.
        if (shortcuts) runCatching { client.shortcuts() }.onSuccess { _shortcuts.value = it }
        if (displays) runCatching { client.displays() }.onSuccess { _displays.value = it }
        if (spaces) runCatching { client.spaces() }.onSuccess { _spaces.value = it }
    }

    override suspend fun update(zip: ByteArray, progress: (Float) -> Unit) {
        (client ?: throw HelperException.Closed()).update(zip, progress)
    }

    /** Looks for the helper again, after it disconnected, could not be reached or was updated. */
    override fun retry() {
        looking?.cancel()
        looking = null
        val old = client
        client = null
        old?.close()
        _focus.value = null
        _status.value = HelperStatus.NotFound
        macAddresses = null
        refusedBy = null
        othersHelpers.clear()
        start()
    }

    fun close() {
        looking?.cancel()
        client?.close()
        client = null
    }

    private companion object {
        val PROBE_PAUSE = 3.seconds
        val PROBE_LONG_PAUSE = 10.seconds
        const val PROBES_IN_A_HURRY = 40
    }
}

/**
 * The helper among [resolved] that runs on the session's Mac: by computer name first, then by
 * address. Several users on one Mac each run a helper; [userName] picks the session's.
 */
internal fun matchHelper(resolved: List<ResolvedHelper>, macName: String, macAddresses: Set<String>, userName: String?): ResolvedHelper? {
    fun choose(candidates: List<ResolvedHelper>) =
        candidates.firstOrNull { userName != null && it.userName.equals(userName, ignoreCase = true) } ?: candidates.singleOrNull()
    return choose(resolved.filter { it.computerName.equals(macName, ignoreCase = true) })
        ?: choose(resolved.filter { it.host in macAddresses })
}

/**
 * Whether a helper is known to run on the session's own Mac: it answers at the session's address, or
 * [told] that address as one of its Mac's. A computer name is not enough, because two Macs can share one.
 */
internal fun isOnSessionsMac(helperHost: String, macHost: String, macAddresses: Set<String>, told: List<MacAddress>): Boolean =
    helperHost.equals(macHost, ignoreCase = true) || helperHost in macAddresses || told.any { it.address in macAddresses }

/** Why pairing failed, for the user. */
internal fun whyNotPaired(error: Exception): UiText = when (error) {
    is HelperException.WrongCode ->
        if (error.triesLeft > 0) UiText.plural(R.plurals.pair_wrong_code, error.triesLeft) else UiText(R.string.pair_wrong_code_last)
    is HelperException.PairingClosed -> UiText(R.string.pair_closed)
    is HelperException.Busy -> UiText(R.string.pair_busy)
    is HelperException.NotAuthenticated -> UiText(R.string.pair_not_proved)
    is IllegalArgumentException -> UiText(R.string.pair_six_digits)
    else -> UiText(R.string.pair_unreachable, error.message ?: error.javaClass.simpleName)
}
