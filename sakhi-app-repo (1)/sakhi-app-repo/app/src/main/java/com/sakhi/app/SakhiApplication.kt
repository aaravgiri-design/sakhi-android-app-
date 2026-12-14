package com.sakhi.app

import android.app.Application
import com.sakhi.app.notifications.SakhiNotifications
import com.sakhi.app.ring.RingRuntime

class SakhiApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Channels are created once per process so the SOS channel always exists
        // before the first notification arrives.
        SakhiNotifications.ensureChannels(this)
        // The ring connection belongs to the process, not to the Activity: it must keep
        // working (and keep the SOS pipeline running) after the UI is gone.
        RingRuntime.init(this)
    }
}
