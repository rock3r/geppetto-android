// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.shortcuts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class MacShortcutsTest {
    // Exported from a real Mac (Coso, macOS 27) on 2026-12-14.
    private val coso = ShortcutSet.fromSymbolicHotKeys(javaClass.getResource("/symbolichotkeys-coso.json")!!.readText())

    private fun ShortcutSet.combo(action: MacAction) = shortcuts.firstOrNull { it.first == action }?.second

    @Test
    fun enabledActionsUseTheMacsCombination() {
        assertEquals(KeyCombo(MacKeys.UP, "↑", setOf(MacModifier.Control)), coso.combo(MacAction.MissionControl))
        assertEquals("⌃←", coso.combo(MacAction.DesktopLeft)?.text)
        assertEquals("⌃→", coso.combo(MacAction.DesktopRight)?.text)
    }

    @Test
    fun actionsTurnedOffOnTheMacAreLeftOut() {
        // Spotlight is off on this Mac: a built-in ⌘Space would have done nothing.
        assertNull(coso.combo(MacAction.Spotlight))
        assertNull(coso.combo(MacAction.ApplicationWindows))
        assertNull(coso.combo(MacAction.Desktop1))
    }

    @Test
    fun actionsTheMacCannotChangeAreAlwaysOffered() {
        assertEquals("⌘⇥", coso.combo(MacAction.AppSwitcher)?.text)
        assertEquals("⌃⌘Q", coso.combo(MacAction.LockScreen)?.text)
    }

    @Test
    fun anActionWithNoEntryKeepsItsDefault() {
        val set = ShortcutSet.fromSymbolicHotKeys("""{"AppleSymbolicHotKeys":{}}""")
        assertEquals("⌘Space", set.combo(MacAction.Spotlight)?.text)
        assertNull(set.combo(MacAction.Desktop1))
    }

    @Test
    fun characterKeysAndShift() {
        // Desktop 1 as ⌃1: no character, key code 18.
        assertEquals(KeyCombo('1'.code, "1", setOf(MacModifier.Control)), MacKeys.combo(65535, 18, 1 shl 18))
        // ⇧⌘A goes as the capital letter, as the Mac expects.
        assertEquals(KeyCombo('A'.code, "A", setOf(MacModifier.Shift, MacModifier.Command)), MacKeys.combo(97, 0, (1 shl 17) or (1 shl 20)))
        // The Fn flag that arrow keys carry is not a modifier to press.
        assertEquals("⌃↑", MacKeys.combo(65535, 126, 8650752)?.text)
    }

    @Test
    fun anUnsetCombinationIsNotOffered() {
        assertNull(MacKeys.combo(65535, 65535, 0))
        assertFalse(ShortcutSet.defaults().shortcuts.any { it.first == MacAction.Apps })
    }
}
