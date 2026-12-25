// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import kotlin.math.cos
import kotlin.math.sin

/**
 * The session icon (`ic_session`) after its strings let go: they stay where they are, and the pointer
 * drops to the ground and breaks. At [progress] 0 it is the whole icon, at 1 the pieces lie still.
 * The ground is a little below the icon, so this draws outside its bounds.
 */
@Composable
internal fun FallenPuppet(progress: () -> Float, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val t = progress().coerceIn(0f, 1f)
        scale(size.width / ICON_UNITS, pivot = Offset.Zero) {
            for (string in STRINGS) drawPath(string.path(), color)
            // One path, so that no hairlines show between the pieces before they break.
            if (t < IMPACT) {
                val dropped = t / IMPACT
                drawPath(POINTER.map { it + Offset(0f, DROP * dropped * dropped) }.path(), color)
            } else {
                for (piece in PIECES) drawPath(piece.at((t - IMPACT) / (1 - IMPACT)).path(), color)
            }
        }
    }
}

/** A piece of the pointer. It comes to rest around [restX] on the ground, turned by [turn] degrees. */
internal class PuppetPiece(private val outline: List<Offset>, private val restX: Float, private val turn: Float, private val hop: Float) {
    private val center = outline.reduce(Offset::plus) / outline.size.toFloat()
    private val restY = GROUND - turned(turn).maxOf { it.y }

    /** The outline at [t], from 0 when the pointer hits the ground to 1 when the piece lies still. */
    fun at(t: Float): List<Offset> {
        val slowing = 1 - (1 - t) * (1 - t)
        val x = center.x + (restX - center.x) * slowing
        val start = center.y + DROP
        val points = turned(turn * slowing)
        // It hops, then falls. It never goes through the ground, however it is turned on the way.
        val y = start + (restY - start) * t * t - hop * 4 * t * (1 - t)
        val lowest = GROUND - points.maxOf { it.y }
        return points.map { it + Offset(x, minOf(y, lowest)) }
    }

    /** The outline around its own center. */
    private fun turned(degrees: Float): List<Offset> {
        val angle = Math.toRadians(degrees.toDouble())
        val (sin, cos) = sin(angle).toFloat() to cos(angle).toFloat()
        return outline.map { (it - center).let { p -> Offset(p.x * cos - p.y * sin, p.x * sin + p.y * cos) } }
    }
}

private fun List<Offset>.path() = Path().apply {
    forEachIndexed { index, point -> if (index == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y) }
    close()
}

private const val ICON_UNITS = 24f

/** The part of the time in which the pointer falls in one piece. */
private const val IMPACT = 0.35f

/** Where the pieces lie, in the icon's units. */
internal const val GROUND = 27.5f
private const val POINTER_BOTTOM = 23.41f
private const val DROP = GROUND - POINTER_BOTTOM

// The icon's own outline, cut along lines that meet inside the pointer.
private val STRINGS = listOf(
    listOf(Offset(6.8f, 0f), Offset(8.4f, 0f), Offset(8.4f, 8.07f), Offset(6.8f, 6.47f)),
    listOf(Offset(13.2f, 0f), Offset(14.8f, 0f), Offset(14.8f, 14.47f), Offset(13.2f, 12.87f)),
)
private val TIP = Offset(6.8f, 6.47f)
private val RIGHT_CUT = Offset(11.2f, 10.87f)
private val WING = listOf(Offset(16.94f, 16.61f), Offset(17.1f, 17.4f), Offset(16.41f, 17.97f))
private val TAIL_RIGHT = Offset(13.72f, 18.11f)
private val TAIL = listOf(Offset(15.26f, 21.42f), Offset(14.86f, 22.49f), Offset(12.82f, 23.41f), Offset(11.77f, 23.01f))
private val TAIL_LEFT = Offset(10.19f, 19.53f)
private val HEEL = listOf(Offset(8.14f, 21.43f), Offset(7.3f, 21.6f), Offset(6.8f, 20.84f))
private val LEFT_CUT = Offset(6.8f, 13.2f)
private val MIDDLE = Offset(10.4f, 15.2f)

private val POINTER = listOf(TIP) + WING + TAIL_RIGHT + TAIL + TAIL_LEFT + HEEL

internal val PIECES = listOf(
    PuppetPiece(listOf(LEFT_CUT, MIDDLE, TAIL_LEFT) + HEEL, restX = 2f, turn = -82f, hop = 2.5f),
    PuppetPiece(listOf(TIP, RIGHT_CUT, MIDDLE, LEFT_CUT), restX = 9f, turn = -118f, hop = 1f),
    PuppetPiece(listOf(TAIL_RIGHT) + TAIL + TAIL_LEFT + MIDDLE, restX = 15.5f, turn = 68f, hop = 1.5f),
    PuppetPiece(listOf(RIGHT_CUT) + WING + TAIL_RIGHT + MIDDLE, restX = 22.5f, turn = 140f, hop = 3f),
)
