// SPDX-License-Identifier: Apache-2.0
// What the Geppetto Helper reports, as Kotlin values. The JSON shapes are in docs/HELPER.md.
package dev.sebastiano.geppetto.app.helper

import org.json.JSONObject

/** A rectangle in the Mac's global coordinates, in points, with the origin at the top left of the main display. */
data class HelperRect(val x: Double, val y: Double, val width: Double, val height: Double) {
    internal companion object {
        fun parse(json: JSONObject?): HelperRect? = json?.let {
            HelperRect(it.optDouble("x", 0.0), it.optDouble("y", 0.0), it.optDouble("width", 0.0), it.optDouble("height", 0.0))
        }
    }
}

/** One of the Mac's displays. */
data class HelperDisplay(
    /** The CoreGraphics display ID. It can change when displays are connected again. */
    val id: Long,
    val name: String,
    /** Stable across restarts; matches [HelperDisplaySpaces.display]. */
    val uuid: String?,
    val frame: HelperRect,
    val pixelWidth: Int,
    val pixelHeight: Int,
    val scale: Double,
    val builtIn: Boolean,
    val main: Boolean,
    /** A guess: the helper cannot yet tell a screen-sharing virtual display for sure. */
    val virtual: Boolean,
    val vendor: Long,
    val model: Long,
) {
    internal companion object {
        fun parseList(result: JSONObject): List<HelperDisplay> {
            val array = result.optJSONArray("displays") ?: return emptyList()
            return (0 until array.length()).mapNotNull { array.optJSONObject(it) }.map { item ->
                HelperDisplay(
                    id = item.optLong("id"),
                    name = item.optString("name"),
                    uuid = item.optString("uuid").ifEmpty { null },
                    frame = HelperRect.parse(item.optJSONObject("frame")) ?: HelperRect(0.0, 0.0, 0.0, 0.0),
                    pixelWidth = item.optInt("pixelWidth"),
                    pixelHeight = item.optInt("pixelHeight"),
                    scale = item.optDouble("scale", 1.0),
                    builtIn = item.optBoolean("builtIn"),
                    main = item.optBoolean("main"),
                    virtual = item.optBoolean("virtual"),
                    vendor = item.optLong("vendor"),
                    model = item.optLong("model"),
                )
            }
        }
    }
}

/** One desktop (Space). */
data class HelperSpace(val id: Long, val uuid: String, val type: Type, val index: Int) {
    enum class Type { Desktop, Fullscreen, Other }
}

/** The desktops of one display, in Mission Control order. */
data class HelperDisplaySpaces(
    /** The display's UUID, or "Main" when "Displays have separate Spaces" is off. */
    val display: String,
    /** The [HelperSpace.id] of the desktop showing now. */
    val current: Long?,
    val spaces: List<HelperSpace>,
) {
    internal companion object {
        fun parseList(result: JSONObject): List<HelperDisplaySpaces> {
            val array = result.optJSONArray("displays") ?: return emptyList()
            return (0 until array.length()).mapNotNull { array.optJSONObject(it) }.map { item ->
                val spaces = item.optJSONArray("spaces")
                HelperDisplaySpaces(
                    display = item.optString("display"),
                    current = if (item.has("current")) item.optLong("current") else null,
                    spaces = (0 until (spaces?.length() ?: 0)).mapNotNull { spaces?.optJSONObject(it) }.map { space ->
                        HelperSpace(
                            id = space.optLong("id"),
                            uuid = space.optString("uuid"),
                            type = when (space.optString("type")) {
                                "desktop" -> HelperSpace.Type.Desktop
                                "fullscreen" -> HelperSpace.Type.Fullscreen
                                else -> HelperSpace.Type.Other
                            },
                            index = space.optInt("index"),
                        )
                    },
                )
            }
        }
    }
}

/** What has keyboard focus on the Mac. Never carries the element's text. */
data class HelperFocus(
    /** True when the focused element takes text: open the phone's keyboard. */
    val textInput: Boolean,
    /** A password field. Geppetto should not show typed characters or suggestions. */
    val secure: Boolean,
    val role: String?,
    val subrole: String?,
    /** The element's frame, if the app reports one. */
    val frame: HelperRect?,
    /** The bundle ID of the app in front. */
    val app: String?,
) {
    internal companion object {
        fun parse(data: JSONObject) = HelperFocus(
            textInput = data.optBoolean("focused"),
            secure = data.optBoolean("secure"),
            role = data.optString("role").ifEmpty { null },
            subrole = data.optString("subrole").ifEmpty { null },
            frame = HelperRect.parse(data.optJSONObject("frame")),
            app = data.optString("app").ifEmpty { null },
        )
    }
}

/** Events the helper sends without being asked. */
sealed interface HelperEvent {
    data class Focus(val focus: HelperFocus) : HelperEvent
    data object ShortcutsChanged : HelperEvent
    data object DisplaysChanged : HelperEvent
    data object SpacesChanged : HelperEvent

    /** An event this version does not know. */
    data class Other(val name: String, val data: JSONObject) : HelperEvent

    /** The connection ended. No events follow. */
    data object Disconnected : HelperEvent

    companion object {
        internal fun parse(name: String, data: JSONObject): HelperEvent = when (name) {
            "focus" -> Focus(HelperFocus.parse(data))
            "shortcuts.changed" -> ShortcutsChanged
            "displays.changed" -> DisplaysChanged
            "spaces.changed" -> SpacesChanged
            else -> Other(name, data)
        }
    }
}

/** A failure talking to the helper. */
sealed class HelperException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** The helper answered with an error. [code] is stable; see docs/HELPER.md. */
    open class Remote(val code: String, message: String) : HelperException("$code: $message")

    /** The helper cannot do this on this Mac. */
    class Unsupported(message: String) : Remote("unsupported", message)

    /** Pairing is not open on the Mac: the user must choose "Pair a Phone…" in the helper's menu. */
    class PairingClosed : HelperException("pairing is not open on the Mac")

    /** Another phone is pairing right now. */
    class Busy : HelperException("another phone is pairing")

    /** The code was wrong. At zero tries left, the user must start pairing again on the Mac. */
    class WrongCode(val triesLeft: Int) : HelperException("wrong code, $triesLeft tries left")

    /** The helper did not prove that it knew the code, or does not hold the paired key. */
    class NotAuthenticated(message: String) : HelperException(message)

    /** The helper no longer knows this phone: pair again. */
    class NotPaired : HelperException("the helper does not know this phone")

    /** The helper broke the protocol, or a frame failed authentication. */
    class Protocol(message: String) : HelperException(message)

    /** The helper did not answer a request in time. */
    class Timeout(method: String) : HelperException("the helper did not answer $method in time")

    /** The connection is closed. */
    class Closed(cause: Throwable? = null) : HelperException("the helper connection is closed", cause)
}
