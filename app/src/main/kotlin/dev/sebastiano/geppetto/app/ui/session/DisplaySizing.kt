// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import kotlin.math.roundToInt

/**
 * Chooses the virtual display to ask the Mac for.
 *
 * A phone-sized display is too small for macOS, so the display is at least [MIN_LONG] × [MIN_SHORT]
 * points at 2x (Retina), in the window's orientation. It has the window's shape, so that zoomed out
 * it fills the screen; the user pans and zooms to read it.
 *
 * [decoderFits] says whether the hardware decoder can show a picture of the given size in pixels.
 * When it cannot, the display shrinks, but never below the minimum.
 */
fun displayRequestFor(windowWidth: Int, windowHeight: Int, decoderFits: (Int, Int) -> Boolean): DisplayRequest {
    val landscape = windowWidth >= windowHeight
    val long = maxOf(windowWidth, windowHeight, 1)
    val short = maxOf(minOf(windowWidth, windowHeight), 1)
    val aspect = long.toDouble() / short
    var longPoints: Int
    var shortPoints: Int
    if (aspect >= MIN_LONG.toDouble() / MIN_SHORT) {
        shortPoints = maxOf(MIN_SHORT, short)
        longPoints = (shortPoints * aspect).roundToInt()
    } else {
        longPoints = maxOf(MIN_LONG, long)
        shortPoints = (longPoints / aspect).roundToInt()
    }
    longPoints = even(longPoints)
    shortPoints = even(shortPoints)
    while (!decoderFits(longPoints * SCALE, shortPoints * SCALE) && (longPoints > MIN_LONG || shortPoints > MIN_SHORT)) {
        longPoints = even(maxOf(MIN_LONG, (longPoints * SHRINK_STEP).toInt()))
        shortPoints = even(maxOf(MIN_SHORT, (shortPoints * SHRINK_STEP).toInt()))
    }
    return if (landscape) {
        DisplayRequest(longPoints, shortPoints, SCALE)
    } else {
        DisplayRequest(shortPoints, longPoints, SCALE)
    }
}

private fun even(value: Int): Int = value and 1.inv()

const val MIN_LONG = 1280
const val MIN_SHORT = 720
private const val SCALE = 2
private const val SHRINK_STEP = 0.95
