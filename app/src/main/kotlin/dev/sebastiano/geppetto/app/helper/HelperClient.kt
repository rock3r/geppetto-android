// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import dev.sebastiano.geppetto.app.data.MacAddress
import dev.sebastiano.geppetto.app.shortcuts.ShortcutSet
import java.io.Closeable
import java.io.OutputStream
import java.net.Socket
import java.security.interfaces.ECPublicKey
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** What the helper adds to a problem report: facts about the Mac, and what macOS logged about Screen Sharing. */
data class MacReport(val about: String, val log: String)

/**
 * An open, authenticated and encrypted connection to a paired Geppetto Helper.
 *
 * Open one with [connect] when a session starts and [close] it when the session ends. Every call
 * may throw a [HelperException]; a session must go on without the helper when it does.
 */
class HelperClient private constructor(
    private val socket: Socket,
    private val output: OutputStream,
    private val send: FrameCipher,
    private val receive: FrameCipher,
    private val wire: PlainWire,
    /** The helper this connection talks to. */
    val helper: PairedHelper,
    /** What the helper offers (`shortcuts`, `displays`, `spaces`, `focus`, `events`). */
    val features: Set<String>,
    /** The helper app's version, or `null` for one from before it said so. */
    val version: String?,
    /** The Mac's model, such as "Mac13,1", or `null` from a helper before 0.3.0. */
    val model: String?,
) : Closeable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<JSONObject>>()
    private val nextId = AtomicInteger(1)
    private val closed = AtomicBoolean(false)
    private val writeLock = Any()
    private val mutableEvents = MutableSharedFlow<HelperEvent>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Events from the helper. Ends with [HelperEvent.Disconnected]. Not replayed to late collectors. */
    val events: SharedFlow<HelperEvent> = mutableEvents.asSharedFlow()

    val isOpen: Boolean get() = !closed.get()

    init {
        scope.launch { readLoop() }
    }

    /**
     * The Mac's `AppleSymbolicHotKeys`, as the JSON that
     * `defaults export com.apple.symbolichotkeys - | plutil -convert json -o - -` prints.
     */
    suspend fun shortcutsJson(): JSONObject = request("shortcuts.get")

    /** The Mac's shortcuts, read the same way as the SSH route does. */
    suspend fun shortcuts(): ShortcutSet = ShortcutSet.fromSymbolicHotKeys(shortcutsJson().toString())

    suspend fun displays(): List<HelperDisplay> = HelperDisplay.parseList(request("displays.list"))

    /** The desktops of each display. Throws [HelperException.Unsupported] if this macOS hides them. */
    suspend fun spaces(): List<HelperDisplaySpaces> = HelperDisplaySpaces.parseList(request("spaces.list"))

    /** Whether the helper runs for the account that [user] signs in to, or `null` if the Mac does not know. */
    suspend fun isAccountOf(user: String): Boolean? = when (request("account.check", JSONObject().put("user", user)).optString("account")) {
        "same" -> true
        "other" -> false
        else -> null
    }

    /** The addresses that reach the Mac. Only for a helper with the feature `addresses`. */
    suspend fun addresses(): List<MacAddress> {
        val array = request("addresses.list").optJSONArray("addresses") ?: return emptyList()
        return MacAddress.listFromJson(array).take(MAX_ADDRESSES)
    }

    /** The Mac's side of a problem report. Only for a helper with the feature `report`. */
    suspend fun report(): MacReport {
        while (true) {
            val answer = request("report.get")
            if (answer.optBoolean("ready")) return MacReport(answer.optString("about"), answer.optString("log"))
            delay(REPORT_PAUSE_MS)
        }
    }

    /**
     * Starts [HelperEvent.Focus] events. Returns false while the Mac has not granted the helper the
     * Accessibility permission; events then start by themselves once it is granted.
     */
    suspend fun watchFocus(): Boolean = request("focus.watch").optBoolean("active")

    suspend fun unwatchFocus() {
        request("focus.unwatch")
    }

    /** Not supported by helper version 1: throws [HelperException.Unsupported]. Use the Mac's shortcuts. */
    suspend fun switchSpace(id: Long) {
        request("spaces.switch", JSONObject().put("id", id))
    }

    /** Not supported by helper version 1: throws [HelperException.Unsupported]. */
    suspend fun addSpace(display: String) {
        request("spaces.add", JSONObject().put("display", display))
    }

    /** Not supported by helper version 1: throws [HelperException.Unsupported]. */
    suspend fun removeSpace(id: Long) {
        request("spaces.remove", JSONObject().put("id", id))
    }

    /**
     * Sends a newer, zipped helper app. The helper checks its signature and version, puts it in place
     * of itself and starts again, which ends this connection. Throws [HelperException.Remote] if it
     * refuses.
     */
    suspend fun update(zip: ByteArray, progress: (Float) -> Unit) {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(zip).joinToString("") { "%02x".format(it) }
        request("update.begin", JSONObject().put("size", zip.size).put("sha256", digest))
        for (offset in zip.indices step UPDATE_PIECE) {
            val piece = zip.copyOfRange(offset, minOf(offset + UPDATE_PIECE, zip.size))
            request("update.data", JSONObject().put("offset", offset).put("data", piece.base64()), PIECE_TIMEOUT_MS)
            progress((offset + piece.size).toFloat() / zip.size)
        }
        request("update.install", timeoutMs = INSTALL_TIMEOUT_MS)
    }

    /** Sends a request and waits for its result. */
    suspend fun request(method: String, params: JSONObject = JSONObject(), timeoutMs: Long = REQUEST_TIMEOUT_MS): JSONObject {
        if (closed.get()) throw HelperException.Closed()
        val id = nextId.getAndIncrement()
        val answer = CompletableDeferred<JSONObject>()
        pending[id] = answer
        try {
            val message = JSONObject().put("type", "request").put("id", id).put("method", method).put("params", params)
            withContext(Dispatchers.IO) {
                try {
                    synchronized(writeLock) {
                        // Sealing and writing under one lock keeps the counter order equal to the wire order.
                        output.write(HelperFraming.encode(send.seal(message.toString().toByteArray(Charsets.UTF_8))))
                        output.flush()
                    }
                } catch (error: java.io.IOException) {
                    close()
                    throw HelperException.Closed(error)
                }
            }
            val response = withTimeoutOrNull(timeoutMs) { answer.await() } ?: throw HelperException.Timeout(method)
            response.optJSONObject("error")?.let { error ->
                val code = error.optString("code")
                val text = error.optString("message")
                throw if (code == "unsupported") HelperException.Unsupported(text) else HelperException.Remote(code, text)
            }
            return response.optJSONObject("result") ?: JSONObject()
        } finally {
            pending.remove(id)
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { socket.close() }
        val error = HelperException.Closed()
        pending.values.forEach { it.completeExceptionally(error) }
        mutableEvents.tryEmit(HelperEvent.Disconnected)
        scope.cancel()
    }

    private fun readLoop() {
        try {
            while (!closed.get()) {
                val message = wire.receiveSealed(receive)
                when (message.optString("type")) {
                    "response" -> pending[message.optInt("id", -1)]?.complete(message)
                    "event" -> mutableEvents.tryEmit(HelperEvent.parse(message.optString("event"), message.optJSONObject("data") ?: JSONObject()))
                }
            }
        } catch (error: Exception) {
            // The socket closed, or a frame failed authentication: either way the connection is over.
        } finally {
            close()
        }
    }

    companion object {
        const val PROTOCOL_VERSION = 1

        /** For each step of connecting. A tunnel can be slow; the session does not wait for this. */
        const val CONNECT_TIMEOUT_MS = 5_000
        const val REQUEST_TIMEOUT_MS = 5_000L
        private const val REPORT_PAUSE_MS = 300L
        private const val PIECE_TIMEOUT_MS = 60_000L
        private const val INSTALL_TIMEOUT_MS = 60_000L

        /** A frame holds 1 MiB, and Base64 makes the bytes a third larger. */
        private const val UPDATE_PIECE = 256 * 1024
        val FEATURES = listOf("shortcuts", "displays", "spaces", "focus", "events", "addresses", "report")

        /** As many as the helper sends. */
        private const val MAX_ADDRESSES = 16

        /**
         * Connects to [helper] at [host]:[port] and runs the authenticated key exchange. Throws
         * [HelperException.NotPaired] if the helper no longer knows this phone,
         * [HelperException.NotAuthenticated] if the other side does not hold the paired key, or an
         * I/O exception if nothing answers within [timeoutMs].
         */
        suspend fun connect(
            host: String,
            port: Int,
            helper: PairedHelper,
            store: HelperPairingStore,
            timeoutMs: Int = CONNECT_TIMEOUT_MS,
        ): HelperClient = runInterruptible(Dispatchers.IO) {
            val identity = store.identity()
            val helperStatic = P256.decode(helper.publicKey)
            val ephemeral = P256.generate()
            val greeting = greetHelper(
                host, port, timeoutMs,
                JSONObject().put("type", "session.start").put("version", PROTOCOL_VERSION).put("phoneId", identity.id)
                    .put("ephemeral", P256.encode(ephemeral.public as ECPublicKey).base64()),
            )
            val socket = greeting.socket
            try {
                val output = greeting.output
                val wire = greeting.wire
                val accept = greeting.reply
                HelperPairing.throwIfErrorMessage(accept)
                if (accept.optString("type") != "session.accept") throw HelperException.Protocol("expected session.accept")
                val helperEphemeral = P256.decode(accept.bytes("ephemeral"))
                val keys = KeySchedule.phoneSession(identity.keyPair, ephemeral, helperStatic, helperEphemeral)
                val send = FrameCipher(keys.phoneToHelper)
                val receive = FrameCipher(keys.helperToPhone)
                wire.sendSealed(send, JSONObject().put("type", "hello").put("version", PROTOCOL_VERSION).put("features", org.json.JSONArray(FEATURES)))
                // Only the holder of the paired helper key can seal this hello: it authenticates the helper.
                val hello = try {
                    wire.receiveSealed(receive)
                } catch (error: HelperException.Protocol) {
                    throw HelperException.NotAuthenticated("the helper does not hold the paired key")
                } catch (error: HelperException.Closed) {
                    // The helper closes without an answer when this phone's hello fails to authenticate.
                    throw HelperException.NotAuthenticated("the helper did not accept this phone's key")
                }
                if (hello.optString("type") != "hello") throw HelperException.Protocol("expected hello")
                val features = hello.optJSONArray("features")?.let { array -> (0 until array.length()).map { array.optString(it) }.toSet() }.orEmpty()
                socket.soTimeout = 0
                HelperClient(socket, output, send, receive, wire, helper, features, hello.optString("helperVersion").ifBlank { null }, hello.optString("model").ifBlank { null })
            } catch (error: Throwable) {
                runCatching { socket.close() }
                throw error
            }
        }
    }
}
