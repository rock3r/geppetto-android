// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException
import org.json.JSONObject

/** A Mac in the user's tailnet, as Tailscale lists it. */
data class TailnetMac(
    val id: String,
    /** The name in Tailscale's own apps, without the tailnet's name. */
    val name: String,
    /** Its address in the tailnet. It stays the same, and works without Tailscale's DNS. */
    val host: String,
    /** Every address and full name that leads to it. */
    val hosts: Set<String>,
    /** What Tailscale and the Mac call it. */
    val names: Set<String>,
    /** Whether Tailscale heard from it a short time ago. */
    val online: Boolean,
) {
    companion object {
        /** The Macs in Tailscale's answer. Other devices, and Macs that wait for approval, are left out. */
        fun listFromJson(text: String): List<TailnetMac> {
            val devices = JSONObject(text).getJSONArray("devices")
            return (0 until devices.length()).mapNotNull { devices.optJSONObject(it) }.mapNotNull(::fromJson)
        }

        private fun fromJson(device: JSONObject): TailnetMac? {
            if (!device.optString("os").equals("macOS", ignoreCase = true) || !device.optBoolean("authorized", true)) return null
            val addresses = device.optJSONArray("addresses")?.let { list -> List(list.length()) { list.optString(it) } }.orEmpty().filter { it.isNotBlank() }
            val host = addresses.firstOrNull { ':' !in it } ?: addresses.firstOrNull() ?: return null
            val fullName = device.optString("name").trimEnd('.')
            val hostName = device.optString("hostname")
            val name = fullName.substringBefore('.').ifBlank { hostName }.ifBlank { host }
            return TailnetMac(
                id = device.optString("id").ifBlank { host },
                name = name,
                host = host,
                hosts = (addresses + fullName + fullName.substringBefore('.')).filter { it.isNotBlank() }.map { it.lowercase() }.toSet(),
                names = setOf(name, hostName).filter { it.isNotBlank() }.toSet(),
                online = device.optBoolean("connectedToControl", false),
            )
        }
    }
}

/** Why the Macs of the tailnet are not there. */
enum class TailnetProblem {
    /** Tailscale does not know the key: it was typed wrong, or removed. */
    KeyRefused,

    /** The key may not read the list of devices. */
    NotAllowed,

    /** No useful answer. It may work later. */
    NoAnswer,

    /** The phone could not save the key. */
    NotSaved,

    /** The phone's own key for its saved secrets is gone, for example after a change of the screen lock. */
    KeyLost,
}

class TailnetException(val problem: TailnetProblem, message: String, cause: Throwable? = null) : IOException(message, cause)

/** What the text that the user pasted is. */
enum class TailnetKeyKind {
    /** The secret of an OAuth client. It can be limited to reading the list of devices. */
    OAuthClient,

    /** Another of Tailscale's keys. An access token can do all that its owner can, so Geppetto does not take it. */
    OtherKey,

    Unknown;

    companion object {
        fun of(text: String): TailnetKeyKind = when {
            CLIENT.matches(text) -> OAuthClient
            text.startsWith("tskey-") && !text.startsWith(PREFIX) -> OtherKey
            else -> Unknown
        }

        internal const val PREFIX = "tskey-client-"
        private val CLIENT = Regex("tskey-client-[A-Za-z0-9]+-[A-Za-z0-9_-]+")
    }
}

/**
 * Asks Tailscale's web API for the devices of a tailnet, with the secret of an OAuth client. The secret goes
 * only to Tailscale. It is never in a message or a log, and neither is what Tailscale answers.
 */
class TailnetClient(private val secret: String, private val server: String = "https://api.tailscale.com", private val limit: Duration = 30.seconds) {
    private class Token(val value: String, val expires: TimeMark)

    private class Answer(val status: Int, val body: String)

    private val turn = Mutex()
    private var token: Token? = null

    @Volatile
    private var stopped = false

    /** The user removed the key: ask nothing more with it. */
    fun stop() {
        stopped = true
    }

    /** The Macs in the tailnet now. Throws a [TailnetException]. */
    suspend fun macs(): List<TailnetMac> =
        withTimeoutOrNull(limit) { turn.withLock { ask() } } ?: throw TailnetException(TailnetProblem.NoAnswer, "Tailscale took too long")

    private suspend fun ask(): List<TailnetMac> {
        return withContext(Dispatchers.IO) {
            val known = token?.takeUnless { it.expires.hasPassedNow() }
            var answer = devices(known ?: newToken())
            // Tailscale can end a token early. A new one shows whether the key itself still works.
            if (answer.status == 401 && known != null) answer = devices(newToken())
            read(answer, "the list of devices", TailnetMac::listFromJson)
        }
    }

    private suspend fun devices(token: Token): Answer = ask("/api/v2/tailnet/-/devices", authorization = "Bearer ${token.value}")

    private suspend fun newToken(): Token {
        token = null
        val form = mapOf(
            "grant_type" to "client_credentials",
            // The secret has the client's ID in it, between the prefix and the last part.
            "client_id" to secret.removePrefix(TailnetKeyKind.PREFIX).substringBefore('-'),
            "client_secret" to secret,
            // Even if the client may do more, this token can only read.
            "scope" to "devices:core:read",
        ).entries.joinToString("&") { (name, value) -> "$name=${URLEncoder.encode(value, "UTF-8")}" }
        val made = read(ask("/api/v2/oauth/token", form = form), "a token") { body ->
            val json = JSONObject(body)
            Token(json.getString("access_token"), TimeSource.Monotonic.markNow() + (json.optLong("expires_in", 0) - EARLY).coerceAtLeast(0).seconds)
        }
        token = made
        return made
    }

    private fun <T> read(answer: Answer, what: String, parse: (String) -> T): T {
        val problem = when (answer.status) {
            200 -> null
            401 -> TailnetProblem.KeyRefused
            400, 403 -> TailnetProblem.NotAllowed
            else -> TailnetProblem.NoAnswer
        }
        if (problem != null) throw TailnetException(problem, "Tailscale answered ${answer.status} when asked for $what")
        return try {
            parse(answer.body)
        } catch (_: JSONException) {
            // Without the cause: its message quotes the answer.
            throw TailnetException(TailnetProblem.NoAnswer, "Tailscale's answer for $what could not be read")
        }
    }

    private suspend fun ask(path: String, authorization: String? = null, form: String? = null): Answer {
        currentCoroutineContext().ensureActive()
        if (stopped) throw TailnetException(TailnetProblem.NoAnswer, "the key was removed")
        return try {
            val connection = URL(server + path).openConnection() as HttpURLConnection
            coroutineScope {
                // Reading blocks, so a cancelled request ends only when its connection is closed.
                val closer = launch(start = CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { connection.disconnect() } }
                try {
                    connection.exchange(authorization, form)
                } catch (error: RuntimeException) {
                    // What reading can throw when the connection closes under it.
                    throw IOException(error)
                } finally {
                    closer.cancel()
                }
            }
        } catch (error: IOException) {
            currentCoroutineContext().ensureActive()
            throw TailnetException(TailnetProblem.NoAnswer, "Tailscale could not be asked", error)
        }
    }

    private fun HttpURLConnection.exchange(authorization: String?, form: String?): Answer {
        connectTimeout = TIMEOUT_MS
        readTimeout = TIMEOUT_MS
        useCaches = false
        // The key must not follow a redirect to somewhere else.
        instanceFollowRedirects = false
        setRequestProperty("Accept", "application/json")
        if (authorization != null) setRequestProperty("Authorization", authorization)
        if (form != null) {
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            outputStream.use { it.write(form.toByteArray()) }
        }
        val status = responseCode
        return Answer(status, if (status == 200) inputStream.use(::readLimited) else "")
    }

    private fun readLimited(input: InputStream): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return out.toString("UTF-8")
            out.write(buffer, 0, count)
            if (out.size() > MAX_ANSWER) throw IOException("the answer is too long")
        }
    }

    private companion object {
        const val TIMEOUT_MS = 10_000
        const val MAX_ANSWER = 8 * 1024 * 1024
        /** Tokens are replaced this many seconds before they end. */
        const val EARLY = 60
    }
}
