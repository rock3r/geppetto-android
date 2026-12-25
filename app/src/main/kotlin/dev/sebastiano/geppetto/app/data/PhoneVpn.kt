// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.InetAddress

/** The VPN that the phone uses now. Android runs one at a time. [addresses] are the phone's own in it. */
class PhoneVpn(val addresses: Set<InetAddress>) {
    /**
     * Tailscale gives every device an address in fd7a:115c:a1e0::/48. Its IPv4 range is no proof, because
     * other VPNs and mobile networks use it too.
     */
    val isTailscale: Boolean = addresses.any { address -> address.address.let { it.size == 16 && it.copyOf(6).contentEquals(TAILSCALE) } }

    companion object {
        private val TAILSCALE = byteArrayOf(0xfd.toByte(), 0x7a, 0x11, 0x5c, 0xa1.toByte(), 0xe0.toByte())

        /** The VPN that carries the app's traffic, or `null` if there is none. */
        fun of(context: Context): PhoneVpn? = runCatching {
            val connectivity = context.getSystemService(ConnectivityManager::class.java)
            val network = connectivity.activeNetwork
            if (connectivity.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) != true) return null
            PhoneVpn(connectivity.getLinkProperties(network)?.linkAddresses.orEmpty().map { it.address }.toSet())
        }.getOrNull()
    }
}
