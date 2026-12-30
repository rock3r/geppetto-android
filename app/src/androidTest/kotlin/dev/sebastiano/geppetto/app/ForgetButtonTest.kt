// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app

import android.content.Intent
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.sebastiano.geppetto.app.debug.GalleryActivity
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Forgetting a paired Mac cannot be undone on the phone, so one tap in Settings must not be enough. */
@RunWith(AndroidJUnit4::class)
class ForgetButtonTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val forget = context.getString(R.string.settings_forget)
    private val question = context.getString(R.string.settings_forget_helper_title, HELPER)
    private lateinit var activity: ActivityScenario<GalleryActivity>

    @Before
    fun tapForget() {
        activity = ActivityScenario.launch(Intent(context, GalleryActivity::class.java).putExtra("scene", "settings"))
        compose.onNodeWithText(HELPER).performScrollTo()
        compose.onAllNodesWithText(forget).onFirst().performClick()
        compose.onNodeWithText(question).assertExists()
        compose.onNodeWithText(HELPER).assertExists()
    }

    @After
    fun close() = activity.close()

    @Test
    fun forgetsAfterTheAnswer() {
        // The last one is the button of the dialog.
        compose.onAllNodesWithText(forget).onLast().performClick()
        compose.onNodeWithText(question).assertDoesNotExist()
        compose.onNodeWithText(HELPER).assertDoesNotExist()
    }

    @Test
    fun keepsItAfterCancel() {
        compose.onNodeWithText(context.getString(R.string.action_cancel)).performClick()
        compose.onNodeWithText(question).assertDoesNotExist()
        compose.onNodeWithText(HELPER).assertExists()
    }

    private companion object {
        const val HELPER = "Mac Studio (maria)"
    }
}
