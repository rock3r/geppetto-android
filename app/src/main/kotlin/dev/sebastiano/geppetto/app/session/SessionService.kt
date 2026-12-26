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
            graph.sessionKeepAlive.stop()
            return START_NOT_STICKY
        }
        val macName = intent?.getStringExtra(EXTRA_MAC_NAME) ?: getString(R.string.app_name)
        try {
            val notification = notification(this, macName, graph.sessionKeepAlive.isConnected)
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            graph.sessionKeepAlive.isRunning = true
        } catch (error: Exception) {
            // Refused (the app was not in front when it asked): the session goes on until Android cuts it.
            Log.w(TAG, "could not keep the session open in the background", error)
            stopSelf()
        }
        if (!graph.sessionKeepAlive.isWantedAfterStart()) stopSelf()
        // A restarted process has no session to keep.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        graph.sessionKeepAlive.isRunning = false
        super.onDestroy()
    }

    private companion object {
        const val TAG = "SessionService"
        const val CHANNEL_ID = "session"
        const val NOTIFICATION_ID = 1
        const val ACTION_DISCONNECT = "dev.sebastiano.geppetto.action.DISCONNECT"
        const val EXTRA_MAC_NAME = "macName"

        fun notification(context: Context, macName: String, connected: Boolean): Notification {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, context.getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW).apply {
                    description = context.getString(R.string.notification_channel_detail)
                    setShowBadge(false)
                },
            )
            // The launcher's intent brings the running task back, with the session screen on top.
            val open = Intent(context, MainActivity::class.java)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            val disconnect = Intent(context, SessionService::class.java).setAction(ACTION_DISCONNECT)
            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_session)
                .setContentTitle(if (connected) context.getString(R.string.notification_connected, macName) else context.getString(R.string.notification_connecting, macName))
                .setContentText(if (connected) context.getString(R.string.notification_connected_text) else context.getString(R.string.notification_connecting_text))
                .setOngoing(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE))
                .addAction(0, context.getString(R.string.disconnect), PendingIntent.getService(context, 1, disconnect, PendingIntent.FLAG_IMMUTABLE))
                .build()
        }
    }

    /** Starts and stops [SessionService], and passes on the notification's Disconnect. */
    class KeepAlive(private val context: Context) {
        private val _disconnects = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

        /** Whether the service runs in the foreground, so the app keeps its network in the background. */
        @Volatile
        var isRunning = false
            internal set

        /** Whether the Mac's picture has arrived. Until then the notification says "Connecting". */
        internal var isConnected = false
            private set

        /** Starts that [onStartCommand] has not seen yet. Like [isWanted], only for the main thread. */
        private var starts = 0
        private var isWanted = false

        /** The user tapped Disconnect on the notification. */
        val disconnects: SharedFlow<Unit> = _disconnects.asSharedFlow()

        /** Call while the app is in front: Android refuses a foreground service started from the background. */
        fun start(macName: String) {
            val intent = Intent(context, SessionService::class.java).putExtra(EXTRA_MAC_NAME, macName)
            isWanted = true
            try {
                context.startForegroundService(intent)
                starts++
            } catch (error: Exception) {
                Log.w(TAG, "could not start the session service", error)
            }
        }

        /** Changes the words of a notification that is showing; one that starts later reads [isConnected]. */
        fun setConnected(macName: String, connected: Boolean) {
            isConnected = connected
            if (!isRunning) return
            // Not a second start: Android may refuse that while the app is in the background.
            context.getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID, notification(context, macName, connected))
        }

        /**
         * Android stops the whole app if a foreground service ends before it showed its notification. So while a start
         * is on its way, the service ends itself once it has come ([isWantedAfterStart]).
         */
        fun stop() {
            isWanted = false
            if (starts == 0) context.stopService(Intent(context, SessionService::class.java))
        }

        /** One start has arrived. Whether the service has to stay, for the session or for a start still to come. */
        internal fun isWantedAfterStart(): Boolean {
            if (starts > 0) starts--
            return isWanted || starts > 0
        }

        internal fun requestDisconnect() {
            _disconnects.tryEmit(Unit)
        }
    }
}
