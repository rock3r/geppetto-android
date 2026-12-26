// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.shortcuts

import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.session.RemoteSession
import dev.sebastiano.geppetto.app.ui.UiText
import org.json.JSONObject

/** A Mac modifier key, with the keysym a Mac's screen-sharing server reads as that key. */
enum class MacModifier(val keysym: Int, val symbol: String, internal val flag: Int) {
    // The Mac's own table: Meta lands on Option, Super on Command (see X11Keysym.ModifierStyle.mac).
    Control(0xffe3, "⌃", 1 shl 18),
    Option(0xffe7, "⌥", 1 shl 19),
    Shift(0xffe1, "⇧", 1 shl 17),
    Command(0xffeb, "⌘", 1 shl 20),
}

/** One key with its modifiers, as the Mac expects it. */
data class KeyCombo(val keysym: Int, val label: String, val modifiers: Set<MacModifier>) {
    /** The way macOS writes it: modifiers in the order ⌃⌥⇧⌘, then the key. */
    val text: String get() = MacModifier.entries.filter { it in modifiers }.joinToString("") { it.symbol } + label

    /** Presses the modifiers, taps the key, and lets go of the modifiers in reverse order. */
    fun send(session: RemoteSession) {
        val held = MacModifier.entries.filter { it in modifiers }
        for (modifier in held) session.key(modifier.keysym, true)
        session.key(keysym, true)
        session.key(keysym, false)
        for (modifier in held.asReversed()) session.key(modifier.keysym, false)
    }
}

/**
 * The actions in the Shortcuts sheet. [hotKeyId] is the action's entry in the Mac's
 * `com.apple.symbolichotkeys` preferences; `null` for a combination the Mac has no setting for.
 * [default] is the macOS default, used when the Mac's settings cannot be read; `null` when the
 * action has no combination by default.
 */
enum class MacAction(val label: UiText, val hotKeyId: Int?, val default: KeyCombo?) {
    MissionControl(UiText(R.string.shortcut_mission_control), 32, KeyCombo(MacKeys.UP, "↑", setOf(MacModifier.Control))),
    ApplicationWindows(UiText(R.string.shortcut_windows), 33, KeyCombo(MacKeys.DOWN, "↓", setOf(MacModifier.Control))),
    ShowDesktop(UiText(R.string.shortcut_show_desktop), 36, KeyCombo(MacKeys.F1 + 10, "F11", emptySet())),
    DesktopLeft(UiText(R.string.shortcut_desktop_left), 79, KeyCombo(MacKeys.LEFT, "←", setOf(MacModifier.Control))),
    DesktopRight(UiText(R.string.shortcut_desktop_right), 81, KeyCombo(MacKeys.RIGHT, "→", setOf(MacModifier.Control))),
    Desktop1(UiText(R.string.shortcut_desktop, 1), 118, null),
    Desktop2(UiText(R.string.shortcut_desktop, 2), 119, null),
    Desktop3(UiText(R.string.shortcut_desktop, 3), 120, null),
    Desktop4(UiText(R.string.shortcut_desktop, 4), 121, null),
    Desktop5(UiText(R.string.shortcut_desktop, 5), 122, null),
    Desktop6(UiText(R.string.shortcut_desktop, 6), 123, null),
    Desktop7(UiText(R.string.shortcut_desktop, 7), 124, null),
    Desktop8(UiText(R.string.shortcut_desktop, 8), 125, null),
    Desktop9(UiText(R.string.shortcut_desktop, 9), 126, null),
    Spotlight(UiText(R.string.shortcut_spotlight), 64, KeyCombo(' '.code, "Space", setOf(MacModifier.Command))),
    Apps(UiText(R.string.shortcut_apps), 160, null),
    // These two have no entry in the Mac's shortcut settings; a user cannot change them there.
    AppSwitcher(UiText(R.string.shortcut_switch_apps), null, KeyCombo(MacKeys.TAB, "⇥", setOf(MacModifier.Command))),
    LockScreen(UiText(R.string.shortcut_lock_screen), null, KeyCombo('q'.code, "Q", setOf(MacModifier.Control, MacModifier.Command))),
}

/** Where the combinations in a [ShortcutSet] came from. */
enum class ShortcutSource { Mac, Defaults }

/** The actions the Shortcuts sheet offers for one Mac, each with the combination to send. */
data class ShortcutSet(val source: ShortcutSource, val shortcuts: List<Pair<MacAction, KeyCombo>>, val note: UiText? = null) {
    companion object {
        fun defaults(note: UiText? = null) = ShortcutSet(
            ShortcutSource.Defaults,
            MacAction.entries.mapNotNull { action -> action.default?.let { action to it } },
            note,
        )

        /**
         * Reads the JSON form of `com.apple.symbolichotkeys` (the output of
         * `defaults export com.apple.symbolichotkeys - | plutil -convert json -o - -`).
         *
         * An action the Mac turned off is left out. An action with no entry keeps its default.
         */
        fun fromSymbolicHotKeys(json: String): ShortcutSet {
            val entries = JSONObject(json).optJSONObject("AppleSymbolicHotKeys") ?: JSONObject()
            val shortcuts = MacAction.entries.mapNotNull { action ->
                val id = action.hotKeyId ?: return@mapNotNull action.default?.let { action to it }
                val entry = entries.optJSONObject(id.toString()) ?: return@mapNotNull action.default?.let { action to it }
                if (!entry.optBoolean("enabled", false)) return@mapNotNull null
                val parameters = entry.optJSONObject("value")?.optJSONArray("parameters") ?: return@mapNotNull null
                if (parameters.length() < 3) return@mapNotNull null
                MacKeys.combo(parameters.optInt(0), parameters.optInt(1), parameters.optInt(2))?.let { action to it }
            }
            return ShortcutSet(ShortcutSource.Mac, shortcuts)
        }
    }
}

/** Keysyms for the keys a Mac shortcut can use, keyed by the Mac's virtual key code. */
object MacKeys {
    const val TAB = 0xff09
    const val LEFT = 0xff51
    const val UP = 0xff52
    const val RIGHT = 0xff53
    const val DOWN = 0xff54
    const val F1 = 0xffbe

    private const val NO_CHARACTER = 65535

    /**
     * The combination a `symbolichotkeys` entry stands for: [character] is the key's character
     * (65535 for none), [keyCode] the Mac's virtual key code, [flags] the modifier flags.
     */
    fun combo(character: Int, keyCode: Int, flags: Int): KeyCombo? {
        val modifiers = MacModifier.entries.filter { flags and it.flag != 0 }.toSet()
        val named = NAMED[keyCode]
        val (keysym, label) = when {
            named != null -> named
            character != NO_CHARACTER && character in 0x21..0x7e -> character to character.toChar().uppercase()
            else -> CHARACTERS[keyCode]?.let { it.code to it.uppercase() } ?: return null
        }
        // The Mac drops Shift from a lowercase letter: a shifted letter goes as the capital.
        val sent = if (MacModifier.Shift in modifiers && keysym in 'a'.code..'z'.code) keysym - 0x20 else keysym
        return KeyCombo(sent, label, modifiers)
    }

    /** Keys with a name rather than a character. */
    private val NAMED: Map<Int, Pair<Int, String>> = buildMap {
        put(36, 0xff0d to "↩")
        put(48, TAB to "⇥")
        put(49, ' '.code to "Space")
        put(51, 0xff08 to "⌫")
        put(53, 0xff1b to "⎋")
        put(115, 0xff50 to "↖")
        put(116, 0xff55 to "⇞")
        put(117, 0xffff to "⌦")
        put(119, 0xff57 to "↘")
        put(121, 0xff56 to "⇟")
        put(123, LEFT to "←")
        put(124, RIGHT to "→")
        put(125, DOWN to "↓")
        put(126, UP to "↑")
        val functionKeys = listOf(122, 120, 99, 118, 96, 97, 98, 100, 101, 109, 103, 111, 105, 107, 113, 106, 64, 79, 80, 90)
        functionKeys.forEachIndexed { index, code -> put(code, (0xffbe + index) to "F${index + 1}") }
    }

    /** Character keys on an ANSI keyboard, by virtual key code. */
    private val CHARACTERS: Map<Int, Char> = mapOf(
        0 to 'a', 1 to 's', 2 to 'd', 3 to 'f', 4 to 'h', 5 to 'g', 6 to 'z', 7 to 'x', 8 to 'c', 9 to 'v',
        11 to 'b', 12 to 'q', 13 to 'w', 14 to 'e', 15 to 'r', 16 to 'y', 17 to 't', 18 to '1', 19 to '2',
        20 to '3', 21 to '4', 22 to '6', 23 to '5', 24 to '=', 25 to '9', 26 to '7', 27 to '-', 28 to '8',
        29 to '0', 30 to ']', 31 to 'o', 32 to 'u', 33 to '[', 34 to 'i', 35 to 'p', 37 to 'l', 38 to 'j',
        39 to '\'', 40 to 'k', 41 to ';', 42 to '\\', 43 to ',', 44 to '/', 45 to 'n', 46 to 'm', 47 to '.',
        50 to '`',
    )
}
