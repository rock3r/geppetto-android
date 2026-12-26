// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import dev.sebastiano.geppetto.app.data.MacCode
import dev.sebastiano.geppetto.app.data.SavedMac
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** A Mac from a scanned code, ready to save. [problem] says why its helper is not paired, if it is not. */
data class ScannedMac(val mac: SavedMac, val problem: String?)

/**
 * Pairs with the helper of a scanned [code], at whichever of its addresses answers, and makes the Mac to
 * save. One of the [saved] Macs is updated if it is the same.
 */
suspend fun addScanned(
    code: MacCode,
    saved: List<SavedMac>,
    phoneName: String,
    store: HelperPairingStore,
    ports: List<Int> = HelperProbe.PORTS,
): ScannedMac {
    val problem = pairWith(code, phoneName, store, ports)
    // The helper has the key that the code names, so the addresses are of the Mac that showed it.
    val isPaired = problem == null
    val sameHelper = saved.firstOrNull { it.helperId == code.helperId }
    // Anyone can print a code with the ID of a known helper. Without its key, the code changes nothing.
    if (!isPaired && sameHelper != null) return ScannedMac(sameHelper, problem.takeIf { store.helper(code.helperId) == null })
    val known = sameHelper
        ?: saved.firstOrNull { mac -> code.addresses.any { it.address.equals(mac.host, ignoreCase = true) || it.address.equals(mac.vpnHost, ignoreCase = true) } }
    val mac = known ?: SavedMac(
        name = code.name, host = code.addresses.first().address, username = code.user,
    )
    val others = code.addresses.filterNot { it.address.equals(mac.host, ignoreCase = true) }
    // Every Mac that the helper runs on can prove itself. Asking for that keeps the password safe if the code lies.
    val withModel = mac.copy(model = code.model ?: mac.model, provedItself = true)
    val result = when {
        isPaired -> withModel.copy(helperId = code.helperId, otherAddresses = others)
        // Without the helper, an address counts only if the user gave it. Scanning it is giving it.
        else -> withModel.copy(vpnHost = mac.vpnHost ?: others.firstOrNull { it.vpn }?.address)
    }
    return ScannedMac(result, problem)
}

private suspend fun pairWith(code: MacCode, phoneName: String, store: HelperPairingStore, ports: List<Int>): String? {
    val (address, port) = coroutineScope {
        code.addresses.map { async { HelperProbe.findById(it.address, code.helperId, ports)?.let { port -> it.address to port } } }.awaitAll()
    }.firstNotNullOfOrNull { it } ?: return "The phone cannot reach it from this network. Use the Mac's network, or a VPN."
    // Paired already: then the helper can prove itself without the code, unless the Mac has forgotten this phone.
    store.helper(code.helperId)?.let { paired ->
        try {
            HelperClient.connect(address, port, paired, store).close()
            return null
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
        }
    }
    return try {
        HelperPairing.pair(address, port, code.pairingCode, phoneName, store, code.helperId)
        null
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        if (error is HelperException.WrongCode || error is HelperException.PairingClosed) "The code is too old. Choose Pair a Phone on the Mac, and scan again."
        else whyNotPaired(error)
    }
}
