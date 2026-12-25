// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import dev.sebastiano.geppetto.app.data.SavedMac
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Finds the address that reaches a saved Mac from the phone's network of now (docs/HELPER.md, "The
 * Mac's other addresses"). The usual address comes first. Another one counts only if the Mac's paired
 * helper proves itself there, because on another network the address can belong to another computer.
 * An address that the user gave only has to answer: the login there still has to prove that it is the Mac.
 */
class MacRoute(private val store: HelperPairingStore, private val ports: List<Int> = HelperProbe.PORTS) {
    /** The address to connect to, or `null` if none answered. */
    suspend fun find(mac: SavedMac): String? {
        val helper = mac.helperId?.let(store::helper)
        val others = if (helper != null) mac.otherHosts else listOfNotNull(mac.vpnHost)
        if (others.isEmpty()) return mac.host
        return chooseRoute(
            mac.host, others, { answers(mac.host, mac.port) },
            { address -> if (address == mac.vpnHost) answers(address, mac.port) else helper != null && isThisMac(address, helper) },
        )
    }

    /** Whether the helper with [helper]'s key runs at [address], and says that the address is its Mac's. */
    internal suspend fun isThisMac(address: String, helper: PairedHelper): Boolean {
        val port = HelperProbe.findById(address, helper.id, ports) ?: return false
        // Not cancellable, so that an open connection is never left behind. Each step has its own time limit.
        return withContext(NonCancellable) {
            runCatching {
                HelperClient.connect(address, port, helper, store).use { client ->
                    // The key alone would also pass through a computer that only forwards to the Mac.
                    "addresses" in client.features && client.addresses().any { it.address == address }
                }
            }.getOrDefault(false)
        }
    }

    /** Whether something accepts connections there. It says nothing about what it is. */
    suspend fun answers(host: String, port: Int): Boolean = answersFrom(host, port) != null

    /** The phone's own address on the network that reached [host], or `null` if nothing accepts connections there. */
    suspend fun answersFrom(host: String, port: Int): InetAddress? = withContext(Dispatchers.IO) {
        runCatching {
            Socket().use {
                it.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
                it.localAddress
            }
        }.getOrNull()
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 8_000
    }
}

/**
 * [usual] if it answers within [headStart]. After that, the first that works of [usual] and [others],
 * or `null` if none does within [limit].
 */
internal suspend fun chooseRoute(
    usual: String,
    others: List<String>,
    usualAnswers: suspend () -> Boolean,
    isThisMac: suspend (String) -> Boolean,
    headStart: Duration = 1.seconds,
    limit: Duration = 10.seconds,
): String? {
    // A scope of its own: a socket that still waits for an answer must not hold up the result.
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    try {
        return withTimeoutOrNull(limit) {
            val first = scope.async { usual.takeIf { usualAnswers() } }
            withTimeoutOrNull(headStart) { first.await() }?.let { return@withTimeoutOrNull it }
            val waiting = (listOf(first) + others.map { address -> scope.async { address.takeIf { isThisMac(it) } } }).toMutableList()
            while (waiting.isNotEmpty()) {
                val (done, address) = select { waiting.forEach { job -> job.onAwait { job to it } } }
                if (address != null) return@withTimeoutOrNull address
                waiting -= done
            }
            null
        }
    } finally {
        scope.cancel()
    }
}
