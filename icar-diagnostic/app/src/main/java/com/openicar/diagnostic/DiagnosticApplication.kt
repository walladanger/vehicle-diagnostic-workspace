package com.openicar.diagnostic

import android.app.Application

class DiagnosticApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLogger.initialize(this)
    }
}
