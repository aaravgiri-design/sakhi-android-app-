package com.sakhi.app.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.sakhi.app.MainActivity
import com.sakhi.app.R
import com.sakhi.app.data.SosRecord
import com.sakhi.app.ring.ConnectionState
import com.sakhi.app.ring.RingAdapterStatus
import com.sakhi.app.ring.RingConnectionService
import com.sakhi.app.ring.SosNotifier
import com.sakhi.app.util.TimeFormat

/**
 * Local notifications only. Nothing is pushed, and no notification claims that an
 * alert reached anybody.
 */
class SakhiNotifications(context: Context) : SosNotifier {

    private val appContext = context.applicationContext
    private val manager = NotificationManagerCompat.from(appContext)

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val system = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val sosChannel = NotificationChannel(
            CHANNEL_SOS,
            "SOS alerts",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Shown when your SAKHI ring sends an SOS event. Delivery is not guaranteed."
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 400L, 200L, 400L)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(true)
        }
        val generalChannel = NotificationChannel(
            CHANNEL_GENERAL,
            "SAKHI messages",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Low priority messages from SAKHI, such as the notification test."
        }
        val ringChannel = NotificationChannel(
            CHANNEL_RING,
            "Ring connection",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Shows whether SAKHI is holding the connection to your ring."
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        system.createNotificationChannels(listOf(sosChannel, generalChannel, ringChannel))
    }

    override fun notifySosReceived(record: SosRecord) {
        ensureChannels()
        val clock = TimeFormat.clock(record.arrivalTime)
        val text = "SOS from your ring at $clock. Open SAKHI to review it and contact your " +
            "emergency contacts. Delivery is not guaranteed."
        val notification = NotificationCompat.Builder(appContext, CHANNEL_SOS)
            .setSmallIcon(R.drawable.ic_stat_sos)
            .setContentTitle("SAKHI SOS received")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setWhen(record.arrivalTime)
            .setShowWhen(true)
            .setContentIntent(openAppPendingIntent())
            .build()
        postSafely(notificationId(record), notification)
    }

    /** Posts on the real SOS channel so the user tests the channel that matters. */
    fun showTestNotification() {
        ensureChannels()
        val text = "Test only — no SOS was received. SAKHI cannot guarantee that alerts are delivered, " +
            "so check the app when you can."
        val notification = NotificationCompat.Builder(appContext, CHANNEL_SOS)
            .setSmallIcon(R.drawable.ic_stat_sos)
            .setContentTitle("SAKHI test notification")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(openAppPendingIntent())
            .build()
        postSafely(TEST_NOTIFICATION_ID, notification)
    }

    /**
     * Ongoing, silent notification required by the foreground service that keeps the
     * connection alive. It reports state only and never claims guaranteed delivery.
     */
    fun buildRingServiceNotification(status: RingAdapterStatus): Notification {
        ensureChannels()
        val text = describeConnection(status)
        return NotificationCompat.Builder(appContext, CHANNEL_RING)
            .setSmallIcon(R.drawable.ic_stat_sos)
            .setContentTitle("SAKHI is watching your ring")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openAppPendingIntent())
            .addAction(0, "Disconnect", disconnectPendingIntent())
            .build()
    }

    private fun describeConnection(status: RingAdapterStatus): String = when (status.connection) {
        ConnectionState.CONNECTED -> buildString {
            append("Connected")
            status.batteryPercent?.let { append(" · ring battery $it%") }
            append(" · alerts arrive while this stays on. Android may still stop it.")
        }
        ConnectionState.CONNECTING -> "Connecting to your ring…"
        ConnectionState.RECONNECTING -> "Reconnecting to your ring…"
        ConnectionState.SCANNING -> "Looking for your ring…"
        ConnectionState.DISCONNECTED,
        ConnectionState.NOT_PAIRED,
        -> "Waiting for your ring. Open SAKHI to connect again."
    }

    private fun disconnectPendingIntent(): PendingIntent {
        val intent = Intent(appContext, RingConnectionService::class.java)
            .setAction(RingConnectionService.ACTION_DISCONNECT)
        return PendingIntent.getService(
            appContext,
            REQUEST_CODE_DISCONNECT,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun areNotificationsEnabled(): Boolean {
        val permissionOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        return permissionOk && manager.areNotificationsEnabled()
    }

    fun notificationSettingsIntent(): Intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, appContext.packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun postSafely(id: Int, notification: Notification) {
        try {
            manager.notify(id, notification)
        } catch (security: SecurityException) {
            // POST_NOTIFICATIONS missing: the in-app SOS state is still shown.
        }
    }

    private fun openAppPendingIntent(): PendingIntent {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_OPENED_FROM_NOTIFICATION, true)
        }
        return PendingIntent.getActivity(
            appContext,
            REQUEST_CODE_OPEN,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun notificationId(record: SosRecord): Int =
        NOTIFICATION_ID_BASE + (record.sequence % 500L).toInt()

    companion object {
        const val CHANNEL_SOS = "sakhi_sos"
        const val CHANNEL_GENERAL = "sakhi_general"
        const val CHANNEL_RING = "sakhi_ring"

        private const val NOTIFICATION_ID_BASE = 1000
        private const val TEST_NOTIFICATION_ID = 9001
        private const val REQUEST_CODE_OPEN = 42
        private const val REQUEST_CODE_DISCONNECT = 43

        fun ensureChannels(context: Context) {
            SakhiNotifications(context).ensureChannels()
        }
    }
}
