// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import androidx.compose.ui.geometry.Offset
import dev.sebastiano.geppetto.app.shortcuts.MacAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SwipeActionTest {
    @Test
    fun aShortMoveIsNotASwipe() {
        assertNull(swipeAction(Offset(30f, -40f), 48f))
    }

    @Test
    fun swipesFollowAMacTrackpad() {
        assertEquals(MacAction.MissionControl, swipeAction(Offset(10f, -60f), 48f))
        assertEquals(MacAction.ApplicationWindows, swipeAction(Offset(-10f, 60f), 48f))
        assertEquals(MacAction.DesktopRight, swipeAction(Offset(-60f, 20f), 48f))
        assertEquals(MacAction.DesktopLeft, swipeAction(Offset(60f, -20f), 48f))
    }
}
