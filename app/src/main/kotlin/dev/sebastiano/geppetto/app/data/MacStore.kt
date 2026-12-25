// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.data

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** The user's saved Macs, kept in one small JSON file in the app's private storage. */
class MacStore(context: Context) {
    private val file = File(context.filesDir, "macs.json")
    private val _macs = MutableStateFlow(load())
    val macs: StateFlow<List<SavedMac>> = _macs.asStateFlow()

    private fun load(): List<SavedMac> = try {
        if (file.exists()) SavedMac.listFromJson(file.readText()) else emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    suspend fun save(mac: SavedMac) {
        _macs.update { list -> if (list.any { it.id == mac.id }) list.map { if (it.id == mac.id) mac else it } else list + mac }
        persist()
    }

    suspend fun remove(id: String) {
        _macs.update { list -> list.filterNot { it.id == id } }
        persist()
    }

    fun find(id: String): SavedMac? = _macs.value.firstOrNull { it.id == id }

    /** Writes the list as it is now. One write at a time, so an older list never lands after a newer one. */
    private suspend fun persist() = withContext(Dispatchers.IO) {
        synchronized(file) {
            val temporary = File(file.parentFile, "macs.json.tmp")
            temporary.writeText(SavedMac.listToJson(_macs.value))
            if (!temporary.renameTo(file)) {
                file.writeText(temporary.readText())
                temporary.delete()
            }
        }
    }

    /** Keeps the addresses that the Mac's helper told, except the one the user gave. */
    suspend fun learnAddresses(id: String, helperId: String, addresses: List<MacAddress>) {
        val mac = find(id) ?: return
        val others = addresses.filterNot { it.address.equals(mac.host, ignoreCase = true) }
        if (mac.helperId != helperId || mac.otherAddresses != others) save(mac.copy(helperId = helperId, otherAddresses = others))
    }

    /** Keeps the model that the Mac or its helper told. */
    suspend fun learnModel(id: String, model: String) {
        val mac = find(id) ?: return
        if (mac.model != model) save(mac.copy(model = model))
    }

    /** Marks a Mac as having proved itself (see [SavedMac.provedItself]). */
    suspend fun markProved(id: String) {
        val mac = find(id) ?: return
        if (!mac.provedItself) save(mac.copy(provedItself = true))
    }
}
