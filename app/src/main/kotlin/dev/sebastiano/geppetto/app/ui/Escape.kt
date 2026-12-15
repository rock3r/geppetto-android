// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui

import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

/**
 * Closes a sheet when Escape is pressed on a hardware keyboard, as Back does. Material's sheets
 * only listen to Back. The sheet takes the keyboard focus when it opens, so Escape reaches it even
 * before anything in it is focused. The key is taken when it goes down and closes the sheet when it
 * comes up, so the release does not reach whatever is under the sheet.
 */
@Composable
fun Modifier.closeOnEscape(onClose: () -> Unit): Modifier {
    val focus = remember { FocusRequester() }
    LaunchedEffect(focus) { runCatching { focus.requestFocus() } }
    return this
        .onPreviewKeyEvent { event ->
            if (event.key != Key.Escape) return@onPreviewKeyEvent false
            if (event.type == KeyEventType.KeyUp) onClose()
            true
        }
        .focusRequester(focus)
        .focusable()
}
