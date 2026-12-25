// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** The network that the phone uses now, or `null` when it has none. A VPN counts as a network. */
fun currentNetwork(context: Context): Network? = context.getSystemService(ConnectivityManager::class.java).activeNetwork

/** Each network that the phone starts to use, the current one first. */
fun networks(context: Context): Flow<Network> = callbackFlow {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            trySend(network)
        }
    }
    connectivity.registerDefaultNetworkCallback(callback)
    awaitClose { connectivity.unregisterNetworkCallback(callback) }
}
