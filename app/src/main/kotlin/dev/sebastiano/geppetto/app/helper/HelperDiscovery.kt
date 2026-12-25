// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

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

/** A helper that announces itself on the local network. */
class FoundHelper internal constructor(internal val service: NsdServiceInfo) {
    val serviceName: String get() = service.serviceName
}

/** Where a helper can be reached, and what its Bonjour record says about it. */
data class ResolvedHelper(
    val host: String,
    val port: Int,
    /** The Mac's computer name. */
    val computerName: String,
    /** The short name of the user whose session the helper runs in. */
    val userName: String,
    /** The helper's key ID; matches [PairedHelper.id] once paired. */
    val helperId: String,
)

/** Where [HelperLink] learns of the helpers on this network. [HelperDiscovery] is the real one. */
interface HelperFinder {
    fun found(): Flow<List<FoundHelper>>

    suspend fun resolve(helper: FoundHelper): ResolvedHelper?
}

/** Finds helpers that announce `_geppetto-helper._tcp` with Bonjour. */
class HelperDiscovery(context: Context) : HelperFinder {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val executor = Executors.newSingleThreadExecutor()

    override fun found(): Flow<List<FoundHelper>> = callbackFlow {
        val services = linkedMapOf<String, NsdServiceInfo>()
        fun publish() = trySend(services.values.map(::FoundHelper))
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

    /** The address and record of [helper], or `null` if it does not answer within a few seconds. */
    override suspend fun resolve(helper: FoundHelper): ResolvedHelper? = withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) resolveWithCallback(helper) else resolveLegacy(helper)
    }

    /**
     * The helper to use for a session with [computerName], signed in as [userName]: several users
     * on one Mac each run their own helper. Matches names case-insensitively.
     */
    fun pick(resolved: List<ResolvedHelper>, computerName: String, userName: String?): ResolvedHelper? {
        val onMac = resolved.filter { it.computerName.equals(computerName, ignoreCase = true) }
        return onMac.firstOrNull { userName != null && it.userName.equals(userName, ignoreCase = true) } ?: onMac.singleOrNull()
    }

    @Suppress("NewApi")
    private suspend fun resolveWithCallback(helper: FoundHelper): ResolvedHelper? = suspendCancellableCoroutine { continuation ->
        val callback = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                if (continuation.isActive) continuation.resume(null)
            }
            override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                // Prefer IPv4: an IPv6 link-local address needs its scope, which a typed address loses.
                val address = serviceInfo.hostAddresses.sortedBy { it is Inet6Address }.firstOrNull() ?: return
                runCatching { nsd.unregisterServiceInfoCallback(this) }
                val host = address.hostAddress ?: return
                if (continuation.isActive) continuation.resume(record(serviceInfo, host))
            }
            override fun onServiceLost() = Unit
            override fun onServiceInfoCallbackUnregistered() = Unit
        }
        nsd.registerServiceInfoCallback(helper.service, executor, callback)
        continuation.invokeOnCancellation { runCatching { nsd.unregisterServiceInfoCallback(callback) } }
    }

    @Suppress("DEPRECATION")
    private suspend fun resolveLegacy(helper: FoundHelper): ResolvedHelper? = suspendCancellableCoroutine { continuation ->
        nsd.resolveService(
            helper.service,
            object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    if (continuation.isActive) continuation.resume(null)
                }
                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    val host = serviceInfo.host?.hostAddress
                    if (continuation.isActive) continuation.resume(host?.let { record(serviceInfo, it) })
                }
            },
        )
    }

    private fun record(info: NsdServiceInfo, host: String): ResolvedHelper {
        fun text(key: String) = info.attributes[key]?.toString(Charsets.UTF_8).orEmpty()
        return ResolvedHelper(host, info.port, text("computer"), text("user"), text("id"))
    }

    private companion object {
        const val SERVICE_TYPE = "_geppetto-helper._tcp"
        const val RESOLVE_TIMEOUT_MS = 5_000L
    }
}
