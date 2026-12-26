// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.data

import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** Another address of a saved Mac, as its helper told it. */
data class MacAddress(val address: String, /** Through a VPN, so it can work from other networks. */ val vpn: Boolean) {
    fun toJson(): JSONObject = JSONObject().put("address", address).put("vpn", vpn)

    companion object {
        fun listFromJson(array: JSONArray): List<MacAddress> = (0 until array.length()).mapNotNull { array.optJSONObject(it) }
            .map { MacAddress(it.optString("address"), it.optBoolean("vpn")) }.filter { it.address.isNotBlank() }
    }
}

/** A Mac the user added. The password is never stored here; see [CredentialVault]. */
data class SavedMac(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val host: String,
    val port: Int = DEFAULT_PORT,
    val username: String = "",
    /** Where the user says this Mac also is, for when [host] does not answer: usually its address on a VPN. */
    val vpnHost: String? = null,
    /**
     * This Mac once signed in with SRP (which proves it knows the password) and encrypted the
     * session. From then on a weaker login is refused: a Mac does not lose SRP, but something
     * pretending to be it would offer a weaker login to learn the password.
     */
    val provedItself: Boolean = false,
    /** The paired helper that told [otherAddresses], and has to prove itself at one before it is used. */
    val helperId: String? = null,
    /** What the helper told: also where to look when [host] does not answer. */
    val otherAddresses: List<MacAddress> = emptyList(),
    /** What the Mac says it is, such as "Mac13,1". Kept, because it does not say so over a VPN. */
    val model: String? = null,
) {
    /** Whether [other] is at the same place. What was learned about a Mac belongs to its address. */
    fun isAt(other: SavedMac): Boolean = host.equals(other.host, ignoreCase = true) && port == other.port

    /**
     * This Mac as the user edited it, with what Geppetto learned [before] if the address is still the same. With only
     * another port it still has to prove itself, as every Mac that Geppetto can use is able to.
     */
    fun keepingLearned(before: SavedMac?): SavedMac =
        if (before == null) this
        else if (!isAt(before)) copy(provedItself = before.provedItself && host.equals(before.host, ignoreCase = true), helperId = null, otherAddresses = emptyList(), model = null)
        else copy(provedItself = before.provedItself, helperId = before.helperId, otherAddresses = before.otherAddresses, model = before.model)

    /** Every address but the usual one. */
    val otherHosts: List<String> get() = (listOfNotNull(vpnHost) + otherAddresses.map { it.address }).distinctBy { it.lowercase() }

    /** Whether this Mac has an address that a VPN can reach. */
    val worksOverVpn: Boolean get() = vpnHost != null || otherAddresses.any { it.vpn }

    /**
     * Whether the usual address looks like one in a tailnet, so that Tailscale has to be on to reach it. Other networks
     * can use the same numbers, so this is only good for a hint.
     */
    val isAtTailnetAddress: Boolean
        get() {
            val name = host.trimEnd('.').lowercase()
            val parts = name.split('.').map { it.toIntOrNull() }
            return parts.size == 4 && parts[0] == 100 && parts[1] in 64..127 || name.endsWith(".ts.net") || name.startsWith("fd7a:115c:a1e0:")
        }

    /** What it looks like, if that is known. */
    val kind: MacKind? get() = MacKind.of(model)

    val address: String get() = if (port == DEFAULT_PORT) host else "$host:$port"

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("host", host)
        .put("port", port)
        .put("username", username)
        .put("provedItself", provedItself)
        .putOpt("vpnHost", vpnHost)
        .putOpt("helperId", helperId)
        .putOpt("model", model)
        .put("otherAddresses", JSONArray(otherAddresses.map { it.toJson() }))

    companion object {
        const val DEFAULT_PORT = 5900

        fun fromJson(json: JSONObject) = SavedMac(
            id = json.getString("id"),
            name = json.getString("name"),
            host = json.getString("host"),
            port = json.optInt("port", DEFAULT_PORT),
            username = json.optString("username"),
            vpnHost = json.optString("vpnHost").ifBlank { null },
            provedItself = json.optBoolean("provedItself", false),
            helperId = json.optString("helperId").ifBlank { null },
            otherAddresses = json.optJSONArray("otherAddresses")?.let(MacAddress::listFromJson).orEmpty(),
            model = json.optString("model").ifBlank { null },
        )

        fun listToJson(macs: List<SavedMac>): String = JSONArray(macs.map { it.toJson() }).toString()

        fun listFromJson(text: String): List<SavedMac> {
            val array = JSONArray(text)
            return List(array.length()) { fromJson(array.getJSONObject(it)) }
        }
    }
}
