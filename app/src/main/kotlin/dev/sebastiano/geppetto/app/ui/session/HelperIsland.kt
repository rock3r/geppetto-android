// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import android.graphics.RectF
import android.view.View
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.helper.HelperStatus
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** What the island says about the helper. */
enum class HelperNotice(@field:StringRes val word: Int, @field:StringRes val sentence: Int) {
    Connected(R.string.connected, R.string.island_connected),
    Disconnected(R.string.disconnected, R.string.island_disconnected),
}

/**
 * What to say when the helper's status goes from [before] to [now], or `null` for nothing. Only a
 * link that worked can be lost: a helper that never answered is not news.
 */
internal fun helperNotice(before: HelperStatus, now: HelperStatus): HelperNotice? = when {
    before !is HelperStatus.Connected && now is HelperStatus.Connected -> HelperNotice.Connected
    before is HelperStatus.Connected && now !is HelperStatus.Connected -> HelperNotice.Disconnected
    else -> null
}

/** Where the island is, in pixels: it grows from [hole] to [capsule], then sideways to [full]. */
internal data class IslandShape(val hole: Rect, val capsule: Rect, val full: Rect) {
    /** The bounds at [progress] from 0 to 1. A spring that passes 1 stretches the pill a little. */
    fun at(progress: Float): Rect {
        val t = progress.coerceAtLeast(0f)
        return if (t < CAPSULE_SHARE) lerp(hole, capsule, t / CAPSULE_SHARE) else lerp(capsule, full, (t - CAPSULE_SHARE) / (1 - CAPSULE_SHARE))
    }
}

/**
 * The island around the [camera] hole, with [side] on each side of it. If there is no hole, or no
 * room beside it, the island is a pill in the middle whose top is at [below].
 */
internal fun islandShape(camera: Rect?, windowWidth: Float, side: Float, minHeight: Float, pad: Float, dot: Float, below: Float): IslandShape {
    val hole = camera?.takeIf { it.left - side >= 0 && it.right + side <= windowWidth }
        ?: Rect(windowWidth / 2 - dot / 2, below + (minHeight - dot) / 2, windowWidth / 2 + dot / 2, below + (minHeight + dot) / 2)
    val height = max(hole.height + 2 * pad, minHeight)
    val top = (hole.center.y - height / 2).coerceAtLeast(0f)
    val capsuleSide = max(pad, (height - hole.width) / 2)
    return IslandShape(
        hole,
        capsule = Rect(hole.left - capsuleSide, top, hole.right + capsuleSide, top + height),
        full = Rect(hole.left - side, top, hole.right + side, top + height),
    )
}

/** The camera hole at the top edge. Its bounding box can run up to the edge, so prefer its outline. */
private fun View.cameraHole(): Rect? {
    val cutout = rootWindowInsets?.displayCutout ?: return null
    val box = cutout.boundingRectTop.takeIf { !it.isEmpty } ?: return null
    val outline = cutout.cutoutPath?.let { path -> RectF().also { path.computeBounds(it, true) } }
        ?.takeIf { !it.isEmpty && RectF(box).contains(it) }
    if (outline != null) return Rect(outline.left, outline.top, outline.right, outline.bottom)
    // Taller than wide: a round hole at the bottom of the box.
    val top = if (box.height() > box.width()) box.bottom - box.width() else box.top
    return Rect(box.left.toFloat(), top.toFloat(), box.right.toFloat(), box.bottom.toFloat())
}

private enum class IslandStage { Closed, Growing, Showing, Hiding }

/**
 * A black pill that grows out of the camera hole when the helper connects or disconnects, stays for
 * a few seconds and goes back. It is part of the session's own picture and needs no permission. The
 * shape and the motion come from the reset island in Headroom (github.com/rock3r/headroom).
 */
@Composable
internal fun HelperIsland(
    status: HelperStatus,
    /** Something else on the screen already says it, such as an update. */
    quiet: Boolean,
    /** The controls are open, so the place below the camera is taken. */
    controlsOpen: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Not the status now: the helper can be connected before the picture arrives, and that is news too.
    var before by remember { mutableStateOf<HelperStatus>(HelperStatus.NotFound) }
    var notice by remember { mutableStateOf<HelperNotice?>(null) }
    var serial by remember { mutableStateOf(0) }
    var stage by remember { mutableStateOf(IslandStage.Closed) }
    LaunchedEffect(status) {
        val news = helperNotice(before, status)
        before = status
        if (news != null && !quiet) {
            notice = news
            serial++
        }
    }
    LaunchedEffect(serial) {
        if (serial == 0) return@LaunchedEffect
        if (stage == IslandStage.Closed) {
            stage = IslandStage.Growing
            delay(GROW)
        }
        stage = IslandStage.Showing
        delay(HOLD)
        stage = IslandStage.Hiding
        delay(FADE_OUT)
        stage = IslandStage.Closed
        delay(SHRINK)
        notice = null
    }
    val shown = notice ?: return
    BoxWithConstraints(modifier.fillMaxSize()) {
        val view = LocalView.current
        val density = LocalDensity.current
        val style = MaterialTheme.typography.labelLarge
        val measurer = rememberTextMeasurer()
        val helper = stringResource(R.string.helper)
        val notices = HelperNotice.entries.map { stringResource(it.word) }
        val safeTop = WindowInsets.safeDrawing.getTop(density)
        val width = constraints.maxWidth.toFloat()
        val camera = remember(width, safeTop, serial) { view.cameraHole() }
        val shape = remember(camera, width, safeTop, density, style, helper, notices) {
            with(density) {
                // Both words fit, so the pill keeps its size when one follows the other.
                val words = notices.maxOf { measurer.measure(it, style, maxLines = 1).size.width }
                val name = measurer.measure(helper, style, maxLines = 1).size
                val inset = END_INSET.toPx() + GAP.toPx()
                val side = inset + max(words.toFloat(), ICON.toPx() + ICON_GAP.toPx() + name.width)
                islandShape(
                    camera, width, side,
                    minHeight = max(MIN_HEIGHT.toPx(), name.height + 2 * PAD.toPx()), pad = PAD.toPx(), dot = DOT.toPx(),
                    below = safeTop + HANDLE.toPx(),
                )
            }
        }
        if (controlsOpen && shape.hole != camera) return@BoxWithConstraints
        Pill(shape, shown, stage, onClick = onClick, onDismiss = { stage = IslandStage.Closed })
    }
}

@Composable
private fun Pill(shape: IslandShape, notice: HelperNotice, stage: IslandStage, onClick: () -> Unit, onDismiss: () -> Unit) {
    val motion = MaterialTheme.motionScheme
    // The first frame is the hole itself; the stage opens it a frame later.
    val grow by animateFloatAsState(if (stage == IslandStage.Closed) 0f else 1f, motion.defaultSpatialSpec(), label = "island grow")
    val content by animateFloatAsState(if (stage == IslandStage.Showing) 1f else 0f, motion.defaultEffectsSpec(), label = "island content")
    // The puppet hangs on its strings, or falls off them once there is something to see.
    val sentence = stringResource(notice.sentence)
    val open = stringResource(R.string.helper_open)
    val fall = remember(notice) { Animatable(0f) }
    LaunchedEffect(notice, stage) {
        if (notice == HelperNotice.Disconnected && stage == IslandStage.Showing) {
            fall.animateTo(1f, tween(FALL, delayMillis = FALL_AFTER, easing = LinearEasing))
        }
    }
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    Box(
        Modifier
            .offset { shape.at(grow).let { IntOffset(it.left.roundToInt(), it.top.roundToInt()) } }
            .layout { measurable, _ ->
                val bounds = shape.at(grow)
                val placeable = measurable.measure(Constraints.fixed(bounds.width.roundToInt().coerceAtLeast(0), bounds.height.roundToInt().coerceAtLeast(0)))
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }
            .clip(RoundedCornerShape(percent = 50))
            .background(Color.Black)
            .pointerInput(Unit) { detectVerticalDragGestures { _, amount -> if (amount < -2f) currentOnDismiss() } }
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = sentence
                liveRegion = LiveRegionMode.Polite
                role = Role.Button
                onClick(open) {
                    onClick()
                    true
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val density = LocalDensity.current
        val size = with(density) { DpSize(shape.full.width.toDp(), shape.full.height.toDp()) }
        val side = with(density) { (shape.hole.left - shape.full.left).toDp() }
        Row(Modifier.requiredSize(size).graphicsLayer { alpha = content }, verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.width(side).fillMaxHeight().padding(start = END_INSET),
                horizontalArrangement = Arrangement.spacedBy(ICON_GAP),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (notice == HelperNotice.Disconnected) {
                    FallenPuppet({ fall.value }, Color.White, Modifier.size(ICON))
                } else {
                    Icon(painterResource(R.drawable.ic_session), contentDescription = null, tint = Color.White, modifier = Modifier.size(ICON))
                }
                Text(stringResource(R.string.helper), style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1, softWrap = false)
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.width(side).padding(end = END_INSET), contentAlignment = Alignment.CenterEnd) {
                Text(
                    stringResource(notice.word),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = if (notice == HelperNotice.Connected) 1f else 0.75f),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

private const val CAPSULE_SHARE = 0.35f
private const val GROW = 420L
private const val HOLD = 3_200L
private const val FADE_OUT = 180L
private const val SHRINK = 420L
private const val FALL = 700
private const val FALL_AFTER = 350
private val PAD = 6.dp
private val MIN_HEIGHT = 36.dp
private val DOT = 16.dp
private val ICON = 18.dp
private val ICON_GAP = 6.dp
private val GAP = 8.dp
private val END_INSET = 16.dp

/** The session's handle is at the top edge. Without a camera hole, the island hangs below it. */
private val HANDLE = 36.dp
