// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app

import android.app.Application
import android.content.Context
import dev.sebastiano.geppetto.app.data.AppSettings
import dev.sebastiano.geppetto.app.data.CredentialVault
import dev.sebastiano.geppetto.app.data.MacDiscovery
import dev.sebastiano.geppetto.app.data.MacStore
import dev.sebastiano.geppetto.app.data.PhoneNetwork
import dev.sebastiano.geppetto.app.data.PhoneVpn
import dev.sebastiano.geppetto.app.data.Tailnet
import dev.sebastiano.geppetto.app.data.currentNetwork
import dev.sebastiano.geppetto.app.data.networks
import kotlinx.coroutines.flow.first
import dev.sebastiano.geppetto.app.data.SavedMac
import dev.sebastiano.geppetto.app.report.PrivateName
import dev.sebastiano.geppetto.app.report.Scrubber
import dev.sebastiano.geppetto.app.report.SessionLog
import dev.sebastiano.geppetto.app.report.addressKind
import dev.sebastiano.geppetto.app.report.describeNetwork
import dev.sebastiano.geppetto.app.report.logCrashes
import dev.sebastiano.geppetto.app.session.ConnectionRequest
import dev.sebastiano.geppetto.app.session.HighPerformanceRemoteSession
import dev.sebastiano.geppetto.app.session.RemoteSessionFactory
import dev.sebastiano.geppetto.app.session.SessionService
import dev.sebastiano.geppetto.app.shortcuts.ShortcutReader

/** The app's long-lived objects. Small enough that a DI framework would cost more than it saves. */
class AppGraph(val context: Context) {
    val macStore = MacStore(context)
    val vault = CredentialVault(context)
    val settings = AppSettings(context)
    val discovery = MacDiscovery(context)

    /** The Macs that Tailscale lists, for people who gave Geppetto a key. */
    val tailnet = Tailnet(vault.tailnetKey)

    /** Hides the names and addresses in logs and reports. */
    val scrubber = Scrubber(::privateNames)

    /** What happened in the last sessions, for the reports that the user can send. */
    val sessionLog = SessionLog(java.io.File(context.noBackupFilesDir, "session-log"), scrubber::scrub)
    /** The Mac that the latest session was for, and the address and user name it used, for the reports. */
    @Volatile
    var lastSession: LastSession? = null

    data class LastSession(val macId: String, val host: String, val userName: String)

    val sessionKeepAlive = SessionService.KeepAlive(context.applicationContext)
    /** Reads each Mac's keyboard shortcuts over SSH; host keys it trusted are kept here. */
    /**
     * Files another app shared with Geppetto, waiting for a session to send them to its Mac. The
     * session screen's Files sheet offers them, and clears this once the user decides.
     */
    val sharedFiles = kotlinx.coroutines.flow.MutableStateFlow<List<android.net.Uri>>(emptyList())

    /** Phones paired with Geppetto Helper on each Mac, and this phone's own key. */
    val helperStore = dev.sebastiano.geppetto.app.helper.HelperPairingStore(java.io.File(context.noBackupFilesDir, "helper-pairing.json"))
    val macRoute = dev.sebastiano.geppetto.app.helper.MacRoute(helperStore)
    val helperDiscovery = dev.sebastiano.geppetto.app.helper.HelperDiscovery(context)

    /** The helper app that comes with this app, to copy to Macs that lack it or have an older one. */
    val helperBundle = dev.sebastiano.geppetto.app.helper.HelperBundle.from(context)

    /** The user's own changes to each Mac's shortcuts. */
    val shortcutEdits = dev.sebastiano.geppetto.app.shortcuts.ShortcutEditsStore(context)
    val shortcutReader = ShortcutReader(java.io.File(context.noBackupFilesDir, "ssh_known_hosts"))
    /** Opens real sessions. Previews and tests put a factory of `UnavailableSession`s here. */
    var sessionFactory: RemoteSessionFactory = RemoteSessionFactory {
        HighPerformanceRemoteSession(
            it, keepsNetworkInBackground = { sessionKeepAlive.isRunning }, playSound = settings.playSound,
            log = openLog(it), hide = scrubber::learn,
        )
    }

    private fun openLog(request: ConnectionRequest): (String) -> Unit {
        // Before the first line: a user name just typed may not be saved.
        scrubber.learn(request.host, "address of the Mac")
        scrubber.learn(request.username, "user of the Mac")
        val number = macStore.macs.value.indexOfFirst { mac ->
            mac.port == request.port && (mac.host == request.host || request.host in mac.otherHosts)
        } + 1
        val entry = sessionLog.open(
            "Geppetto ${BuildConfig.VERSION_NAME}, session with ${if (number > 0) "Mac $number" else "a Mac"} " +
                "(${addressKind(request.host)}, port ${request.port}), " +
                "display ${request.widthPoints} × ${request.heightPoints} at ${request.scale}x",
        )
        entry.note(describeNetwork(context))
        return { text ->
            entry.note(text)
            // Lost packets mean little without the state of the Wi-Fi at that moment.
            if (text.startsWith("traffic:")) entry.note(describeNetwork(context))
        }
    }

    /** Returns once the phone uses another network than [before], and it leads somewhere. */
    suspend fun awaitOtherNetwork(before: PhoneNetwork?) {
        networks(context).first { it != before && it.leadsSomewhere }
    }

    fun network(): PhoneNetwork? = currentNetwork(context)

    fun vpn(): PhoneVpn? = PhoneVpn.of(context)

    /** The names of the user's Macs and accounts, and the label each gets in logs and reports. */
    private fun privateNames(): List<PrivateName> = buildList {
        macStore.macs.value.forEachIndexed { index, mac ->
            add(PrivateName(mac.name, "Mac ${index + 1}"))
            add(PrivateName(mac.host, "address of Mac ${index + 1}, ${addressKind(mac.host)}"))
            for (other in mac.otherHosts) add(PrivateName(other, "other address of Mac ${index + 1}, ${addressKind(other)}"))
            add(PrivateName(mac.username, "user of Mac ${index + 1}"))
        }
        tailnet.state.value.macs.forEachIndexed { index, mac ->
            for (name in mac.names + mac.hosts) add(PrivateName(name, "Mac ${index + 1} of the tailnet"))
        }
        helperStore.helpers().forEachIndexed { index, helper ->
            add(PrivateName(helper.computerName, "Mac with helper ${index + 1}"))
            add(PrivateName(helper.userName, "user of helper ${index + 1}"))
        }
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
        logCrashes(graph.sessionLog)
    }
}

val Context.graph: AppGraph get() = (applicationContext as GeppettoApplication).graph
