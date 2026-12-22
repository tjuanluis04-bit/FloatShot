package com.floatshot.app

import android.app.Application
import com.floatshot.app.data.SettingsRepository
import com.floatshot.app.service.Notifications

class FloatShotApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SettingsRepository.init(this)
        Notifications.ensureChannel(this)
    }
}
