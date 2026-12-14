package com.sakhi.app.permissions

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * Runtime permissions used by SAKHI V1. Background location, SEND_SMS and
 * CALL_PHONE are intentionally absent.
 */
object SakhiPermissions {

    fun isAndroid12OrLater(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    /**
     * BLE permissions for the running OS version.
     *
     * On Android 11 and earlier the platform only returns BLE scan results when
     * fine location is also granted, so it is included here as well as being used
     * by the location-sharing feature.
     */
    fun blePermissions(): List<String> = if (isAndroid12OrLater()) {
        listOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
        )
    } else {
        listOf(
            Manifest.permission.BLUETOOTH,
            Manifest.permission.BLUETOOTH_ADMIN,
            // BLE scan results require fine location on Android 11 and earlier.
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
    }

    fun notificationPermission(): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.POST_NOTIFICATIONS
        } else {
            null
        }

    fun isGranted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun allGranted(context: Context, permissions: List<String>): Boolean =
        permissions.all { isGranted(context, it) }

    fun hasBlePermissions(context: Context): Boolean = allGranted(context, blePermissions())

    fun hasFineLocation(context: Context): Boolean =
        isGranted(context, Manifest.permission.ACCESS_FINE_LOCATION)

    /**
     * Android 12+ lets the user grant only approximate location. That still produces a
     * usable fix, just with a worse accuracy that the message reports honestly.
     */
    fun hasLocationPermission(context: Context): Boolean =
        hasFineLocation(context) || isGranted(context, Manifest.permission.ACCESS_COARSE_LOCATION)

    /**
     * Runtime request for the location feature. Both are requested because Android 12+
     * requires COARSE alongside FINE.
     */
    fun locationPermissions(): Array<String> = arrayOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    )

    fun hasNotificationPermission(context: Context): Boolean {
        val permission = notificationPermission() ?: return true
        return isGranted(context, permission)
    }

    fun appSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun bluetoothSettingsIntent(): Intent =
        Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun batteryOptimizationSettingsIntent(): Intent =
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun locationSettingsIntent(): Intent =
        Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
}
