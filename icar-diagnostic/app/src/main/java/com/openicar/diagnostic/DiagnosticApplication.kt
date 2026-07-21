package com.openicar.diagnostic

import android.app.Application
import com.openicar.diagnostic.obd.DtcCatalog
import com.openicar.diagnostic.obd.ElmAdapterLog
import com.openicar.diagnostic.ui.ThemePreferences

class DiagnosticApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLogger.initialize(this)
        ElmAdapterLog.initialize(this)
        ThemePreferences.applyNightMode(this)
        // Copy + open the bundled DTC database off the main thread; lookups
        // return null until it's ready and callers fall back to the built-in map.
        Thread { DtcCatalog.initialize(this) }.start()
    }
}
