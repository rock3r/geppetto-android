// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app

import android.app.Application
import android.content.Context
import dev.sebastiano.geppetto.app.data.AppSettings
import dev.sebastiano.geppetto.app.data.CredentialVault
import dev.sebastiano.geppetto.app.data.MacDiscovery
import dev.sebastiano.geppetto.app.data.MacStore
import dev.sebastiano.geppetto.app.data.SavedMac
import dev.sebastiano.geppetto.app.session.HighPerformanceRemoteSession
import dev.sebastiano.geppetto.app.session.RemoteSessionFactory
import dev.sebastiano.geppetto.app.session.SessionService
import dev.sebastiano.geppetto.app.shortcuts.ShortcutReader

/** The app's long-lived objects. Small enough that a DI framework would cost more than it saves. */
class AppGraph(context: Context) {
    val macStore = MacStore(context)
    val vault = CredentialVault(context)
    val settings = AppSettings(context)
    val discovery = MacDiscovery(context)
    val sessionKeepAlive = SessionService.KeepAlive(context.applicationContext)
    /** Reads each Mac's keyboard shortcuts over SSH; host keys it trusted are kept here. */
    /**
     * Files another app shared with Geppetto, waiting for a session to send them to its Mac. The
     * session screen's Files sheet offers them, and clears this once the user decides.
     */
    val sharedFiles = kotlinx.coroutines.flow.MutableStateFlow<List<android.net.Uri>>(emptyList())

    /** Phones paired with Geppetto Helper on each Mac, and this phone's own key. */
    val helperStore = dev.sebastiano.geppetto.app.helper.HelperPairingStore(java.io.File(context.noBackupFilesDir, "helper-pairing.json"))
    val helperDiscovery = dev.sebastiano.geppetto.app.helper.HelperDiscovery(context)

    /** The helper app that comes with this app, to copy to Macs that lack it or have an older one. */
    val helperBundle = dev.sebastiano.geppetto.app.helper.HelperBundle.from(context)

    /** The user's own changes to each Mac's shortcuts. */
    val shortcutEdits = dev.sebastiano.geppetto.app.shortcuts.ShortcutEditsStore(context)
    val shortcutReader = ShortcutReader(java.io.File(context.noBackupFilesDir, "ssh_known_hosts"))
    /** Opens real sessions. Previews and tests put a factory of `UnavailableSession`s here. */
    var sessionFactory: RemoteSessionFactory = RemoteSessionFactory {
        HighPerformanceRemoteSession(it, keepsNetworkInBackground = { sessionKeepAlive.isRunning }, playSound = settings.playSound)
    }

    /** Turns the check before a saved password is used on or off. Saved passwords were sealed for the old choice, so they are forgotten. */
    fun setConfirmPasswords(on: Boolean) {
        if (on == settings.confirmPasswords.value) return
        settings.setConfirmPasswords(on)
        vault.forgetAll()
    }

    /**
     * A password the user just typed but did not ask to remember. It is handed to the session screen
     * once and then dropped; it is never written anywhere.
     */
    @Volatile
    private var pending: Pair<String, String>? = null

    fun holdPassword(macId: String, password: String) {
        pending = macId to password
    }

    fun takePassword(mac: SavedMac): String? {
        val held = pending?.takeIf { it.first == mac.id }?.second
        pending = null
        return held ?: vault.password(mac)
    }
}

class GeppettoApplication : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
    }
}

val Context.graph: AppGraph get() = (applicationContext as GeppettoApplication).graph
