// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.stage

import androidx.compose.animation.core.EaseInOutSine
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * Geppetto's one visual idea: the phone holds the strings. Macs hang from the top edge of the screen,
 * and the "sunny" shape chosen in Android UX Studio is the spotlight on them.
 */

/** What the hanging Mac is doing. */
enum class Puppet {
    /** Waiting: the light turns slowly and the Mac sways. */
    Moving,

    /** Hanging still. */
    Still,

    /** The strings are cut and the Mac has dropped. */
    Dropped,
}

/**
 * A Mac on two strings in front of a spotlight. The strings start at the very top of this drawing, so
 * put it at the top edge of whatever holds the Mac. It is decoration: say in text what is going on.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HangingMac(puppet: Puppet, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val sunny = MaterialShapes.Sunny.toShape()
    // Read while drawing, so the animation redraws without recomposing.
    val turn: () -> Float
    val sway: () -> Float
    if (puppet == Puppet.Moving) {
        // With animations turned off in Android's settings these stand still.
        val stage = rememberInfiniteTransition(label = "stage")
        val turning by stage.animateFloat(0f, 360f, infiniteRepeatable(tween(24_000, easing = LinearEasing)), label = "light")
        val swaying by stage.animateFloat(-2.5f, 2.5f, infiniteRepeatable(tween(1_800, easing = EaseInOutSine), RepeatMode.Reverse), label = "sway")
        turn = { turning }
        sway = { swaying }
    } else {
        turn = { 0f }
        sway = { 0f }
    }
    Box(
        modifier.drawWithCache {
            val light = minOf(size.width, size.height) * 0.86f
            val outline = sunny.createOutline(Size(light, light), layoutDirection, this)
            val lightAt = Offset((size.width - light) / 2f, size.height - light)
            val macWidth = light * 0.56f
            val dropped = puppet == Puppet.Dropped
            onDrawBehind {
                translate(lightAt.x, lightAt.y) {
                    rotate(turn(), pivot = Offset(light / 2f, light / 2f)) {
                        if (dropped) drawOutline(outline, colors.outlineVariant, style = Stroke(2.dp.toPx()))
                        else drawOutline(outline, colors.surfaceContainerHighest)
                    }
                }
                val macLeft = (size.width - macWidth) / 2f
                val macTop = lightAt.y + light * if (dropped) 0.42f else 0.29f
                val left = macLeft + macWidth * 0.18f
                val right = macLeft + macWidth * 0.82f
                val string = Stroke(2.dp.toPx(), cap = StrokeCap.Round)
                if (dropped) {
                    // What is left of the strings, and the Mac below, fallen to one side.
                    drawLine(colors.outline, Offset(left, 0f), Offset(left, macTop * 0.42f), string.width, StrokeCap.Round)
                    drawLine(colors.outline, Offset(right, 0f), Offset(right, macTop * 0.3f), string.width, StrokeCap.Round)
                    rotate(-11f, pivot = Offset(size.width / 2f, macTop + macWidth * 0.4f)) {
                        drawMac(Offset(macLeft, macTop), macWidth, body = colors.onSurface, screen = colors.surface)
                    }
                } else {
                    rotate(sway(), pivot = Offset(size.width / 2f, 0f)) {
                        drawLine(colors.onSurface, Offset(left, 0f), Offset(left, macTop + macWidth * 0.04f), string.width, StrokeCap.Round)
                        drawLine(colors.onSurface, Offset(right, 0f), Offset(right, macTop + macWidth * 0.04f), string.width, StrokeCap.Round)
                        drawMac(Offset(macLeft, macTop), macWidth, body = colors.onSurface, screen = colors.surface)
                    }
                }
            }
        },
    )
}

/** A Mac's screen on its stand, with the pointer on it. [width] is the screen's. */
private fun DrawScope.drawMac(at: Offset, width: Float, body: Color, screen: Color) {
    val height = width * 0.66f
    val bezel = width * 0.055f
    drawRoundRect(body, at, Size(width, height), CornerRadius(width * 0.09f))
    drawRoundRect(screen, at + Offset(bezel, bezel), Size(width - 2 * bezel, height - 2 * bezel), CornerRadius(width * 0.045f))
    drawRect(body, at + Offset(width * 0.42f, height - 1f), Size(width * 0.16f, width * 0.12f))
    drawRoundRect(body, at + Offset(width * 0.29f, height + width * 0.1f), Size(width * 0.42f, width * 0.06f), CornerRadius(width * 0.03f))
    // The pointer, the same arrow as in the app's icon.
    val unit = width * 0.021f
    val tip = at + Offset(width * 0.42f, height * 0.24f)
    val arrow = Path().apply {
        moveTo(tip.x, tip.y)
        for ((x, y) in ARROW) lineTo(tip.x + x * unit, tip.y + y * unit)
        close()
    }
    drawPath(arrow, body)
    drawPath(arrow, body, style = Stroke(unit, join = StrokeJoin.Round))
}

/** The pointer's corners after its tip, in the units of the icon's drawing. */
private val ARROW = listOf(0f to 12.2f, 2.8f to 9.6f, 4.8f to 14f, 6.8f to 13.1f, 4.8f to 8.8f, 8.6f to 8.6f)

/**
 * Draws the two strings an element hangs on, from [length] above it down to its top edge. The space
 * above the element must be free: give a list items this much spacing.
 */
fun Modifier.hangingOnStrings(color: Color, length: Dp): Modifier = drawBehind {
    val inset = 44.dp.toPx().coerceAtMost(size.width / 4f)
    for (x in listOf(inset, size.width - inset)) {
        drawLine(color, Offset(x, -length.toPx()), Offset(x, 0f), 2.dp.toPx())
    }
}

/**
 * A whole screen with the hanging Mac and what there is to say about it. Tall windows put the words
 * under the Mac, wide ones beside it.
 */
@Composable
fun Stage(puppet: Puppet, modifier: Modifier = Modifier, words: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) { StageLayout(puppet, words) }
}

@Composable
private fun StageLayout(puppet: Puppet, words: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints {
        if (maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize()) {
                // Not inset at the top: the strings come from the very edge of the screen.
                HangingMac(puppet, Modifier.weight(1f).fillMaxHeight(0.86f))
                Box(Modifier.weight(1f).fillMaxHeight().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End + WindowInsetsSides.Vertical)), contentAlignment = Alignment.CenterStart) {
                    Column(
                        Modifier.widthIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        content = words,
                    )
                }
            }
        } else {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                HangingMac(puppet, Modifier.weight(1f).fillMaxWidth())
                Box(Modifier.weight(0.9f).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)), contentAlignment = Alignment.TopCenter) {
                    Column(
                        Modifier.widthIn(max = 480.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        content = words,
                    )
                }
            }
        }
    }
}
