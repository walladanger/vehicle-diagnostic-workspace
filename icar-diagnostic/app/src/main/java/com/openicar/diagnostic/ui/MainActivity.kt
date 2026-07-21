package com.openicar.diagnostic.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.TextView
import com.openicar.diagnostic.AppLogger
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.ObdConnectionPreferences

class MainActivity : InsetAwareActivity() {
    private lateinit var particleOverlay: ParticleOverlayView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        particleOverlay = findViewById(R.id.particleOverlay)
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

        // The photo slideshow is also the "Project car" button.
        particleOverlay.wireClick(findViewById(R.id.projectCarHeroCard)) {
            startActivity(Intent(this, VehicleDashboardActivity::class.java))
        }
        particleOverlay.wireClick(findViewById(R.id.scanObdCard)) {
            startActivity(
                Intent(this, VehicleDashboardActivity::class.java)
                    .putExtra(VehicleDashboardActivity.EXTRA_OPEN_SCAN, true)
                    .putExtra(VehicleDashboardActivity.EXTRA_START_CONNECTING, true)
            )
        }
        particleOverlay.wireClick(findViewById(R.id.connectionCard)) {
            startActivity(Intent(this, ConnectionActivity::class.java))
        }
        particleOverlay.wireClick(findViewById(R.id.liveDashboardCard)) {
            startActivity(
                Intent(this, VehicleDashboardActivity::class.java)
                    .putExtra(VehicleDashboardActivity.EXTRA_START_CONNECTING, true)
            )
        }
        particleOverlay.wireClick(findViewById(R.id.serviceTestsCard)) {
            startActivity(Intent(this, ServiceCatalogActivity::class.java))
        }
        particleOverlay.wireClick(findViewById(R.id.recordsCard)) {
            startActivity(Intent(this, RecordsActivity::class.java))
        }
        particleOverlay.wireClick(findViewById(R.id.toolsCard)) {
            startActivity(Intent(this, DiagnosticToolsActivity::class.java))
        }
        particleOverlay.wireClick(findViewById(R.id.webGaugesCard)) {
            startActivity(Intent(this, WebGaugeActivity::class.java))
        }
        particleOverlay.wireClick(findViewById(R.id.settingsCard)) {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        particleOverlay.wireClick(findViewById(R.id.exitAppButton), delayMs = 300L) {
            AppLogger.info("app", "Exit requested from home screen")
            com.openicar.diagnostic.obd.ObdConnectionManager.disconnect()
            finishAffinity()
        }
        maybeConnectOnLaunch()
    }

    override fun onResume() {
        super.onResume()
        // Reflect changes made on the Connection panel or Adapter settings page.
        val mode = ObdConnectionPreferences.load(this).mode
        findViewById<TextView>(R.id.connectionSummary).text =
            "Selected: ${ConnectionActivity.label(mode)}. Tap to change or start demo data."
    }

    private fun maybeConnectOnLaunch() {
        val config = ObdConnectionPreferences.load(this)
        if (!config.connectOnLaunch || launchedConnectionAttempt) return
        launchedConnectionAttempt = true
        findViewById<View>(R.id.rootLayout).postDelayed({
            startActivity(
                Intent(this, VehicleDashboardActivity::class.java)
                    .putExtra(VehicleDashboardActivity.EXTRA_START_CONNECTING, true)
            )
        }, 500L)
    }

    companion object {
        private var launchedConnectionAttempt = false
    }
}
