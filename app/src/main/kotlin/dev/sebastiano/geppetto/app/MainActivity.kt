// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app

import dev.sebastiano.geppetto.app.ui.UiText
import dev.sebastiano.geppetto.app.ui.session.DisplaySize
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.ContentTransform
import dev.sebastiano.geppetto.app.data.unstableQuery
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.IntentCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import dev.sebastiano.geppetto.app.data.MacCode
import dev.sebastiano.geppetto.app.data.SavedMac
import dev.sebastiano.geppetto.app.ui.maclist.AddingDialog
import dev.sebastiano.geppetto.app.ui.scan.ScanScreen
import dev.sebastiano.geppetto.app.ui.scan.canScan
import dev.sebastiano.geppetto.app.ui.maclist.MacDraft
import dev.sebastiano.geppetto.app.ui.maclist.MacEditorSheet
import dev.sebastiano.geppetto.app.ui.maclist.MacListScreen
import dev.sebastiano.geppetto.app.ui.maclist.SharedFilesHint
import dev.sebastiano.geppetto.app.ui.maclist.MacListViewModel
import dev.sebastiano.geppetto.app.ui.settings.SettingsScreen
import dev.sebastiano.geppetto.app.ui.maclist.SignInSheet
import dev.sebastiano.geppetto.app.ui.maclist.confirmWithUser
import dev.sebastiano.geppetto.app.ui.maclist.rememberDraftHolder
import dev.sebastiano.geppetto.app.ui.session.DisplayRequest
import dev.sebastiano.geppetto.app.video.HevcRenderer
import dev.sebastiano.geppetto.app.ui.session.displayRequestFor
import dev.sebastiano.geppetto.app.ui.session.externalDisplayRequest
import dev.sebastiano.geppetto.app.ui.session.rememberExternalScreen
import dev.sebastiano.geppetto.app.ui.session.SessionScreen
import dev.sebastiano.geppetto.app.ui.session.SessionViewModel
import dev.sebastiano.geppetto.app.ui.theme.GeppettoTheme
import dev.sebastiano.geppetto.app.ui.about.LicencesScreen
import dev.sebastiano.geppetto.app.ui.report.ReportScreen
import dev.sebastiano.geppetto.app.report.ProblemReport
import dev.sebastiano.geppetto.app.report.ReportCollector
import androidx.compose.runtime.produceState

/** The Mac list. */
data object MacListKey

/** The app's settings. */
data object SettingsKey

/** The open-source licences. */
data object LicencesKey

/** What a problem report holds, and ways to send it. */
data object ReportKey

/** The camera, for the code that Geppetto Helper shows. */
data object ScanKey

/** One session. [attempt] makes a fresh back-stack entry, and so a fresh session, per connection. */
data class SessionKey(val macId: String, val attempt: Long)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) takeShared(intent)
        setContent { GeppettoTheme { App() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeShared(intent)
    }

    /** Files shared from another app wait for a session; its Files sheet offers to send them. */
    private fun takeShared(intent: Intent?) {
        val uris = when (intent?.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return
        }
        if (uris.isEmpty()) return
        // The Mac list shows a card for them until they are sent or dropped.
        graph.sharedFiles.value = uris
    }
}

/** The name another app gave a shared file, if it says. */
private fun displayName(context: android.content.Context, uri: Uri): String? = try {
    context.contentResolver.unstableQuery(uri, arrayOf(OpenableColumns.DISPLAY_NAME)) { it.getString(0) }
} catch (_: Exception) {
    null
}

@Composable
private fun App() {
    val graph = LocalContext.current.graph
    val activity = LocalActivity.current ?: return
    val backStack = remember { mutableStateListOf<Any>(MacListKey) }
    // Which Mac's sign-in sheet is open, and why the last attempt failed.
    var signIn by rememberSaveable { mutableStateOf<String?>(null) }
    var signInProblem by rememberSaveable { mutableStateOf<String?>(null) }

    var scanned by remember { mutableStateOf<MacCode?>(null) }

    fun connect(mac: SavedMac) {
        // A second tap before the screen changes must not open a second session.
        if (backStack.lastOrNull() is SessionKey) return
        backStack.add(SessionKey(mac.id, System.nanoTime()))
    }

    /** Opens a screen, once: a second tap before it shows must not add it again. */
    fun open(key: Any) {
        if (key !in backStack) backStack.add(key)
    }

    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeLastOrNull() },
        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
        transitionSpec = { forwardAndBack(forward = true, spatial, effects) },
        popTransitionSpec = { forwardAndBack(forward = false, spatial, effects) },
        predictivePopTransitionSpec = { forwardAndBack(forward = false, spatial, effects) },
        entryProvider = entryProvider {
            entry<MacListKey> {
                val model = viewModel { MacListViewModel(graph) }
                val state by model.state.collectAsStateWithLifecycle()
                val editing = rememberDraftHolder()
                MacListScreen(
                    state = state,
                    onConnect = { mac ->
                        fun askToSignIn() {
                            signInProblem = null
                            signIn = mac.id
                        }
                        when {
                            mac.username.isBlank() || !model.hasPassword(mac) -> askToSignIn()
                            !model.needsConfirmation(mac) -> connect(mac)
                            else -> {
                                val cipher = model.cipherToOpen(mac)
                                if (cipher == null) askToSignIn() else activity.confirmWithUser(activity.getString(R.string.confirm_connect, mac.name), cipher) { confirmed ->
                                    if (confirmed != null && model.openPassword(mac, confirmed)) connect(mac)
                                    else if (confirmed != null) askToSignIn()
                                }
                            }
                        }
                    },
                    onAdd = { editing.value = MacDraft() },
                    onEdit = { editing.value = MacDraft.of(it) },
                    onRemove = model::remove,
                    onPickFound = { found -> model.pick(found) { editing.value = it } },
                    onPickTailnet = { editing.value = MacDraft.of(it) },
                    onSettings = { open(SettingsKey) },
                    shared = graph.sharedFiles.collectAsStateWithLifecycle().value.takeIf { it.isNotEmpty() }?.let { uris ->
                        remember(uris) { SharedFilesHint(uris.size, if (uris.size == 1) displayName(activity, uris.single()) else null) }
                    },
                    onDiscardShared = { graph.sharedFiles.value = emptyList() },
                )
                model.adding.collectAsStateWithLifecycle().value?.let { AddingDialog(it, onDismiss = model::stopAdding) }
                // Read here: this model pairs, and lives longer than the scanner.
                LaunchedEffect(scanned) {
                    scanned?.let(model::addScanned)
                    scanned = null
                }
                editing.value?.let { draft ->
                    MacEditorSheet(
                        draft = draft,
                        onChange = { editing.value = it },
                        onSave = {
                            model.save(draft.toSavedMac())
                            editing.value = null
                        },
                        onDismiss = { editing.value = null },
                        onScan = if (remember { canScan(activity) }) {
                            {
                                editing.value = null
                                open(ScanKey)
                            }
                        } else {
                            null
                        },
                    )
                }
                signIn?.let { id -> graph.macStore.find(id) }?.let { mac ->
                    SignInSheet(
                        macName = mac.name,
                        initialUsername = mac.username,
                        problem = signInProblem,
                        onSignIn = { username, password, remember ->
                            val signedIn = mac.copy(username = username)
                            val toSeal = model.prepareSignIn(mac, username, password, remember)
                            signIn = null
                            if (toSeal == null) connect(signedIn) else activity.confirmWithUser(activity.getString(R.string.confirm_save, mac.name), toSeal) { confirmed ->
                                // Not confirmed: connect anyway, without saving the password.
                                if (confirmed != null) model.finishSaving(mac, password, confirmed)
                                connect(signedIn)
                            }
                        },
                        onDismiss = { signIn = null },
                    )
                }
            }
            entry<ScanKey> {
                ScanScreen(
                    onRead = { text ->
                        val code = MacCode.parse(text)
                        if (code != null) {
                            scanned = code
                            backStack.remove(ScanKey)
                        }
                        if (code == null) UiText(R.string.scan_other_code) else null
                    },
                    onBack = { backStack.remove(ScanKey) },
                )
            }
            entry<SettingsKey> {
                var pairedHelpers by remember { mutableStateOf(describeHelpers(graph)) }
                SettingsScreen(
                    confirmPasswords = graph.settings.confirmPasswords.collectAsStateWithLifecycle().value,
                    canConfirm = remember { graph.settings.canConfirm() },
                    onConfirmPasswordsChange = graph::setConfirmPasswords,
                    shareClipboard = graph.settings.shareClipboard.collectAsStateWithLifecycle().value,
                    onShareClipboardChange = graph.settings::setShareClipboard,
                    playSound = graph.settings.playSound.collectAsStateWithLifecycle().value,
                    onPlaySoundChange = graph.settings::setPlaySound,
                    autocorrect = graph.settings.autocorrect.collectAsStateWithLifecycle().value,
                    onAutocorrectChange = graph.settings::setAutocorrect,
                    displaySize = graph.settings.displaySize.collectAsStateWithLifecycle().value,
                    onDisplaySizeChange = graph.settings::setDisplaySize,
                    pairedHelpers = pairedHelpers,
                    onForgetHelper = { id ->
                        graph.helperStore.remove(id)
                        pairedHelpers = describeHelpers(graph)
                    },
                    tailnet = graph.tailnet.state.collectAsStateWithLifecycle().value,
                    onTailnetKey = graph.tailnet::connect,
                    onForgetTailnet = graph.tailnet::forget,
                    onOpenLicences = { open(LicencesKey) },
                    onReport = { open(ReportKey) },
                    onBack = { backStack.remove(SettingsKey) },
                )
            }
            entry<ReportKey> {
                val report by produceState<ProblemReport?>(null) { value = ReportCollector(activity.applicationContext, graph).collect() }
                ReportScreen(report, onBack = { backStack.remove(ReportKey) })
            }
            entry<LicencesKey> { LicencesScreen(onBack = { backStack.remove(LicencesKey) }) }
            entry<SessionKey> { key ->
                val mac = graph.macStore.find(key.macId) ?: return@entry
                val externalScreen = rememberExternalScreen()
                var onExternal by rememberSaveable { mutableStateOf(false) }
                val showOnExternal = onExternal && externalScreen != null
                val phoneDisplay = rememberDisplayRequest(graph.settings.displaySize.collectAsStateWithLifecycle().value)
                // On an external screen the Mac's display takes that screen's size instead of the phone's.
                val display = if (showOnExternal) {
                    remember(externalScreen) { externalDisplayRequest(externalScreen!!, HevcRenderer::supportsSize) }
                } else {
                    phoneDisplay
                }
                val model = viewModel { SessionViewModel(graph, mac, display) }
                // A rotation or resize keeps the session and asks the Mac for a display of the new shape.
                LaunchedEffect(display) { model.displayChanged(display) }
                AskToShowSessionNotification(onAllowed = model::notificationsAllowed)
                LifecycleStartEffect(model) {
                    model.setVisible(true)
                    onStopOrDispose { model.setVisible(false) }
                }
                val session by model.session.collectAsStateWithLifecycle()
                val state by session.state.collectAsStateWithLifecycle()
                // The session is always dark: the Mac's picture is the bright thing on the screen.
                GeppettoTheme(darkTheme = true) {
                    SessionScreen(
                        macName = mac.name,
                        session = session,
                        state = state,
                        shortcuts = model.shortcuts.collectAsStateWithLifecycle().value,
                        shortcutEdits = remember(mac.id) { graph.shortcutEdits.edits(mac.id) }.collectAsStateWithLifecycle().value,
                        onShortcutEditsChange = { graph.shortcutEdits.save(mac.id, it) },
                        helper = model.helper,
                        helperSetup = model.helperSetup,
                        autocorrect = graph.settings.autocorrect.collectAsStateWithLifecycle().value,
                        pointerMode = graph.settings.pointerMode.collectAsStateWithLifecycle().value,
                        onPointerMode = graph.settings::setPointerMode,
                        shareClipboard = graph.settings.shareClipboard.collectAsStateWithLifecycle().value,
                        sharedFiles = graph.sharedFiles.collectAsStateWithLifecycle().value,
                        onSharedFilesHandled = { graph.sharedFiles.value = emptyList() },
                        externalScreen = externalScreen,
                        showOnExternal = showOnExternal,
                        onShowOnExternal = { onExternal = it },
                        onLeave = { backStack.remove(key) },
                        onReport = { open(ReportKey) },
                        onRetry = model::retry,
                        reconnecting = model.reconnecting.collectAsStateWithLifecycle().value,
                        onSignInAgain = {
                            backStack.remove(key)
                            signInProblem = activity.getString(R.string.sign_in_refused)
                            signIn = mac.id
                        },
                    )
                }
            }
        },
    )
}

/**
 * Asks once per session screen to show notifications, so the notification that keeps the session
 * open in the background (and can end it) is visible. Without it the session still stays open.
 */
@Composable
private fun AskToShowSessionNotification(onAllowed: () -> Unit) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) onAllowed()
    }
    LaunchedEffect(Unit) {
        val granted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!granted) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

/** The display to ask the Mac for, from the setting and this window's size; see [displayRequestFor]. */
@Composable
private fun rememberDisplayRequest(setting: DisplaySize): DisplayRequest {
    // The window's own size, which in split screen or a desktop window is not the screen's.
    val size = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current.density
    val configuration = LocalConfiguration.current
    // Before the first layout the size can still be zero.
    val widthDp = if (size.width > 0) (size.width / density).roundToInt() else configuration.screenWidthDp
    val heightDp = if (size.height > 0) (size.height / density).roundToInt() else configuration.screenHeightDp
    return remember(setting, widthDp, heightDp) { displayRequestFor(setting, widthDp, heightDp, HevcRenderer::supportsSize) }
}

/** The helpers this phone is paired with, for the Settings sheet. */
private fun describeHelpers(graph: AppGraph): List<Pair<String, String>> =
    graph.helperStore.helpers().map { it.id to "${it.computerName} (${it.userName})" }

/**
 * The move between the Mac list and a session: a parent and its child, so the child comes in a
 * little from the side it lies on, and goes back the same way. It happens a few times a day, so it
 * uses the theme's default motion. With animations off, the screens simply swap.
 */
private fun forwardAndBack(forward: Boolean, spatial: FiniteAnimationSpec<IntOffset>, effects: FiniteAnimationSpec<Float>): ContentTransform {
    val sign = if (forward) 1 else -1
    return (slideInHorizontally(spatial) { sign * it / 10 } + fadeIn(effects)) togetherWith
        (slideOutHorizontally(spatial) { -sign * it / 10 } + fadeOut(effects))
}
