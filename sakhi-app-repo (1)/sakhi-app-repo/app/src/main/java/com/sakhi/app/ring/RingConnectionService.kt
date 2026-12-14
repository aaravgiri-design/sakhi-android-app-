package com.sakhi.app.ring

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Foreground service that keeps the process alive while the app holds a real ring
 * connection.
 *
 * Without it Android is free to freeze or kill the cached process once the user leaves
 * the app, and a ring press would then be received by nobody. The notification it posts
 * is silent, ongoing and says what state the connection is in; it never claims that an
 * alert is guaranteed to be delivered.
 *
 * The service owns no Bluetooth logic of its own: [RingRuntime] owns the adapter, so the
 * same SOS pipeline runs whether or not the UI is alive.
 */
class RingConnectionService : Service() {

    private var foreground = false

    private val manager by lazy { NotificationManagerCompat.from(this) }

    private val statusListener: (RingAdapterStatus) -> Unit = { status ->
        if (foreground) publish(status)
    }

    override fun onCreate() {
        super.onCreate()
        if (!RingRuntime.isReady) {
            stopSelfSafely()
            return
        }
        RingRuntime.addStatusListener(statusListener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISCONNECT) {
            // Started from the notification action: the user wants the radio to stop.
            if (RingRuntime.isReady) RingRuntime.disconnect()
            stopSelfSafely()
            return START_NOT_STICKY
        }
        if (!RingRuntime.isReady || RingRuntime.isDemoActive) {
            stopSelfSafely()
            return START_NOT_STICKY
        }
        if (!startInForeground()) {
            stopSelfSafely()
            return START_NOT_STICKY
        }
        // Covers a sticky restart after the process was recreated: reattach to the ring.
        RingRuntime.ensureConnected()
        publish(RingRuntime.currentStatus())
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        if (RingRuntime.isReady) RingRuntime.removeStatusListener(statusListener)
        foreground = false
        super.onDestroy()
    }

    private fun startInForeground(): Boolean {
        val notification = RingRuntime.notifications.buildRingServiceNotification(
            RingRuntime.currentStatus(),
        )
        // connectedDevice is required from Android 14; below Q the type is ignored.
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else {
            0
        }
        return try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
            foreground = true
            true
        } catch (security: SecurityException) {
            // Missing POST_NOTIFICATIONS or a revoked Bluetooth grant: run without the
            // foreground promotion rather than crashing.
            false
        } catch (invalid: IllegalArgumentException) {
            false
        }
    }

    private fun publish(status: RingAdapterStatus) {
        if (!foreground || !RingRuntime.isReady) return
        val notification = RingRuntime.notifications.buildRingServiceNotification(status)
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (security: SecurityException) {
            // Notification permission revoked while running; the service keeps working.
        }
    }

    private fun stopSelfSafely() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        foreground = false
        stopSelf()
    }

    companion object {
        const val ACTION_DISCONNECT = "com.sakhi.app.action.DISCONNECT_RING"

        private const val NOTIFICATION_ID = 7001

        /**
         * Must be called while the app is visible. A background start is refused by
         * Android 12+ and simply skipped here; [RingRuntime.syncService] retries on the
         * next resume.
         */
        fun start(context: Context) {
            val intent = Intent(context, RingConnectionService::class.java)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (blocked: IllegalStateException) {
                // ForegroundServiceStartNotAllowedException on Android 12+.
            } catch (security: SecurityException) {
                // Missing permission for this service type.
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, RingConnectionService::class.java))
        }
    }
}
