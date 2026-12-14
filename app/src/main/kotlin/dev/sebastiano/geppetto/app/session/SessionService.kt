// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.session

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import dev.sebastiano.geppetto.app.MainActivity
import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.graph
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Keeps a session's connection open while Geppetto is in the background.
 *
 * Android cuts the network of an app that leaves the screen a few seconds after it goes (the
 * `APP_BACKGROUND` block). A session then dies, and the Mac sees the viewer vanish. A foreground
 * service lifts the block for as long as it runs, and its notification tells the user the
 * connection is still open, with a way to end it.
 */
class SessionService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISCONNECT) {
            graph.sessionKeepAlive.requestDisconnect()
            stopSelf()
            return START_NOT_STICKY
        }
        val macName = intent?.getStringExtra(EXTRA_MAC_NAME) ?: getString(R.string.app_name)
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(macName), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            graph.sessionKeepAlive.isRunning = true
        } catch (error: Exception) {
            // Refused (the app was not in front when it asked): the session goes on until Android cuts it.
            Log.w(TAG, "could not keep the session open in the background", error)
            stopSelf()
        }
        // A restarted process has no session to keep.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        graph.sessionKeepAlive.isRunning = false
        super.onDestroy()
    }

    private fun notification(macName: String): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Open sessions", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while Geppetto keeps a connection to a Mac open."
                setShowBadge(false)
            },
        )
        // The launcher's intent brings the running task back, with the session screen on top.
        val open = Intent(this, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val disconnect = Intent(this, SessionService::class.java).setAction(ACTION_DISCONNECT)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_session)
            .setContentTitle("Connected to $macName")
            .setContentText("The session stays open for 3 minutes while you use other apps.")
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE))
            .addAction(0, "Disconnect", PendingIntent.getService(this, 1, disconnect, PendingIntent.FLAG_IMMUTABLE))
            .build()
    }

    private companion object {
        const val TAG = "SessionService"
        const val CHANNEL_ID = "session"
        const val NOTIFICATION_ID = 1
        const val ACTION_DISCONNECT = "dev.sebastiano.geppetto.action.DISCONNECT"
        const val EXTRA_MAC_NAME = "macName"
    }

    /** Starts and stops [SessionService], and passes on the notification's Disconnect. */
    class KeepAlive(private val context: Context) {
        private val _disconnects = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

        /** Whether the service runs in the foreground, so the app keeps its network in the background. */
        @Volatile
        var isRunning = false
            internal set

        /** The user tapped Disconnect on the notification. */
        val disconnects: SharedFlow<Unit> = _disconnects.asSharedFlow()

        /** Call while the app is in front: Android refuses a foreground service started from the background. */
        fun start(macName: String) {
            val intent = Intent(context, SessionService::class.java).putExtra(EXTRA_MAC_NAME, macName)
            try {
                context.startForegroundService(intent)
            } catch (error: Exception) {
                Log.w(TAG, "could not start the session service", error)
            }
        }

        fun stop() {
            context.stopService(Intent(context, SessionService::class.java))
        }

        internal fun requestDisconnect() {
            _disconnects.tryEmit(Unit)
        }
    }
}
