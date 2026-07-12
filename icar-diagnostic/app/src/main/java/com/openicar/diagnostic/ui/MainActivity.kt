package com.openicar.diagnostic.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.view.MotionEvent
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
    private lateinit var particleOverlay: ParticleOverlayView
    private var lastTouchX = -1f
    private var lastTouchY = -1f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        particleOverlay = findViewById(R.id.particleOverlay)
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

        clickWithBurst(findViewById(R.id.previousProjectCard)) {
            startActivity(Intent(this, VehicleDashboardActivity::class.java))
        }
        clickWithBurst(findViewById(R.id.scanObdCard)) {
            startActivity(
                Intent(this, VehicleDashboardActivity::class.java)
                    .putExtra(VehicleDashboardActivity.EXTRA_OPEN_SCAN, true)
                    .putExtra(VehicleDashboardActivity.EXTRA_START_CONNECTING, true)
            )
        }
        clickWithBurst(findViewById(R.id.liveDashboardCard)) {
            startActivity(
                Intent(this, VehicleDashboardActivity::class.java)
                    .putExtra(VehicleDashboardActivity.EXTRA_START_CONNECTING, true)
            )
        }
        clickWithBurst(findViewById(R.id.serviceTestsCard)) {
            startActivity(Intent(this, ServiceCatalogActivity::class.java))
        }
        clickWithBurst(findViewById(R.id.recordsCard)) {
            startActivity(Intent(this, RecordsActivity::class.java))
        }
        clickWithBurst(findViewById(R.id.toolsCard)) {
            startActivity(Intent(this, DiagnosticToolsActivity::class.java))
        }
        clickWithBurst(findViewById(R.id.settingsCard)) {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        clickWithBurst(findViewById(R.id.exitAppButton), delayMs = 300L) {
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
            // Chips stay on this page, so the burst is fully visible with no delay.
            clickWithBurst(findViewById(id), delayMs = 0L) {
                val current = ObdConnectionPreferences.load(this)
                ObdConnectionPreferences.save(this, current.copy(mode = mode))
                highlightConnectionMode(mode)
                AppLogger.info("settings", "Connection mode set from home mode=$mode")
                Toast.makeText(this, "Connection mode: ${label(mode)}", Toast.LENGTH_SHORT).show()
            }
        }
        highlightConnectionMode(ObdConnectionPreferences.load(this).mode)
    }

    /**
     * Wire [view] so a click fires a GSAP particle burst from under the finger,
     * then runs [action]. Navigating clicks keep the default [delayMs] so the
     * burst is visible before the next screen opens.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun clickWithBurst(view: View, delayMs: Long = 250L, action: () -> Unit) {
        view.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                lastTouchX = event.rawX
                lastTouchY = event.rawY
            }
            false // never consume — clicks and scrolling behave exactly as before
        }
        view.setOnClickListener {
            burstAt(view)
            if (delayMs > 0) view.postDelayed(action, delayMs) else action()
        }
    }

    /** Fire the burst at the last touch point, or the view's centre for key presses. */
    private fun burstAt(view: View) {
        val overlay = IntArray(2)
        particleOverlay.getLocationOnScreen(overlay)
        if (lastTouchX >= 0f) {
            particleOverlay.burst(lastTouchX - overlay[0], lastTouchY - overlay[1])
        } else {
            val loc = IntArray(2)
            view.getLocationOnScreen(loc)
            particleOverlay.burst(
                loc[0] + view.width / 2f - overlay[0],
                loc[1] + view.height / 2f - overlay[1]
            )
        }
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
