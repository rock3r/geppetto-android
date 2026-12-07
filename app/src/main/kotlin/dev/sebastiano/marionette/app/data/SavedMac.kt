// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.marionette.app.data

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
) {
    val address: String get() = if (port == DEFAULT_PORT) host else "$host:$port"

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("host", host)
        .put("port", port)
        .put("username", username)

    companion object {
        const val DEFAULT_PORT = 5900

        fun fromJson(json: JSONObject) = SavedMac(
            id = json.getString("id"),
            name = json.getString("name"),
            host = json.getString("host"),
            port = json.optInt("port", DEFAULT_PORT),
            username = json.optString("username"),
        )

        fun listToJson(macs: List<SavedMac>): String = JSONArray(macs.map { it.toJson() }).toString()

        fun listFromJson(text: String): List<SavedMac> {
            val array = JSONArray(text)
            return List(array.length()) { fromJson(array.getJSONObject(it)) }
        }
    }
}
