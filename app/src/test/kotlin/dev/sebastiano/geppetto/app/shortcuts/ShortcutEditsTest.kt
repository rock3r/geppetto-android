// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.shortcuts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutEditsTest {
    private val defaults = ShortcutSet.defaults()

    @Test
    fun hiddenActionsAreLeftOutAndTheRestKeepTheirOrder() {
        val edits = ShortcutEdits().hiding(MacAction.Spotlight, true)
        val offered = edits.applyTo(defaults).map { it.first }
        assertFalse(MacAction.Spotlight in offered)
        assertEquals(defaults.shortcuts.map { it.first } - MacAction.Spotlight, offered)
    }

    @Test
    fun anEditedComboReplacesTheMacsAndCanGiveAnUnsetActionKeys() {
        val combo = comboOf(ShortcutKey.character('1')!!, setOf(MacModifier.Control))
        val edits = ShortcutEdits()
            .withCombo(MacAction.MissionControl, comboOf(ShortcutKey.named.first { it.label == "F3" }, emptySet()))
            .withCombo(MacAction.Desktop1, combo)
        val offered = edits.applyTo(defaults).toMap()
        assertEquals("F3", offered.getValue(MacAction.MissionControl).text)
        assertEquals("⌃1", offered.getValue(MacAction.Desktop1).text)
        assertEquals("⌃↑", edits.withCombo(MacAction.MissionControl, null).applyTo(defaults).toMap().getValue(MacAction.MissionControl).text)
    }

    @Test
    fun aShiftedLetterGoesAsTheCapital() {
        val combo = comboOf(ShortcutKey.character('d')!!, setOf(MacModifier.Shift, MacModifier.Command))
        assertEquals('D'.code, combo.keysym)
        assertEquals("⇧⌘D", combo.text)
    }

    @Test
    fun editsSurviveJson() {
        val edits = ShortcutEdits()
            .hiding(MacAction.LockScreen, true)
            .withCombo(MacAction.ShowDesktop, comboOf(ShortcutKey.named.first { it.label == "F11" }, setOf(MacModifier.Command)))
        assertEquals(edits, ShortcutEdits.fromJson(edits.toJson()))
        assertTrue(ShortcutEdits.fromJson("not json").isEmpty)
        assertTrue(ShortcutEdits.fromJson("""{"hidden":["NoSuchAction"]}""").isEmpty)
    }
}
