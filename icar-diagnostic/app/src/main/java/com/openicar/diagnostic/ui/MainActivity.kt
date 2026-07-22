package com.openicar.diagnostic.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.TextView
import android.widget.Toast
import com.openicar.diagnostic.AppLogger
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.ObdConnectionPreferences

class MainActivity : InsetAwareActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        findViewById<TextView>(R.id.profileText).text =
            "Signed in as ${AccountPreferences.displayName(this)}"
        findViewById<TextView>(R.id.appVersionText).text =
            "Version ${runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrDefault("")}"

        findViewById<View>(R.id.rootLayout).apply {
            alpha = 0f
            animate()
                .alpha(1f)
                .setDuration(450L)
                .setInterpolator(AccelerateDecelerateInterpolator())
                .start()
        }

        // The photo slideshow is also the "Project car" button.
        findViewById<View>(R.id.projectCarHeroCard).setOnClickListener {
            startActivity(Intent(this, VehicleDashboardActivity::class.java))
        }
        findViewById<View>(R.id.scanObdCard).setOnClickListener {
            startActivity(Intent(this, ObdActivity::class.java))
        }
        findViewById<View>(R.id.connectionCard).setOnClickListener {
            startActivity(Intent(this, ConnectionActivity::class.java))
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
        findViewById<View>(R.id.webGaugesCard).setOnClickListener {
            startActivity(Intent(this, WebGaugeActivity::class.java))
        }
        findViewById<View>(R.id.shopCard).setOnClickListener {
            AppLogger.info("app", "Shop opened")
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(STORE_URL)))
            }.onFailure {
                Toast.makeText(this, "No browser available to open the store.", Toast.LENGTH_SHORT).show()
            }
        }
        findViewById<View>(R.id.settingsCard).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        findViewById<View>(R.id.exitAppButton).setOnClickListener {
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

        // Where the "Shop" card opens. Placeholder: a general OBD-adapter/accessory
        // search — swap for a specific storefront whenever the owner has one.
        private const val STORE_URL = "https://www.amazon.com/s?k=ELM327+OBD2+adapter"
    }
}
