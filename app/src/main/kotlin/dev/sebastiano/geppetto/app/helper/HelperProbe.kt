// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import org.json.JSONObject

/**
 * Asks a Mac's address whether a helper runs there. Bonjour stays on the local network, so this is
 * how a helper is found over a VPN or another tunnel (docs/HELPER.md, "Other networks").
 */
object HelperProbe {
    /** The ports a helper listens on; the same list as `HelperServer.ports`. */
    val PORTS = listOf(43788, 43789, 43790, 43791)
    private const val TIMEOUT_MS = 4_000

    /** What a helper answers. It is not proven: pairing and connecting do that. */
    data class Answer(
        val port: Int,
        val id: String,
        /** Its pairing window is open. */
        val pairing: Boolean,
        /** It runs for the user that the session is signed in as. */
        val sameUser: Boolean,
        /** It shows a code when a request arrives in its folder; see [HelperCodeRequest]. */
        val takesRequests: Boolean = false,
    )

    /** The helper at [host] for a session of [userName], or `null` if none answers. Ignores the helpers with the IDs in [except]. */
    suspend fun find(host: String, userName: String?, ports: List<Int> = PORTS, except: Set<String> = emptySet()): Answer? =
        choose(askAll(host, userName, ports).filter { it.id !in except })

    /** The port at [host] of the helper that says it has this [id], or `null`. */
    suspend fun findById(host: String, id: String, ports: List<Int> = PORTS): Int? = askAll(host, null, ports).firstOrNull { it.id == id }?.port

    private suspend fun askAll(host: String, userName: String?, ports: List<Int>): List<Answer> = coroutineScope {
        ports.map { port -> async { ask(host, port, userName) } }.awaitAll().filterNotNull()
    }

    /** Several users on one Mac each run a helper. As with Bonjour, one alone is taken for the right one. */
    internal fun choose(answers: List<Answer>): Answer? = answers.firstOrNull { it.sameUser } ?: answers.singleOrNull()

    private suspend fun ask(host: String, port: Int, userName: String?): Answer? = try {
        runInterruptible(Dispatchers.IO) {
            val question = JSONObject().put("type", "who").put("version", HelperClient.PROTOCOL_VERSION).put("user", userName.orEmpty())
            val greeting = greetHelper(host, port, TIMEOUT_MS, question)
            greeting.socket.use {
                val answer = greeting.reply
                val id = answer.optString("id")
                if (answer.optString("type") != "helper" || id.isEmpty()) null
                else Answer(port, id, answer.optBoolean("pairing"), answer.optBoolean("sameUser"), answer.optBoolean("codeRequests"))
            }
        }
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        // Nothing listens there, or it is something else.
        null
    }
}
