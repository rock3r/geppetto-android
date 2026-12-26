// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.report

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigation3.ui.NavDisplay
import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.report.ProblemReport
import dev.sebastiano.geppetto.app.report.ReportPart
import dev.sebastiano.geppetto.app.ui.stage.StageIcons
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** From this width, the explanation and the buttons stay beside the report's contents. */
private val TWO_PANES = 840.dp
private const val OVERVIEW = "overview"

/**
 * Shows what a problem report holds, and sends it where the user says. [report] is `null` while it is made.
 *
 * The contents start folded to one summary. Unfolded, each part grows out of its row when opened. In a
 * wide window that happens in a pane of its own, and the buttons stay in view beside it.
 */
@Composable
fun ReportScreen(report: ProblemReport?, onBack: () -> Unit) {
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var unfolded by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val actions = Actions(
        enabled = report != null,
        send = { byEmail ->
            if (report != null) scope.launch { send(context, report, byEmail)?.let { snackbar.showSnackbar(it) } }
        },
    )
    val contents = Contents(report, unfolded, onUnfold = { unfolded = it }, onOpen = { opened = it.fileName })
    val part = report?.parts?.firstOrNull { it.fileName == opened }
    BoxWithConstraints {
        if (maxWidth >= TWO_PANES) {
            TwoPanes(contents, part, actions, snackbar, onClosePart = { opened = null }, onBack)
        } else {
            PartNavigation(
                contents, part, onClosePart = { opened = null },
                overview = { OnePane(contents, actions, snackbar, onBack) },
                detail = { PartScreen(it, onBack = { opened = null }) },
            )
        }
    }
}

/** What the buttons do. They wait until the report is ready. */
private class Actions(val enabled: Boolean, val send: (byEmail: Boolean) -> Unit)

/** The report's contents, and how they show. */
private class Contents(
    val report: ProblemReport?,
    val unfolded: Boolean,
    val onUnfold: (Boolean) -> Unit,
    val onOpen: (ReportPart) -> Unit,
)

/**
 * Moves between the overview and the open part. The part shares its bounds and its title with its row, so
 * everything else only fades. A back gesture drives the same transition. With animations off, they swap.
 */
@Composable
private fun PartNavigation(
    contents: Contents,
    part: ReportPart?,
    onClosePart: () -> Unit,
    overview: @Composable SharedTransitionScope.() -> Unit,
    detail: @Composable SharedTransitionScope.(ReportPart) -> Unit,
) {
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    SharedTransitionLayout {
        NavDisplay(
            backStack = listOfNotNull(OVERVIEW, part?.fileName),
            onBack = onClosePart,
            transitionSpec = { fadeIn(effects) togetherWith fadeOut(effects) },
            popTransitionSpec = { fadeIn(effects) togetherWith fadeOut(effects) },
            predictivePopTransitionSpec = { fadeIn(effects) togetherWith fadeOut(effects) },
        ) { key ->
            NavEntry(key) {
                if (key == OVERVIEW) overview() else contents.report?.parts?.firstOrNull { it.fileName == key }?.let { detail(it) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SharedTransitionScope.OnePane(contents: Contents, actions: Actions, snackbar: SnackbarHostState, onBack: () -> Unit) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.report_problem)) }, navigationIcon = { BackButton(onBack) }, scrollBehavior = scroll, windowInsets = barInsets(),
            )
        },
        bottomBar = {
            // Not the cards' grey: a row that scrolls behind the bar has to end visibly.
            Surface(color = MaterialTheme.colorScheme.surface) {
                Box(
                    Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
                    contentAlignment = Alignment.Center,
                ) {
                    SendButtons(actions, Modifier.widthIn(max = 640.dp).padding(horizontal = 16.dp, vertical = 12.dp))
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 16.dp).padding(top = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                Explanation(Modifier.padding(horizontal = 4.dp))
                ContentsCard(contents)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TwoPanes(contents: Contents, part: ReportPart?, actions: Actions, snackbar: SnackbarHostState, onClosePart: () -> Unit, onBack: () -> Unit) {
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.report_problem)) }, navigationIcon = { BackButton(onBack) }, windowInsets = barInsets()) },
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        Row(
            Modifier.fillMaxSize().padding(padding).padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(Modifier.weight(2f).widthIn(max = 400.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Explanation(Modifier.weight(1f).verticalScroll(rememberScrollState()))
                SendButtons(actions)
            }
            Box(Modifier.weight(3f).fillMaxHeight()) {
                PartNavigation(
                    contents, part, onClosePart,
                    overview = { Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { ContentsCard(contents) } },
                    detail = { PartPane(it, onClosePart) },
                )
            }
        }
    }
}

@Composable
private fun Explanation(modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.report_text),
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            stringResource(R.string.report_privacy),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Side by side when both fit, and otherwise one above the other, each as wide as the row. */
@Composable
private fun SendButtons(actions: Actions, modifier: Modifier = Modifier) {
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // The longer label gets more of the row.
        Button(onClick = { actions.send(true) }, enabled = actions.enabled, modifier = Modifier.weight(1.4f).heightIn(min = 56.dp)) { ButtonLabel(StageIcons.Mail, stringResource(R.string.report_email)) }
        FilledTonalButton(onClick = { actions.send(false) }, enabled = actions.enabled, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { ButtonLabel(StageIcons.Share, stringResource(R.string.report_share)) }
    }
}

@Composable
private fun ButtonLabel(icon: ImageVector, text: String) {
    Icon(icon, contentDescription = null, Modifier.size(20.dp))
    Spacer(Modifier.size(ButtonDefaults.IconSpacing))
    Text(text, style = MaterialTheme.typography.titleMedium)
}

/** One line that says what the report holds. A tap unfolds the list of its parts. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SharedTransitionScope.ContentsCard(contents: Contents) {
    val report = contents.report
    if (report == null) {
        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(56.dp)) }
        return
    }
    val motion = MaterialTheme.motionScheme
    val bottom by animateDpAsState(if (contents.unfolded) INNER_CORNER else OUTER_CORNER, motion.fastEffectsSpec(), label = "corner")
    val turn by animateFloatAsState(if (contents.unfolded) 180f else 0f, motion.fastSpatialSpec(), label = "arrow")
    val clickLabel = if (contents.unfolded) stringResource(R.string.report_hide_parts) else stringResource(R.string.report_show_parts)
    val state = if (contents.unfolded) stringResource(R.string.state_expanded) else stringResource(R.string.state_collapsed)
    Column {
        Surface(shape = rowShape(OUTER_CORNER, bottom), color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(
                Modifier.fillMaxWidth()
                    .clickable(role = Role.Button, onClickLabel = clickLabel) { contents.onUnfold(!contents.unfolded) }
                    .semantics { stateDescription = state }
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.report_contents), style = MaterialTheme.typography.titleMedium)
                    Text(report.contents.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(StageIcons.Unfold, contentDescription = null, Modifier.graphicsLayer { rotationZ = turn })
            }
        }
        AnimatedVisibility(
            visible = contents.unfolded,
            enter = expandVertically(motion.defaultSpatialSpec()) + fadeIn(motion.defaultEffectsSpec()),
            exit = shrinkVertically(motion.fastEffectsSpec()) + fadeOut(motion.fastEffectsSpec()),
        ) {
            Column(Modifier.padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                report.parts.forEachIndexed { index, part ->
                    PartRow(part, rowShape(INNER_CORNER, if (index == report.parts.lastIndex) OUTER_CORNER else INNER_CORNER)) { contents.onOpen(part) }
                }
            }
        }
    }
}

private val OUTER_CORNER = 24.dp
private val INNER_CORNER = 6.dp

private fun rowShape(top: Dp, bottom: Dp) = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)

/** Material's calmer springs. The theme's own ones bounce, which squeezes the words in a row as it lands. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val calm = MotionScheme.standard()

/**
 * Joins a part's row and its text: one grows out of the other, clipped to [shape] on the way. The row
 * ([isRow]) stretches and stays opaque below, and the text fades in or out above it. If both faded, the
 * list would show through them half way.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SharedTransitionScope.sharedContainer(part: ReportPart, shape: Shape, isRow: Boolean): Modifier {
    val spatial = calm.defaultSpatialSpec<Rect>()
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    return Modifier.sharedBounds(
        rememberSharedContentState("container ${part.fileName}"),
        animatedVisibilityScope = LocalNavAnimatedContentScope.current,
        enter = if (isRow) EnterTransition.None else fadeIn(effects),
        exit = if (isRow) ExitTransition.None else fadeOut(effects),
        boundsTransform = BoundsTransform { _, _ -> spatial },
        // The text is scaled by its width only, so a long log does not lay itself out again on every frame.
        resizeMode = if (isRow) SharedTransitionScope.ResizeMode.RemeasureToBounds
        else SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.FillWidth, Alignment.TopCenter),
        zIndexInOverlay = if (isRow) 0f else 1f,
        clipInOverlayDuringTransition = OverlayClip(shape),
    )
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SharedTransitionScope.sharedTitle(part: ReportPart): Modifier {
    val spatial = calm.defaultSpatialSpec<Rect>()
    return Modifier.sharedBounds(
        rememberSharedContentState("title ${part.fileName}"),
        animatedVisibilityScope = LocalNavAnimatedContentScope.current,
        boundsTransform = BoundsTransform { _, _ -> spatial },
        zIndexInOverlay = 2f,
    )
}

@Composable
private fun SharedTransitionScope.PartRow(part: ReportPart, shape: Shape, onClick: () -> Unit) {
    Surface(sharedContainer(part, shape, isRow = true).fillMaxWidth(), shape = shape, color = MaterialTheme.colorScheme.surfaceContainer) {
        // The box keeps the words at the top while the row stretches.
        Box(Modifier.clickable(role = Role.Button, onClick = onClick)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(part.title, sharedTitle(part), style = MaterialTheme.typography.titleMedium)
                    Text(part.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
            }
        }
    }
}

/** One part, as it is in the zip, on a screen of its own. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SharedTransitionScope.PartScreen(part: ReportPart, onBack: () -> Unit) {
    // Not a Scaffold: it places its bar later than itself, and the title would run ahead of the card.
    Surface(sharedContainer(part, RoundedCornerShape(OUTER_CORNER), isRow = false).fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column {
            TopAppBar(title = { Text(part.title, sharedTitle(part)) }, navigationIcon = { BackButton(onBack) }, windowInsets = barInsets())
            PartText(part, Modifier.weight(1f).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)))
        }
    }
}

/** One part in the pane beside the buttons. */
@Composable
private fun SharedTransitionScope.PartPane(part: ReportPart, onBack: () -> Unit) {
    val shape = RoundedCornerShape(OUTER_CORNER)
    Surface(sharedContainer(part, shape, isRow = false).fillMaxSize(), shape = shape, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column {
            Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                BackButton(onBack)
                Text(part.title, sharedTitle(part).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            }
            PartText(part, Modifier.weight(1f))
        }
    }
}

@Composable
private fun PartText(part: ReportPart, modifier: Modifier = Modifier) {
    val lines = remember(part) { part.text.lines() }
    SelectionContainer(modifier) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(lines) { Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
        }
    }
}

@Composable
private fun barInsets() = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)

@Composable
private fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back)) }
}

/** Hands the zip to an app the user picks. Returns a message for the user when that did not work. */
private suspend fun send(context: Context, report: ProblemReport, byEmail: Boolean): String? {
    val uri = try {
        val zip = withContext(Dispatchers.IO) { report.writeZip(File(context.cacheDir, "reports")) }
        FileProvider.getUriForFile(context, "${context.packageName}.clipboard", zip)
    } catch (error: java.io.IOException) {
        return context.getString(R.string.report_not_saved, error.message)
    }
    val intent = Intent(Intent.ACTION_SEND)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_SUBJECT, ProblemReport.EMAIL_SUBJECT)
        .putExtra(Intent.EXTRA_TEXT, report.emailText.text(context))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    intent.clipData = ClipData.newRawUri(null, uri)
    if (byEmail) {
        // No type here: Android would look for it in the email apps' filter for mailto: links, which has none.
        intent.putExtra(Intent.EXTRA_EMAIL, arrayOf(ProblemReport.EMAIL))
        // Only email apps, but with an attachment, which a mailto: link alone cannot carry.
        intent.selector = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
    } else {
        intent.type = "application/zip"
    }
    return try {
        context.startActivity(if (byEmail) intent else Intent.createChooser(intent, context.getString(R.string.report_share_title)))
        null
    } catch (_: ActivityNotFoundException) {
        context.getString(R.string.report_no_email_app, ProblemReport.EMAIL)
    }
}
