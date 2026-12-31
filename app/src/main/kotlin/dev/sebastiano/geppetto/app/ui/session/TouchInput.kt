// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.IntSize
import dev.sebastiano.geppetto.app.shortcuts.MacAction
import dev.sebastiano.geppetto.app.data.PointerMode
import dev.sebastiano.geppetto.app.session.PointerButton
import dev.sebastiano.geppetto.app.session.RemoteSession
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the touch gestures share with what is drawn: the mode, and precise mode's finger. */
@Stable
class PointerState(mode: PointerMode) {
    var mode by mutableStateOf(mode)

    /** Whether precise mode is on: the pointer moves at half speed and the loupe shows. */
    var precise by mutableStateOf(false)
        internal set

    /** The finger that drives precise mode, in screen pixels. */
    var finger by mutableStateOf(Offset.Zero)
        internal set

    /** Where Geppetto last put the Mac's pointer, in the Mac's pixels. */
    internal var position: Offset? = null

    /** The last tap that clicked on the Mac, and where. Not a drag, and not a secondary click. */
    internal var lastClick by mutableStateOf<Click?>(null)
}

/** A click at [position], in the Mac's pixels. Two clicks at the same place are not equal. */
internal class Click(val position: Offset)

/**
 * Touch on the Mac's picture, in the mode [pointer] names (docs/INTERACTION.md):
 *
 * Direct mode: the pointer jumps to the finger. A tap clicks there at once; pressing and moving
 * drags with the button down. A second tap soon after and close by clicks exactly where the first
 * one did: two taps never land on the same spot, and the Mac takes clicks apart for two single ones.
 *
 * Trackpad mode: the pointer moves by the finger's movement, faster for faster moves. A tap clicks
 * where the pointer is; a tap and then a press that moves drags. So that the Mac does not take that
 * press for the second click of a double click, a tap's click waits until it is clear that no drag
 * follows (Android's double-tap time), as tap-to-click does on a Mac trackpad. When the pointer is
 * not in the picture, such as on another app's display, a tap brings it back and does not click:
 * the user could not see where the click would land.
 *
 * Both modes:
 * - two fingers tapping together: secondary click;
 * - two fingers moving together: scroll; pinching: zoom the picture ([onView]);
 * - three fingers swiping (trackpad mode only): up for Mission Control, down for the app's
 *   windows, left or right for the next desktop, as on a Mac trackpad ([onSwipe]). One swipe
 *   sends one action; the fingers must lift before the next.
 * - one finger held still: precise mode. The pointer moves at half the finger's speed and the
 *   loupe shows. More fingers click without moving the pointer: one taps to click and holds to
 *   drag, two tap for a secondary click ([PreciseTaps]).
 *   Lifting the first finger leaves the pointer where it is, without a click.
 *
 * Nothing here waits for an animation; every event goes out at once, except the trackpad tap.
 */
suspend fun PointerInputScope.touchInput(
    session: RemoteSession,
    pointer: PointerState,
    viewport: Viewport,
    contentSize: IntSize,
    onSwipe: (MacAction) -> Unit,
    onPreciseStart: () -> Unit,
) = coroutineScope {
    val swipeDistance = SWIPE_DISTANCE_DP * density
    val slop = viewConfiguration.touchSlop
    val longPress = viewConfiguration.longPressTimeoutMillis
    val doubleTap = viewConfiguration.doubleTapTimeoutMillis
    // A trackpad tap's click, waiting to see whether a drag follows.
    var pendingClick: Job? = null
    // Direct mode's last tap, for the second tap of a double tap.
    var lastTap: Tap? = null

    fun clamp(point: Offset) = Offset(
        point.x.coerceIn(0f, (contentSize.width - 1).toFloat()),
        point.y.coerceIn(0f, (contentSize.height - 1).toFloat()),
    )

    fun moveTo(point: Offset) {
        val clamped = clamp(point)
        pointer.position = clamped
        session.movePointer(clamped.x.toInt(), clamped.y.toInt())
    }

    fun here(): Pair<Int, Int> {
        val point = pointer.position ?: Offset(contentSize.width / 2f, contentSize.height / 2f)
        return point.x.toInt() to point.y.toInt()
    }

    fun press(button: PointerButton) = here().let { (x, y) -> session.pressPointer(button, x, y) }

    fun release(button: PointerButton) = here().let { (x, y) -> session.releasePointer(button, x, y) }

    fun click(button: PointerButton = PointerButton.Primary) {
        press(button)
        release(button)
        if (button == PointerButton.Primary) here().let { (x, y) -> pointer.lastClick = Click(Offset(x.toFloat(), y.toFloat())) }
    }

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        // A mouse is handled by mouseInput, button by button.
        if (down.type == PointerType.Mouse) return@awaitEachGesture
        val mode = pointer.mode
        // In direct mode, a finger that lands on the black bars beside the picture points at nothing
        // on the Mac. In trackpad mode the whole screen is the trackpad.
        val onPicture = mode == PointerMode.Trackpad || viewport.bounds.contains(down.position)

        // A trackpad press soon after a tap: a drag, if it moves. Otherwise the tap's click is owed.
        val followsTap = pendingClick?.isActive == true
        pendingClick?.cancel()
        pendingClick = null
        var owedClick = followsTap
        fun payOwedClick() {
            if (owedClick) click()
            owedClick = false
        }

        if (mode == PointerMode.Trackpad) {
            // Start from where the Mac says its pointer is: the Mac's own mouse may have moved it.
            session.cursor.value.position?.let { pointer.position = Offset(it.x.toFloat(), it.y.toFloat()) }
        }
        val isPointerAway = mode == PointerMode.Trackpad && session.cursor.value.position == null
        // The second tap of a double tap leaves the pointer where the first one clicked.
        var stays = mode == PointerMode.Direct && onPicture &&
            isSecondTap(lastTap, Tap(down.position, down.uptimeMillis), doubleTap, DOUBLE_TAP_DISTANCE_DP * density)
        lastTap = null
        fun land() {
            stays = false
            moveTo(viewport.toContent(down.position))
        }
        if (mode == PointerMode.Direct && onPicture && !stays) land()

        var phase = Phase.Undecided
        var last = down.position
        var lastTime = down.uptimeMillis
        var buttonDown = false
        var maxFingers = 1
        var cancelled = false
        // Precise mode.
        var preciseFingerStart = Offset.Zero
        var precisePointerStart = Offset.Zero
        val preciseTaps = PreciseTaps(slop, longPress, doubleTap, ::press, ::release)
        var preciseOthers = 0
        // Two fingers.
        var twoStartCentroid = Offset.Zero
        var twoStartSpan = 0f
        var lastCentroid = Offset.Zero
        var lastSpan = 0f
        var fingers = 0

        fun startPrecise(at: Offset) {
            payOwedClick()
            if (stays) land()
            phase = Phase.Precise
            preciseFingerStart = at
            precisePointerStart = pointer.position ?: clamp(viewport.toContent(at))
            pointer.position = precisePointerStart
            // A second finger can click before this one moves: show where.
            if (isPointerAway) moveTo(precisePointerStart)
            pointer.finger = at
            pointer.precise = true
            onPreciseStart()
        }

        try {
            while (true) {
                val holdsAt = preciseTaps.holdsAt.takeIf { phase == Phase.Precise }
                val event: PointerEvent? = if (holdsAt != null) {
                    val remaining = holdsAt - lastTime
                    if (remaining <= 0) null else withTimeoutOrNull(remaining) { awaitPointerEvent() }
                } else if (phase == Phase.Undecided && onPicture) {
                    val remaining = longPress - (lastTime - down.uptimeMillis)
                    if (remaining <= 0) null else withTimeoutOrNull(remaining) { awaitPointerEvent() }
                } else {
                    awaitPointerEvent()
                }
                if (event == null && holdsAt != null) {
                    lastTime = holdsAt
                    if (preciseTaps.update(preciseOthers, pointer.finger, holdsAt) == PreciseTaps.Pointer.StartsAgain) {
                        preciseFingerStart = pointer.finger
                        precisePointerStart = pointer.position!!
                    }
                    continue
                }
                if (event == null) {
                    // Held still for the long-press time.
                    startPrecise(last)
                    continue
                }
                event.changes.firstOrNull()?.let { lastTime = it.uptimeMillis }
                val pressed = event.changes.filter { it.pressed }
                if (pressed.isEmpty()) {
                    // Something else took the lift (the system, or a view above): the gesture was called off.
                    cancelled = event.changes.any { it.isConsumed }
                    break
                }
                maxFingers = max(maxFingers, pressed.size)

                if (phase == Phase.Precise) {
                    val first = pressed.firstOrNull { it.id == down.id }
                    if (first == null) {
                        // The first finger lifted while another stays: precise mode is over.
                        preciseTaps.end()
                        pointer.precise = false
                        phase = Phase.Finished
                    } else {
                        preciseOthers = pressed.size - 1
                        val movement = preciseTaps.update(preciseOthers, first.position, lastTime)
                        val fingerMoved = first.position != pointer.finger
                        pointer.finger = first.position
                        if (movement == PreciseTaps.Pointer.StartsAgain) {
                            preciseFingerStart = first.position
                            precisePointerStart = pointer.position!!
                        } else if (movement == PreciseTaps.Pointer.Follows && fingerMoved) {
                            val moved = (first.position - preciseFingerStart) * (PRECISE_SPEED * viewport.contentPerScreenPixel)
                            moveTo(precisePointerStart + moved)
                            viewport.reveal(pointer.position!!, REVEAL_MARGIN)
                        }
                    }
                    event.changes.forEach { it.consume() }
                    continue
                }
                if (phase == Phase.Finished) {
                    event.changes.forEach { it.consume() }
                    continue
                }

                if (pressed.size >= 2) {
                    val centroid = pressed.fold(Offset.Zero) { sum, change -> sum + change.position } / pressed.size.toFloat()
                    val span = pressed.map { (it.position - centroid).getDistance() }.average().toFloat()
                    if (mode == PointerMode.Trackpad && pressed.size >= 3 && phase != Phase.ThreeFingers) {
                        // A third finger turns any two-finger gesture into a swipe.
                        if (buttonDown) release(PointerButton.Primary)
                        buttonDown = false
                        payOwedClick()
                        phase = Phase.ThreeFingers
                        twoStartCentroid = centroid
                    }
                    when (phase) {
                        Phase.Undecided, Phase.Moving, Phase.Dragging -> {
                            if (buttonDown) release(PointerButton.Primary)
                            buttonDown = false
                            payOwedClick()
                            if (stays) land()
                            phase = Phase.TwoFingers
                            twoStartCentroid = centroid
                            twoStartSpan = span
                        }
                        Phase.TwoFingers -> if (pressed.size != fingers) {
                            // A finger joined or left: the centre and spread jump, which is not a movement.
                            twoStartCentroid = centroid
                            twoStartSpan = span
                        } else when {
                            abs(span - twoStartSpan) > slop -> phase = Phase.Pinching
                            (centroid - twoStartCentroid).getDistance() > slop -> phase = Phase.Scrolling
                        }
                        Phase.Scrolling -> if (pressed.size == fingers) {
                            val delta = centroid - lastCentroid
                            session.scroll(delta.x / density, delta.y / density)
                        }
                        Phase.Pinching -> if (pressed.size == fingers) {
                            val factor = if (lastSpan > 0f && span > 0f) span / lastSpan else 1f
                            viewport.transform(centroid, centroid - lastCentroid, factor)
                        }
                        Phase.ThreeFingers -> if (pressed.size != fingers) {
                            twoStartCentroid = centroid
                        } else {
                            swipeAction(centroid - twoStartCentroid, swipeDistance)?.let { action ->
                                onSwipe(action)
                                phase = Phase.Finished
                            }
                        }
                        else -> Unit
                    }
                    fingers = pressed.size
                    lastCentroid = centroid
                    lastSpan = span
                    event.changes.forEach { it.consume() }
                    continue
                }
                fingers = pressed.size
                // One finger, after a two-finger gesture: nothing more until all fingers lift.
                if (phase.isTwoFinger || !onPicture) {
                    event.changes.forEach { it.consume() }
                    continue
                }

                val change = pressed.first()
                if (phase == Phase.Undecided && (change.position - down.position).getDistance() > slop) {
                    phase = when {
                        mode == PointerMode.Direct -> Phase.Dragging
                        owedClick -> Phase.Dragging
                        else -> Phase.Moving
                    }
                    // The tap before a trackpad drag is part of the drag, not a click.
                    owedClick = false
                    if (phase == Phase.Dragging) {
                        // Not a second tap after all: drag from under the finger.
                        if (stays) land()
                        press(PointerButton.Primary)
                        buttonDown = true
                    }
                }
                if (phase == Phase.Moving || phase == Phase.Dragging) {
                    val delta = change.position - last
                    if (delta != Offset.Zero) {
                        if (mode == PointerMode.Direct) {
                            moveTo(viewport.toContent(change.position))
                        } else {
                            val elapsed = (change.uptimeMillis - change.previousUptimeMillis).coerceAtLeast(1)
                            val speed = delta.getDistance() / density / elapsed
                            val gain = 1f + minOf(MAX_EXTRA_GAIN, speed * ACCELERATION)
                            val start = pointer.position ?: Offset(contentSize.width / 2f, contentSize.height / 2f)
                            moveTo(start + delta * (gain * viewport.contentPerScreenPixel))
                            viewport.reveal(pointer.position!!, REVEAL_MARGIN)
                        }
                    }
                }
                last = change.position
                change.consume()
            }
        } finally {
            // However the gesture ends (lifted, called off, or this input handler stopped), the
            // Mac's button must not stay down.
            if (buttonDown) release(PointerButton.Primary)
            preciseTaps.end()
            pointer.precise = false
        }
        if (cancelled) return@awaitEachGesture
        when {
            isPointerAway && (phase == Phase.Undecided || phase == Phase.TwoFingers) -> {
                moveTo(pointer.position ?: Offset(contentSize.width / 2f, contentSize.height / 2f))
                viewport.reveal(pointer.position!!, REVEAL_MARGIN)
            }
            phase == Phase.TwoFingers && maxFingers == 2 && lastTime - down.uptimeMillis < longPress -> click(PointerButton.Secondary)
            phase != Phase.Undecided || !onPicture -> payOwedClick()
            mode == PointerMode.Direct -> {
                click()
                // A third tap clicks there too: a triple click selects a line.
                lastTap = Tap(down.position, lastTime)
            }
            owedClick -> {
                // The second tap of a double tap: both clicks, now.
                click()
                click()
            }
            else -> pendingClick = launch {
                delay(doubleTap)
                click()
            }
        }
    }
}

/** Where and when a finger tapped. */
internal data class Tap(val position: Offset, val uptimeMillis: Long)

/** Whether [next] lands soon enough after [previous] lifted, and close enough, to be meant for the same spot. */
internal fun isSecondTap(previous: Tap?, next: Tap, timeoutMillis: Long, distance: Float): Boolean =
    previous != null && next.uptimeMillis - previous.uptimeMillis <= timeoutMillis &&
        (next.position - previous.position).getDistance() <= distance

private enum class Phase {
    Undecided, Moving, Dragging, Precise, TwoFingers, Scrolling, Pinching, ThreeFingers, Finished;

    val isTwoFinger: Boolean get() = this == TwoFingers || this == Scrolling || this == Pinching || this == ThreeFingers
}

/**
 * The action a three-finger swipe by [moved] asks for, once it has gone [distance] along one
 * axis. Swiping left shows the desktop on the right, as on a Mac trackpad.
 */
internal fun swipeAction(moved: Offset, distance: Float): MacAction? {
    val x = abs(moved.x)
    val y = abs(moved.y)
    if (maxOf(x, y) < distance) return null
    return when {
        y >= x && moved.y < 0 -> MacAction.MissionControl
        y >= x -> MacAction.ApplicationWindows
        moved.x < 0 -> MacAction.DesktopRight
        else -> MacAction.DesktopLeft
    }
}

/** How far three fingers move before the swipe counts, in dp. */
private const val SWIPE_DISTANCE_DP = 48f

/** How far apart the taps of a double tap may land, in dp. */
private const val DOUBLE_TAP_DISTANCE_DP = 40f

/** Precise mode moves the pointer at this fraction of the finger's speed. */
private const val PRECISE_SPEED = 0.5f

/** Trackpad acceleration: extra gain per dp/ms of finger speed, and its limit. */
private const val ACCELERATION = 1.5f
private const val MAX_EXTRA_GAIN = 2f

/** How close to the screen's edge the pointer may come before a zoomed-in picture follows it, in pixels. */
private const val REVEAL_MARGIN = 96f
