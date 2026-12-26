// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.session

import android.view.Surface
import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.ui.UiText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Stands in for the real session until the protocol layer is connected to the app. */
class UnavailableSession : RemoteSession {
    override val state: StateFlow<SessionState> =
        MutableStateFlow(SessionState.Ended(UiText(R.string.ended_not_available), canRetry = false))

    override val macProvedItself: Boolean = false
    override fun setSurface(surface: Surface?) = Unit
    override fun clearSurface(surface: Surface) = Unit
    override fun logInAsSelf() = Unit
    override fun movePointer(x: Int, y: Int) = Unit
    override fun pressPointer(button: PointerButton, x: Int, y: Int) = Unit
    override fun releasePointer(button: PointerButton, x: Int, y: Int) = Unit
    override fun scroll(dx: Float, dy: Float) = Unit
    override fun key(keysym: Int, down: Boolean, isRepeat: Boolean) = Unit
    override fun type(text: String) = Unit
    override fun requestDisplaySize(widthPoints: Int, heightPoints: Int, scale: Int) = Unit
    override fun releaseAll() = Unit
    override fun close() = Unit
}
