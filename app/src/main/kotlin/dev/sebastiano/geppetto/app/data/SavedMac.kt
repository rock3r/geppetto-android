// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.data

import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** A Mac the user added. The password is never stored here; see [CredentialVault]. */
data class SavedMac(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val host: String,
    val port: Int = DEFAULT_PORT,
    val username: String = "",
    /**
     * This Mac once signed in with SRP (which proves it knows the password) and encrypted the
     * session. From then on a weaker login is refused: a Mac does not lose SRP, but something
     * pretending to be it would offer a weaker login to learn the password.
     */
    val provedItself: Boolean = false,
) {
    val address: String get() = if (port == DEFAULT_PORT) host else "$host:$port"

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("host", host)
        .put("port", port)
        .put("username", username)
        .put("provedItself", provedItself)

    companion object {
        const val DEFAULT_PORT = 5900

        fun fromJson(json: JSONObject) = SavedMac(
            id = json.getString("id"),
            name = json.getString("name"),
            host = json.getString("host"),
            port = json.optInt("port", DEFAULT_PORT),
            username = json.optString("username"),
            provedItself = json.optBoolean("provedItself", false),
        )

        fun listToJson(macs: List<SavedMac>): String = JSONArray(macs.map { it.toJson() }).toString()

        fun listFromJson(text: String): List<SavedMac> {
            val array = JSONArray(text)
            return List(array.length()) { fromJson(array.getJSONObject(it)) }
        }
    }
}
