// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.report

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo

/**
 * The phone's network now, in one line: its kind, and how good the Wi-Fi link is. Never the
 * network's name or address. Over a VPN, Android tells only about the VPN and not the Wi-Fi below it.
 */
fun describeNetwork(context: Context): String = runCatching {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    val active = connectivity.activeNetwork
    val capabilities = active?.let(connectivity::getNetworkCapabilities) ?: return "Network: none"
    val kinds = listOf(
        NetworkCapabilities.TRANSPORT_WIFI to "Wi-Fi", NetworkCapabilities.TRANSPORT_CELLULAR to "mobile",
        NetworkCapabilities.TRANSPORT_ETHERNET to "Ethernet", NetworkCapabilities.TRANSPORT_VPN to "VPN",
    ).filter { capabilities.hasTransport(it.first) }.joinToString { it.second }
    buildString {
        append("Network: $kinds; metered: ${!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)}")
        connectivity.getLinkProperties(active)?.let { append("; largest packet: ${if (it.mtu > 0) it.mtu else "not said"}") }
        val wifi = capabilities.transportInfo as? WifiInfo
        if (wifi != null) append(wifiQuality(wifi.rssi, wifi.frequency, wifi.rxLinkSpeedMbps, wifi.txLinkSpeedMbps))
    }
}.getOrElse { "Network: could not be read: $it" }

/** Signal in dBm: about -50 is strong, and below -70 is weak. Android gives values out of range for what it does not know. */
internal fun wifiQuality(signal: Int, frequency: Int, down: Int, up: Int): String = buildString {
    append("; signal: ${if (signal in -126..-1) "$signal dBm" else "not said"}")
    append("; channel: ${if (frequency > 0) "$frequency MHz" else "not said"}")
    append("; link speed: ${speed(down)} down, ${speed(up)} up")
}

private fun speed(megabits: Int) = if (megabits > 0) "$megabits Mbit/s" else "not said"
