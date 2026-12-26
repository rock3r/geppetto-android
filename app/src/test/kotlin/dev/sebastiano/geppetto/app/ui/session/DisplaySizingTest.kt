// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.ui.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DisplaySizingTest {
    private val anySize: (Int, Int) -> Boolean = { _, _ -> true }

    @Test
    fun aPortraitPhoneGetsATallDisplayAtLeast720PointsWide() {
        // Pixel 7 Pro window, about 411 × 891 dp.
        val request = displayRequestFor(411, 891, anySize)
        assertEquals(720, request.widthPoints)
        assertEquals(1560, request.heightPoints)
        assertEquals(2, request.scale)
    }

    @Test
    fun aLandscapePhoneGetsAWideDisplayAtLeast720PointsHigh() {
        val request = displayRequestFor(891, 411, anySize)
        assertEquals(1560, request.widthPoints)
        assertEquals(720, request.heightPoints)
    }

    @Test
    fun aSquarishWindowKeepsTheLongSideAtLeast1280() {
        // A foldable's inner screen, about 4:3.
        val request = displayRequestFor(800, 600, anySize)
        assertEquals(1280, request.widthPoints)
        assertEquals(960, request.heightPoints)
    }

    @Test
    fun aLargeTabletWindowIsUsedAsItIs() {
        val request = displayRequestFor(1600, 1000, anySize)
        assertEquals(1600, request.widthPoints)
        assertEquals(1000, request.heightPoints)
    }

    @Test
    fun theDisplayShrinksToWhatTheDecoderCanShowButNotBelowTheMinimum() {
        // A decoder that takes at most 3840 × 2176, either way round.
        val fits = { w: Int, h: Int -> (w <= 3840 && h <= 2176) || (h <= 3840 && w <= 2176) }
        val request = displayRequestFor(1000, 2400, fits)
        assertTrue(fits(request.widthPoints * 2, request.heightPoints * 2))
        assertTrue(request.widthPoints >= 720 && request.heightPoints >= 1280)

        val stubborn = displayRequestFor(411, 891) { _, _ -> false }
        assertEquals(720, stubborn.widthPoints)
        assertEquals(1280, stubborn.heightPoints)
    }

    @Test
    fun aSmallDecoderGetsTheSmallestDisplayWithoutRetina() {
        val request = displayRequestFor(411, 891) { w, h -> maxOf(w, h) <= 1920 && minOf(w, h) <= 1088 }
        assertEquals(DisplayRequest(720, 1280, 1), request)
        assertEquals(2, displayRequestFor(411, 891, anySize).scale)
    }

    @Test
    fun sidesAreEven() {
        val request = displayRequestFor(413, 917, anySize)
        assertEquals(0, request.widthPoints % 2)
        assertEquals(0, request.heightPoints % 2)
    }

    @Test
    fun a1080pScreenGetsA1xDisplayOfItsOwnSize() {
        val request = externalDisplayRequest(ExternalScreen(2, "TV", 1920, 1080), anySize)
        assertEquals(DisplayRequest(1920, 1080, 1), request)
    }

    @Test
    fun a4kScreenGetsARetinaDisplay() {
        val request = externalDisplayRequest(ExternalScreen(2, "Monitor", 3840, 2160), anySize)
        assertEquals(DisplayRequest(1920, 1080, 2), request)
    }

    @Test
    fun anExternalDisplayShrinksUntilTheDecoderTakesIt() {
        val request = externalDisplayRequest(ExternalScreen(2, "Monitor", 5120, 2880)) { width, _ -> width <= 4096 }
        assertTrue(request.widthPoints * request.scale <= 4096)
        assertEquals(0, request.widthPoints % 2)
    }

    @Test
    fun aFixedSizeTurnsWithThePhone() {
        val size = DisplaySize.Fixed(1920, 1080, retina = false)
        assertEquals(DisplayRequest(1920, 1080, 1), displayRequestFor(size, 900, 400, anySize))
        assertEquals(DisplayRequest(1080, 1920, 1), displayRequestFor(size, 400, 900, anySize))
    }

    @Test
    fun aFixedSizeIsStoredAndReadBack() {
        val size = DisplaySize.Fixed(1680, 1050, retina = true)
        assertEquals(size, DisplaySize.parse(DisplaySize.format(size)))
        assertEquals(DisplaySize.MatchPhone, DisplaySize.parse(DisplaySize.format(DisplaySize.MatchPhone)))
        assertEquals(DisplaySize.MatchPhone, DisplaySize.parse("nonsense"))
        assertEquals(DisplaySize.MatchPhone, DisplaySize.parse("100x50@2"))
    }

    @Test
    fun sizesThePhoneCannotShowAreRefused() {
        val fits: (Int, Int) -> Boolean = { width, height -> width <= 4096 && height <= 4096 }
        assertEquals(null, DisplaySize.problemWith(DisplaySize.Fixed(1920, 1080, retina = true), fits))
        assertEquals(UiText(R.string.size_problem_decoder_retina), DisplaySize.problemWith(DisplaySize.Fixed(2560, 1440, retina = true), fits))
        assertEquals(null, DisplaySize.problemWith(DisplaySize.Fixed(2560, 1440, retina = false), fits))
        assertTrue(DisplaySize.problemWith(DisplaySize.Fixed(1080, 1920, retina = false), fits) != null)
    }
}
