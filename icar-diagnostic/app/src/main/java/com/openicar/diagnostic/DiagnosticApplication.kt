package com.openicar.diagnostic

import android.app.Application
import com.openicar.diagnostic.obd.ElmAdapterLog
import com.openicar.diagnostic.ui.ThemePreferences

class DiagnosticApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLogger.initialize(this)
        ElmAdapterLog.initialize(this)
        ThemePreferences.applyNightMode(this)
    }
}
