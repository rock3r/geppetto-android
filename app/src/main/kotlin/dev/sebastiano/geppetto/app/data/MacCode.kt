// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.data

import org.json.JSONObject

/** What the QR code of Geppetto Helper says about its Mac. Anyone can print such a code, so nothing here is proof. */
data class MacCode(
    val name: String,
    val user: String,
    val helperId: String,
    /** The six digits that pair the phone with the helper. */
    val pairingCode: String,
    /** The ones on the Mac's own network first. */
    val addresses: List<MacAddress>,
    val model: String?,
) {
    companion object {
        private const val MAX_NAME = 100
        private const val MAX_ADDRESSES = 16
        private val ADDRESS = Regex("[0-9a-fA-F:.]{2,45}")

        /** `null` if [text] is another kind of code. */
        fun parse(text: String): MacCode? = runCatching {
            val json = JSONObject(text)
            if (json.optInt("geppetto") < 1) return null
            val addresses = json.optJSONArray("addresses")?.let(MacAddress::listFromJson).orEmpty()
                .filter { ADDRESS.matches(it.address) }.take(MAX_ADDRESSES)
            val code = MacCode(
                name = json.optString("name").filterNot(Char::isISOControl).trim().take(MAX_NAME),
                user = json.optString("user").filterNot(Char::isISOControl).trim().take(MAX_NAME),
                helperId = json.optString("id"),
                pairingCode = json.optString("code"),
                addresses = addresses.sortedBy { it.vpn },
                model = json.optString("model").takeIf { MacKind.of(it) != null },
            )
            code.takeIf { it.name.isNotEmpty() && it.helperId.isNotEmpty() && it.addresses.isNotEmpty() }
        }.getOrNull()
    }
}
