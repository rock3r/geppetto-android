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

        /** An IPv4 address, or an IPv6 one, which has a colon. A name such as `cafe.de` has neither form. */
        private val ADDRESS = Regex("""\d{1,3}(\.\d{1,3}){3}|(?=[^:]*:)[0-9a-fA-F:.]{2,45}""")
        private val ID = Regex("[0-9a-f]{32}")
        private val PAIRING_CODE = Regex("[0-9]{6}")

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
            code.takeIf { it.name.isNotEmpty() && ID.matches(it.helperId) && PAIRING_CODE.matches(it.pairingCode) && it.addresses.isNotEmpty() }
        }.getOrNull()
    }
}
