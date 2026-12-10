package com.micov.wxxyshall

import android.app.Application
import com.micov.wxxyshall.notifications.NotificationCoordinator

class WxxyshallApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        com.micov.wxxyshall.diagnostics.Diagnostics.initialize(this)
        NotificationCoordinator(this).createChannels()
        // Periodic work is registered after login and persisted by WorkManager across restarts.
    }
}
