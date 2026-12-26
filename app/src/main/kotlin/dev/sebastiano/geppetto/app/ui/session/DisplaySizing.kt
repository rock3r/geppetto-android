// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.ui.UiText
import kotlin.math.roundToInt

/**
 * Chooses the virtual display to ask the Mac for.
 *
 * A phone-sized display is too small for macOS, so the display is at least [MIN_LONG] × [MIN_SHORT]
 * points at 2x (Retina), in the window's orientation. It has the window's shape, so that zoomed out
 * it fills the screen; the user pans and zooms to read it.
 *
 * [decoderFits] says whether the hardware decoder can show a picture of the given size in pixels.
 * When it cannot, the display shrinks, but never below the minimum. If that is still too much, the display is not Retina.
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
    // Not even the smallest display fits at Retina sharpness: ask for a quarter of the pixels.
    val scale = if (decoderFits(longPoints * SCALE, shortPoints * SCALE)) SCALE else 1
    return if (landscape) {
        DisplayRequest(longPoints, shortPoints, scale)
    } else {
        DisplayRequest(shortPoints, longPoints, scale)
    }
}

private fun even(value: Int): Int = value and 1.inv()

const val MIN_LONG = 1280
const val MIN_SHORT = 720
private const val SCALE = 2
private const val SHRINK_STEP = 0.95

/** The size of the Mac's display, as chosen in Settings. */
sealed interface DisplaySize {
    /** The display takes the window's shape; see [displayRequestFor]. The default. */
    data object MatchPhone : DisplaySize

    /**
     * A display of this size in points, [longPoints] by [shortPoints]. It turns with the phone, so
     * it is landscape when the window is. [retina] doubles the pixels for sharper text.
     */
    data class Fixed(val longPoints: Int, val shortPoints: Int, val retina: Boolean) : DisplaySize {
        val scale: Int get() = if (retina) 2 else 1
    }

    companion object {
        /** Common Mac display sizes, in points, as macOS lists them. */
        val presets = listOf(
            1280 to 720, 1280 to 800, 1440 to 900, 1512 to 982, 1680 to 1050, 1920 to 1080, 1920 to 1200, 2560 to 1440,
        )

        const val MIN_SIDE = 640
        const val MAX_SIDE = 4096

        /** Stored as "phone" or "1920x1080@2". Anything unreadable is [MatchPhone]. */
        fun parse(text: String?): DisplaySize {
            val match = text?.let { Regex("""(\d+)x(\d+)@([12])""").matchEntire(it) } ?: return MatchPhone
            val (long, short, scale) = match.destructured
            return Fixed(long.toInt(), short.toInt(), scale == "2").takeIf { problemWith(it, decoderFits = { _, _ -> true }) == null }
                ?: MatchPhone
        }

        fun format(size: DisplaySize): String = when (size) {
            MatchPhone -> "phone"
            is Fixed -> "${size.longPoints}x${size.shortPoints}@${size.scale}"
        }

        /** Why the Mac cannot be asked for [size], in words for the user, or null when it can. */
        fun problemWith(size: Fixed, decoderFits: (Int, Int) -> Boolean): UiText? = when {
            size.longPoints < size.shortPoints -> UiText(R.string.size_problem_order)
            size.shortPoints < MIN_SIDE -> UiText(R.string.size_problem_small, MIN_SIDE)
            size.longPoints > MAX_SIDE -> UiText(R.string.size_problem_large, MAX_SIDE)
            !decoderFits(size.longPoints * size.scale, size.shortPoints * size.scale) ->
                if (size.retina) UiText(R.string.size_problem_decoder_retina)
                else UiText(R.string.size_problem_decoder)
            else -> null
        }
    }
}

/** The display to ask the Mac for: [size] when it is fixed, else one of the window's shape. */
fun displayRequestFor(size: DisplaySize, windowWidth: Int, windowHeight: Int, decoderFits: (Int, Int) -> Boolean): DisplayRequest =
    when (size) {
        DisplaySize.MatchPhone -> displayRequestFor(windowWidth, windowHeight, decoderFits)
        is DisplaySize.Fixed -> {
            // Sizes are even, as the Mac's encoder wants them.
            val long = even(size.longPoints)
            val short = even(size.shortPoints)
            if (windowWidth >= windowHeight) DisplayRequest(long, short, size.scale) else DisplayRequest(short, long, size.scale)
        }
    }
