// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.marionette.app

import android.app.Application
import android.content.Context
import dev.sebastiano.marionette.app.data.CredentialVault
import dev.sebastiano.marionette.app.data.MacDiscovery
import dev.sebastiano.marionette.app.data.MacStore
import dev.sebastiano.marionette.app.session.HighPerformanceRemoteSession
import dev.sebastiano.marionette.app.session.RemoteSessionFactory

/** The app's long-lived objects. Small enough that a DI framework would cost more than it saves. */
class AppGraph(context: Context) {
    val macStore = MacStore(context)
    val vault = CredentialVault(context)
    val discovery = MacDiscovery(context)
    /** Opens real sessions. Previews and tests put a factory of `UnavailableSession`s here. */
    var sessionFactory: RemoteSessionFactory = RemoteSessionFactory { HighPerformanceRemoteSession(it) }

    /**
     * A password the user just typed but did not ask to remember. It is handed to the session screen
     * once and then dropped; it is never written anywhere.
     */
    private var pending: Pair<String, String>? = null

    fun holdPassword(macId: String, password: String) {
        pending = macId to password
    }

    fun takePassword(macId: String): String? {
        val held = pending?.takeIf { it.first == macId }?.second
        if (held != null) pending = null
        return held ?: vault.password(macId)
    }
}

class MarionetteApplication : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
    }
}

val Context.graph: AppGraph get() = (applicationContext as MarionetteApplication).graph
