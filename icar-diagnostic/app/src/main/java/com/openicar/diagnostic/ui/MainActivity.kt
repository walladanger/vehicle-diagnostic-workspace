package com.openicar.diagnostic.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.Button
import android.widget.TextView
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.ObdConnectionPreferences

class MainActivity : InsetAwareActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        findViewById<TextView>(R.id.profileText).text =
            "Signed in as ${AccountPreferences.displayName(this)}"

        findViewById<View>(R.id.rootLayout).apply {
            alpha = 0f
            animate()
                .alpha(1f)
                .setDuration(450L)
                .setInterpolator(AccelerateDecelerateInterpolator())
                .start()
        }

        findViewById<View>(R.id.previousProjectCard).setOnClickListener {
            startActivity(Intent(this, VehicleDashboardActivity::class.java))
        }
        findViewById<Button>(R.id.newProjectButton).setOnClickListener {
            startActivity(
                Intent(this, VehicleDashboardActivity::class.java)
                    .putExtra(VehicleDashboardActivity.EXTRA_NEW_PROJECT, true)
                    .putExtra(VehicleDashboardActivity.EXTRA_OPEN_GARAGE, true)
            )
        }
        findViewById<View>(R.id.scanObdCard).setOnClickListener {
            startActivity(
                Intent(this, VehicleDashboardActivity::class.java)
                    .putExtra(VehicleDashboardActivity.EXTRA_OPEN_SCAN, true)
                    .putExtra(VehicleDashboardActivity.EXTRA_START_CONNECTING, true)
            )
        }
        findViewById<View>(R.id.liveDashboardCard).setOnClickListener {
            startActivity(
                Intent(this, VehicleDashboardActivity::class.java)
                    .putExtra(VehicleDashboardActivity.EXTRA_START_CONNECTING, true)
            )
        }
        findViewById<View>(R.id.serviceTestsCard).setOnClickListener {
            startActivity(Intent(this, ServiceCatalogActivity::class.java))
        }
        findViewById<View>(R.id.recordsCard).setOnClickListener {
            startActivity(Intent(this, RecordsActivity::class.java))
        }
        findViewById<View>(R.id.toolsCard).setOnClickListener {
            startActivity(Intent(this, DiagnosticToolsActivity::class.java))
        }
        findViewById<View>(R.id.settingsCard).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        maybeConnectOnLaunch()
    }

    private fun maybeConnectOnLaunch() {
        val config = ObdConnectionPreferences.load(this)
        if (!config.connectOnLaunch || launchedConnectionAttempt) return
        launchedConnectionAttempt = true
        findViewById<View>(R.id.rootLayout).postDelayed({
            startActivity(Intent(this, VehicleDetectionActivity::class.java))
        }, 500L)
    }

    companion object {
        private var launchedConnectionAttempt = false
    }
}
