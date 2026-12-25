// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * The network that the phone uses, and what carries it. A VPN stays the same network when the phone goes
 * from Wi-Fi to mobile, or gets either back. Only [carriers] shows that.
 */
data class PhoneNetwork(val network: Network, val carriers: Set<Int>) {
    /** Whether this can reach something. A VPN stays up without Wi-Fi and mobile, but leads nowhere. */
    val leadsSomewhere: Boolean get() = carriers.isNotEmpty()

    companion object {
        private val CARRIERS = listOf(NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_CELLULAR, NetworkCapabilities.TRANSPORT_ETHERNET)

        internal fun of(network: Network, capabilities: NetworkCapabilities?) =
            PhoneNetwork(network, CARRIERS.filterTo(mutableSetOf()) { capabilities?.hasTransport(it) == true })
    }
}

/** The network that the phone uses now, or `null` when it has none. */
fun currentNetwork(context: Context): PhoneNetwork? {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    return connectivity.activeNetwork?.let { PhoneNetwork.of(it, connectivity.getNetworkCapabilities(it)) }
}

/** The network that the phone uses, now and after each change. */
fun networks(context: Context): Flow<PhoneNetwork> = callbackFlow {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    val callback = object : ConnectivityManager.NetworkCallback() {
        // Android calls this for each new network too, right after onAvailable.
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            trySend(PhoneNetwork.of(network, networkCapabilities))
        }
    }
    connectivity.registerDefaultNetworkCallback(callback)
    awaitClose { connectivity.unregisterNetworkCallback(callback) }
}.distinctUntilChanged()
