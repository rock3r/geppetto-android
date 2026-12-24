// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.report

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager

/**
 * The phone's network now, in one line: its kind, and how good the Wi-Fi link is. Never the
 * network's name or address. Over a VPN it is the Wi-Fi below, when the phone is on one.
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
        // Not from the capabilities: their copy can keep an old signal for minutes, and a VPN's has none.
        @Suppress("DEPRECATION")
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)?.connectionInfo
        if (wifi != null && wifi.frequency > 0) append(wifiQuality(wifi.rssi, wifi.frequency, wifi.rxLinkSpeedMbps, wifi.txLinkSpeedMbps))
    }
}.getOrElse { "Network: could not be read: $it" }

/** Whether the app's traffic goes through a VPN on this phone. */
fun isOnVpn(context: Context): Boolean = runCatching {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    connectivity.getNetworkCapabilities(connectivity.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
}.getOrDefault(false)

/** Signal in dBm: about -50 is strong, and below -70 is weak. Android gives values out of range for what it does not know. */
internal fun wifiQuality(signal: Int, frequency: Int, down: Int, up: Int): String = buildString {
    append("; signal: ${if (signal in -126..-1) "$signal dBm" else "not said"}")
    append("; channel: ${if (frequency > 0) "$frequency MHz" else "not said"}")
    append("; link speed: ${speed(down)} down, ${speed(up)} up")
}

private fun speed(megabits: Int) = if (megabits > 0) "$megabits Mbit/s" else "not said"
