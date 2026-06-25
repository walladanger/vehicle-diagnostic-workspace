package com.openicar.diagnostic

import android.app.Application
import com.google.android.material.color.DynamicColors

class DiagnosticApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        DynamicColors.applyToActivitiesIfAvailable(this)
    }
}
