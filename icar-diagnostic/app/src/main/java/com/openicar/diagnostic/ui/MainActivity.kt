package com.openicar.diagnostic.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import com.openicar.diagnostic.AppLogger
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.ObdConnectionMode
import com.openicar.diagnostic.obd.ObdConnectionPreferences

class MainActivity : InsetAwareActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        findViewById<TextView>(R.id.profileText).text =
            "Signed in as ${AccountPreferences.displayName(this)}"

        // Stamp the project-car tile with the saved vehicle's VIN, if a real one exists.
        val activeVin = runCatching { GarageRepository(this).activeVehicle().vin }
            .getOrNull()
            ?.filter { it.isLetterOrDigit() }
            ?.takeIf { it.length == 17 }
        findViewById<VehicleHeroView>(R.id.previousProjectHero)?.setVehicle(activeVin)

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
        findViewById<Button>(R.id.exitAppButton).setOnClickListener {
            AppLogger.info("app", "Exit requested from home screen")
            com.openicar.diagnostic.obd.ObdConnectionManager.disconnect()
            finishAffinity()
        }
        wireConnectionModeRow()
        maybeConnectOnLaunch()
    }

    override fun onResume() {
        super.onResume()
        // Reflect changes made on the Adapter settings page while we were away.
        highlightConnectionMode(ObdConnectionPreferences.load(this).mode)
    }

    private val modeButtons: Map<Int, ObdConnectionMode> = mapOf(
        R.id.modeAutomaticButton to ObdConnectionMode.AUTOMATIC,
        R.id.modeWifiButton to ObdConnectionMode.WIFI,
        R.id.modeUsbButton to ObdConnectionMode.USB,
        R.id.modeBluetoothButton to ObdConnectionMode.BLUETOOTH,
        R.id.modeBleButton to ObdConnectionMode.BLUETOOTH_LE
    )

    private fun wireConnectionModeRow() {
        modeButtons.forEach { (id, mode) ->
            findViewById<Button>(id).setOnClickListener {
                val current = ObdConnectionPreferences.load(this)
                ObdConnectionPreferences.save(this, current.copy(mode = mode))
                highlightConnectionMode(mode)
                AppLogger.info("settings", "Connection mode set from home mode=$mode")
                Toast.makeText(this, "Connection mode: ${label(mode)}", Toast.LENGTH_SHORT).show()
            }
        }
        highlightConnectionMode(ObdConnectionPreferences.load(this).mode)
    }

    private fun highlightConnectionMode(active: ObdConnectionMode) {
        modeButtons.forEach { (id, mode) ->
            val button = findViewById<Button>(id)
            if (mode == active) {
                button.setBackgroundResource(R.drawable.button_primary_background)
                button.setTextColor(getColor(R.color.on_brand))
            } else {
                button.setBackgroundResource(R.drawable.button_outline_background)
                button.setTextColor(getColor(R.color.ink))
            }
        }
    }

    private fun label(mode: ObdConnectionMode): String = when (mode) {
        ObdConnectionMode.AUTOMATIC -> "Automatic"
        ObdConnectionMode.WIFI -> "Wi-Fi"
        ObdConnectionMode.USB -> "USB"
        ObdConnectionMode.BLUETOOTH -> "Bluetooth"
        ObdConnectionMode.BLUETOOTH_LE -> "Bluetooth LE"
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
