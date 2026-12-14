package com.sakhi.app.data

import android.content.Context

/**
 * Small settings store. Contacts and SOS history live in [SakhiDatabase];
 * this holds preferences plus the last paired ring address.
 *
 * Nothing here leaves the device.
 */
class SakhiPrefs(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Demo mode is OFF unless the user explicitly turned it on. */
    var demoMode: Boolean
        get() = prefs.getBoolean(KEY_DEMO_MODE, false)
        set(value) = prefs.edit().putBoolean(KEY_DEMO_MODE, value).apply()

    var emergencyNumber: String
        get() = prefs.getString(KEY_EMERGENCY_NUMBER, null)
            ?.takeIf { it.isNotBlank() }
            ?: SakhiDefaults.EMERGENCY_NUMBER
        set(value) = prefs.edit()
            .putString(
                KEY_EMERGENCY_NUMBER,
                value.takeIf { it.isNotBlank() } ?: SakhiDefaults.EMERGENCY_NUMBER,
            )
            .apply()

    var userName: String?
        get() = prefs.getString(KEY_USER_NAME, null)?.takeIf { it.isNotBlank() }
        set(value) = prefs.edit().putString(KEY_USER_NAME, value?.takeIf { it.isNotBlank() }).apply()

    var onboardingSeen: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING_SEEN, false)
        set(value) = prefs.edit().putBoolean(KEY_ONBOARDING_SEEN, value).apply()

    var notificationsExplained: Boolean
        get() = prefs.getBoolean(KEY_NOTIFICATIONS_EXPLAINED, false)
        set(value) = prefs.edit().putBoolean(KEY_NOTIFICATIONS_EXPLAINED, value).apply()

    var pairedAddress: String?
        get() = prefs.getString(KEY_PAIRED_ADDRESS, null)?.takeIf { it.isNotBlank() }
        set(value) = prefs.edit().putString(KEY_PAIRED_ADDRESS, value?.takeIf { it.isNotBlank() }).apply()

    var pairedName: String?
        get() = prefs.getString(KEY_PAIRED_NAME, null)?.takeIf { it.isNotBlank() }
        set(value) = prefs.edit().putString(KEY_PAIRED_NAME, value?.takeIf { it.isNotBlank() }).apply()

    fun toSettings(): SakhiSettings = SakhiSettings(
        demoMode = demoMode,
        emergencyNumber = emergencyNumber,
        userName = userName,
        onboardingSeen = onboardingSeen,
        pairedAddress = pairedAddress,
        pairedName = pairedName,
        notificationsExplained = notificationsExplained,
    )

    fun clear() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val PREFS_NAME = "sakhi_settings"
        private const val KEY_DEMO_MODE = "demo_mode"
        private const val KEY_EMERGENCY_NUMBER = "emergency_number"
        private const val KEY_USER_NAME = "user_name"
        private const val KEY_ONBOARDING_SEEN = "onboarding_seen"
        private const val KEY_NOTIFICATIONS_EXPLAINED = "notifications_explained"
        private const val KEY_PAIRED_ADDRESS = "paired_address"
        private const val KEY_PAIRED_NAME = "paired_name"
    }
}
