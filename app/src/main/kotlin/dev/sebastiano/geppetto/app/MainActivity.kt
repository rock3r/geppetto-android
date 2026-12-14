// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app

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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import dev.sebastiano.geppetto.app.data.SavedMac
import dev.sebastiano.geppetto.app.ui.maclist.MacDraft
import dev.sebastiano.geppetto.app.ui.maclist.MacEditorSheet
import dev.sebastiano.geppetto.app.ui.maclist.MacListScreen
import dev.sebastiano.geppetto.app.ui.maclist.SharedFilesHint
import dev.sebastiano.geppetto.app.ui.maclist.MacListViewModel
import dev.sebastiano.geppetto.app.ui.maclist.SettingsSheet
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

/** The Mac list. */
data object MacListKey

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
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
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
    var settingsOpen by rememberSaveable { mutableStateOf(false) }

    fun connect(mac: SavedMac) {
        // A second tap before the screen changes must not open a second session.
        if (backStack.lastOrNull() is SessionKey) return
        backStack.add(SessionKey(mac.id, System.nanoTime()))
    }

    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeLastOrNull() },
        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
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
                                if (cipher == null) askToSignIn() else activity.confirmWithUser("Connect to ${mac.name}", cipher) { confirmed ->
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
                    onSettings = { settingsOpen = true },
                    shared = graph.sharedFiles.collectAsStateWithLifecycle().value.takeIf { it.isNotEmpty() }?.let { uris ->
                        remember(uris) { SharedFilesHint(uris.size, if (uris.size == 1) displayName(activity, uris.single()) else null) }
                    },
                    onDiscardShared = { graph.sharedFiles.value = emptyList() },
                )
                if (settingsOpen) {
                    var pairedHelpers by remember { mutableStateOf(describeHelpers(graph)) }
                    val confirmPasswords by model.confirmPasswords.collectAsStateWithLifecycle()
                    SettingsSheet(
                        confirmPasswords = confirmPasswords,
                        canConfirm = remember { model.canConfirmPasswords() },
                        onConfirmPasswordsChange = model::setConfirmPasswords,
                        shareClipboard = graph.settings.shareClipboard.collectAsStateWithLifecycle().value,
                        onShareClipboardChange = graph.settings::setShareClipboard,
                        pairedHelpers = pairedHelpers,
                        onForgetHelper = { id ->
                            graph.helperStore.remove(id)
                            pairedHelpers = describeHelpers(graph)
                        },
                        onDismiss = { settingsOpen = false },
                    )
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
                            if (toSeal == null) connect(signedIn) else activity.confirmWithUser("Save the password for ${mac.name}", toSeal) { confirmed ->
                                // Not confirmed: connect anyway, without saving the password.
                                if (confirmed != null) model.finishSaving(mac, password, confirmed)
                                connect(signedIn)
                            }
                        },
                        onDismiss = { signIn = null },
                    )
                }
            }
            entry<SessionKey> { key ->
                val mac = graph.macStore.find(key.macId) ?: return@entry
                val externalScreen = rememberExternalScreen()
                var onExternal by rememberSaveable { mutableStateOf(false) }
                val showOnExternal = onExternal && externalScreen != null
                val phoneDisplay = rememberDisplayRequest()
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
                val session by model.session.collectAsStateWithLifecycle()
                val state by session.state.collectAsStateWithLifecycle()
                SessionScreen(
                    macName = mac.name,
                    session = session,
                    state = state,
                    shortcuts = model.shortcuts.collectAsStateWithLifecycle().value,
                    shortcutEdits = remember(mac.id) { graph.shortcutEdits.edits(mac.id) }.collectAsStateWithLifecycle().value,
                    onShortcutEditsChange = { graph.shortcutEdits.save(mac.id, it) },
                    helper = model.helper,
                    pointerMode = graph.settings.pointerMode.collectAsStateWithLifecycle().value,
                    onPointerMode = graph.settings::setPointerMode,
                    shareClipboard = graph.settings.shareClipboard.collectAsStateWithLifecycle().value,
                    sharedFiles = graph.sharedFiles.collectAsStateWithLifecycle().value,
                    onSharedFilesHandled = { graph.sharedFiles.value = emptyList() },
                    externalScreen = externalScreen,
                    showOnExternal = showOnExternal,
                    onShowOnExternal = { onExternal = it },
                    onLeave = { backStack.remove(key) },
                    onRetry = model::retry,
                    onSignInAgain = {
                        backStack.remove(key)
                        signInProblem = "The Mac did not accept that user name and password."
                        signIn = mac.id
                    },
                )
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

/** The display to ask the Mac for, from this window's size; see [displayRequestFor]. */
@Composable
private fun rememberDisplayRequest(): DisplayRequest {
    val configuration = LocalConfiguration.current
    return remember(configuration.screenWidthDp, configuration.screenHeightDp) {
        displayRequestFor(configuration.screenWidthDp, configuration.screenHeightDp, HevcRenderer::supportsSize)
    }
}

/** The helpers this phone is paired with, for the Settings sheet. */
private fun describeHelpers(graph: AppGraph): List<Pair<String, String>> =
    graph.helperStore.helpers().map { it.id to "${it.computerName} (${it.userName})" }
