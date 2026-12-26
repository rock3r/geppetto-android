// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.shortcuts

import android.content.Context
import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.ui.UiText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * The user's own changes to one Mac's shortcuts: actions hidden from the sheet, and combinations
 * that replace what the Mac's settings (or the macOS defaults) say.
 */
data class ShortcutEdits(val hidden: Set<MacAction> = emptySet(), val combos: Map<MacAction, KeyCombo> = emptyMap()) {
    val isEmpty: Boolean get() = hidden.isEmpty() && combos.isEmpty()

    /** The combination [action] sends with these edits on top of [set], or null when it has none. */
    fun comboFor(action: MacAction, set: ShortcutSet): KeyCombo? =
        combos[action] ?: set.shortcuts.firstOrNull { it.first == action }?.second

    /** What the sheet offers: [set] with these edits, hidden actions left out, in the usual order. */
    fun applyTo(set: ShortcutSet): List<Pair<MacAction, KeyCombo>> =
        MacAction.entries.mapNotNull { action -> if (action in hidden) null else comboFor(action, set)?.let { action to it } }

    fun hiding(action: MacAction, hide: Boolean) = copy(hidden = if (hide) hidden + action else hidden - action)

    /** [combo] for [action], or the Mac's own again when [combo] is null. */
    fun withCombo(action: MacAction, combo: KeyCombo?) =
        copy(combos = if (combo == null) combos - action else combos + (action to combo))

    fun toJson(): String = JSONObject()
        .put("hidden", JSONArray(hidden.map { it.name }))
        .put(
            "combos",
            JSONObject().apply {
                for ((action, combo) in combos) {
                    put(
                        action.name,
                        JSONObject()
                            .put("keysym", combo.keysym)
                            .put("label", combo.label)
                            .put("modifiers", JSONArray(combo.modifiers.map { it.name })),
                    )
                }
            },
        )
        .toString()

    companion object {
        /** Reads what [toJson] wrote. Unknown actions and modifiers (from another version) are skipped. */
        fun fromJson(json: String?): ShortcutEdits {
            if (json.isNullOrBlank()) return ShortcutEdits()
            return try {
                val root = JSONObject(json)
                val hidden = root.optJSONArray("hidden")?.let { array ->
                    (0 until array.length()).mapNotNull { action(array.optString(it)) }.toSet()
                } ?: emptySet()
                val combos = buildMap {
                    val objects = root.optJSONObject("combos") ?: JSONObject()
                    for (name in objects.keys()) {
                        val action = action(name) ?: continue
                        val entry = objects.optJSONObject(name) ?: continue
                        val modifiers = entry.optJSONArray("modifiers")?.let { array ->
                            (0 until array.length()).mapNotNull { index -> MacModifier.entries.firstOrNull { it.name == array.optString(index) } }
                        }.orEmpty().toSet()
                        put(action, KeyCombo(entry.optInt("keysym"), entry.optString("label"), modifiers))
                    }
                }
                ShortcutEdits(hidden, combos)
            } catch (_: org.json.JSONException) {
                ShortcutEdits()
            }
        }

        private fun action(name: String) = MacAction.entries.firstOrNull { it.name == name }
    }
}

/** A key the user can put in a shortcut. */
data class ShortcutKey(val keysym: Int, val label: String, /** The key's name, if the label is a sign. */ val description: UiText? = null) {
    companion object {
        /** The label of the space bar, here and in saved shortcuts. The screen shows it in the user's language. */
        const val SPACE = "Space"

        /** Keys with a name, for the key picker. Characters are typed instead. */
        val named: List<ShortcutKey> = buildList {
            add(ShortcutKey(MacKeys.LEFT, "←", UiText(R.string.key_left)))
            add(ShortcutKey(MacKeys.RIGHT, "→", UiText(R.string.key_right)))
            add(ShortcutKey(MacKeys.UP, "↑", UiText(R.string.key_up)))
            add(ShortcutKey(MacKeys.DOWN, "↓", UiText(R.string.key_down)))
            add(ShortcutKey(' '.code, SPACE))
            add(ShortcutKey(MacKeys.TAB, "⇥", UiText(R.string.key_tab)))
            add(ShortcutKey(0xff0d, "↩", UiText(R.string.key_return)))
            add(ShortcutKey(0xff1b, "⎋", UiText(R.string.key_escape)))
            add(ShortcutKey(0xff08, "⌫", UiText(R.string.key_delete)))
            add(ShortcutKey(0xffff, "⌦", UiText(R.string.key_forward_delete)))
            add(ShortcutKey(0xff50, "↖", UiText(R.string.key_home)))
            add(ShortcutKey(0xff57, "↘", UiText(R.string.key_end)))
            add(ShortcutKey(0xff55, "⇞", UiText(R.string.key_page_up)))
            add(ShortcutKey(0xff56, "⇟", UiText(R.string.key_page_down)))
            for (number in 1..20) add(ShortcutKey(MacKeys.F1 + number - 1, "F$number"))
        }

        /** The key for one typed character, or null for one a Mac shortcut cannot use. */
        fun character(char: Char): ShortcutKey? {
            if (char.code !in 0x21..0x7e) return null
            return ShortcutKey(char.lowercaseChar().code, char.uppercase())
        }
    }
}

/** The combination of [key] and [modifiers], sent the way [MacKeys.combo] sends the Mac's own. */
fun comboOf(key: ShortcutKey, modifiers: Set<MacModifier>): KeyCombo {
    // The Mac drops Shift from a lowercase letter: a shifted letter goes as the capital.
    val sent = if (MacModifier.Shift in modifiers && key.keysym in 'a'.code..'z'.code) key.keysym - 0x20 else key.keysym
    return KeyCombo(sent, key.label, modifiers)
}

/** Keeps each Mac's [ShortcutEdits] on the phone. */
class ShortcutEditsStore(context: Context) {
    private val preferences = context.getSharedPreferences("shortcut-edits", Context.MODE_PRIVATE)
    private val flows = HashMap<String, MutableStateFlow<ShortcutEdits>>()

    fun edits(macId: String): StateFlow<ShortcutEdits> = synchronized(flows) {
        flows.getOrPut(macId) { MutableStateFlow(ShortcutEdits.fromJson(preferences.getString(macId, null))) }.asStateFlow()
    }

    fun save(macId: String, edits: ShortcutEdits) {
        if (edits.isEmpty) preferences.edit().remove(macId).apply() else preferences.edit().putString(macId, edits.toJson()).apply()
        synchronized(flows) { flows.getOrPut(macId) { MutableStateFlow(edits) }.value = edits }
    }
}
