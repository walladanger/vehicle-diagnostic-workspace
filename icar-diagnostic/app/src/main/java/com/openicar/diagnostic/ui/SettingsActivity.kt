package com.openicar.diagnostic.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import com.openicar.diagnostic.AppLogger
import com.openicar.diagnostic.R

/**
 * Settings hub. Each row opens a focused sub-page; nothing is edited on this
 * screen, so connection values have a single source of truth (the Connection
 * page) instead of the old duplicated quick-edit fields.
 */
class SettingsActivity : InsetAwareActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        AppLogger.info("screen", "Settings hub opened")

        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }
        row(R.id.connectionRow, AdapterSettingsActivity::class.java)
        row(R.id.ecuRow, EcuConnectionSettingsActivity::class.java)
        row(R.id.advancedRow, AdvancedElmSettingsActivity::class.java)
        row(R.id.logsRow, LogsTroubleshootingActivity::class.java)
        row(R.id.accountRow, AccountSecurityActivity::class.java)
    }

    private fun row(id: Int, destination: Class<out android.app.Activity>) {
        findViewById<View>(id).setOnClickListener {
            startActivity(Intent(this, destination))
        }
    }
}
