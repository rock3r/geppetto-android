// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.marionette.app.data

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import java.net.Inet6Address
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** A Mac that announces Screen Sharing on the local network. */
class FoundMac internal constructor(internal val service: NsdServiceInfo) {
    val name: String get() = service.serviceName
}

/** Where a found Mac can be reached. */
data class ResolvedMac(val name: String, val host: String, val port: Int)

/**
 * Finds Macs that announce Screen Sharing with Bonjour (`_rfb._tcp`). Only names are collected while
 * browsing; the address is resolved when the user picks one, so the list holds no stale addresses.
 */
class MacDiscovery(context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val executor = Executors.newSingleThreadExecutor()

    fun found(): Flow<List<FoundMac>> = callbackFlow {
        val services = linkedMapOf<String, NsdServiceInfo>()
        fun publish() = trySend(services.values.map(::FoundMac))
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                close()
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                services[serviceInfo.serviceName] = serviceInfo
                publish()
            }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                if (services.remove(serviceInfo.serviceName) != null) publish()
            }
        }
        publish()
        nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        awaitClose { runCatching { nsd.stopServiceDiscovery(listener) } }
    }

    /** The address of [mac], or `null` if it does not answer within a few seconds. */
    suspend fun resolve(mac: FoundMac): ResolvedMac? = withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) resolveWithCallback(mac) else resolveLegacy(mac)
    }

    @Suppress("NewApi")
    private suspend fun resolveWithCallback(mac: FoundMac): ResolvedMac? = suspendCancellableCoroutine { continuation ->
        val callback = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                if (continuation.isActive) continuation.resume(null)
            }
            override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                // Prefer IPv4: an IPv6 link-local address needs its scope, which a typed address loses.
                val address = serviceInfo.hostAddresses.sortedBy { it is Inet6Address }.firstOrNull() ?: return
                runCatching { nsd.unregisterServiceInfoCallback(this) }
                if (continuation.isActive) continuation.resume(ResolvedMac(mac.name, address.hostAddress ?: return, serviceInfo.port))
            }
            override fun onServiceLost() = Unit
            override fun onServiceInfoCallbackUnregistered() = Unit
        }
        nsd.registerServiceInfoCallback(mac.service, executor, callback)
        continuation.invokeOnCancellation { runCatching { nsd.unregisterServiceInfoCallback(callback) } }
    }

    @Suppress("DEPRECATION")
    private suspend fun resolveLegacy(mac: FoundMac): ResolvedMac? = suspendCancellableCoroutine { continuation ->
        nsd.resolveService(
            mac.service,
            object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    if (continuation.isActive) continuation.resume(null)
                }
                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    val host = serviceInfo.host?.hostAddress
                    if (continuation.isActive) continuation.resume(host?.let { ResolvedMac(mac.name, it, serviceInfo.port) })
                }
            },
        )
    }

    private companion object {
        const val SERVICE_TYPE = "_rfb._tcp"
        const val RESOLVE_TIMEOUT_MS = 5_000L
    }
}
