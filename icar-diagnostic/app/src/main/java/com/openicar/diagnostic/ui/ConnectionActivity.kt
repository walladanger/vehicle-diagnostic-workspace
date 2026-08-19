package com.openicar.diagnostic.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.openicar.diagnostic.AppLogger
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.ObdConnectionManager
import com.openicar.diagnostic.obd.ObdConnectionMode
import com.openicar.diagnostic.obd.ObdConnectionPreferences
import android.widget.ProgressBar

/**
 * The Connection panel: pick how the app reaches the OBD adapter (the same
 * `ObdConnectionConfig.mode` the Adapter settings page edits), or start the
 * dashboard with demo data. Moved off the home screen so the landing page
 * only shows WHICH type is selected.
 */
class ConnectionActivity : InsetAwareActivity() {

    private val modeButtons: Map<Int, ObdConnectionMode> = mapOf(
        R.id.modeAutomaticButton to ObdConnectionMode.AUTOMATIC,
        R.id.modeWifiButton to ObdConnectionMode.WIFI,
        R.id.modeUsbButton to ObdConnectionMode.USB,
        R.id.modeBluetoothButton to ObdConnectionMode.BLUETOOTH,
        R.id.modeBleButton to ObdConnectionMode.BLUETOOTH_LE
    )

    private lateinit var connectionController: ConnectionController
    private var connecting = false

    private val connectionListener = object : ConnectionController.Listener {
        override fun onStatus(title: String, detail: String) {
            updateVinPanel()
        }

        override fun onBusy(busy: Boolean) {
            connecting = busy
            findViewById<ProgressBar>(R.id.headerConnectionProgress)?.visibility =
                if (busy) View.VISIBLE else View.GONE
        }

        override fun onConnected() {
            connecting = false
            updateVinPanel()
        }

        override fun onFailed(friendly: String) {
            connecting = false
            updateVinPanel()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_connection)

        connectionController = ConnectionController(this, connectionListener)
        connectionController.register()

        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }
        findViewById<Button>(R.id.connectButton).setOnClickListener(::openConnect)

        // Same engine-bay hero the landing page shows, from the shared asset so
        // the photo only ships once in the APK.
        runCatching {
            assets.open("hero/photos/cc-hero-enginebay.jpg").use(BitmapFactory::decodeStream)
        }.getOrNull()?.let { findViewById<ImageView>(R.id.connectionHeroImage).setImageBitmap(it) }

        modeButtons.forEach { (id, mode) ->
            findViewById<View>(id).setOnClickListener {
                val current = ObdConnectionPreferences.load(this)
                ObdConnectionPreferences.save(this, current.copy(mode = mode))
                highlightConnectionMode(mode)
                AppLogger.info("settings", "Connection mode set from connection panel mode=$mode")
                Toast.makeText(this, "Connection mode: ${label(mode)}", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<View>(R.id.demoDataButton).setOnClickListener {
            AppLogger.info("app", "Demo data started from connection panel")
            startActivity(
                Intent(this, VehicleDashboardActivity::class.java)
                    .putExtra(VehicleDashboardActivity.EXTRA_START_DEMO, true)
            )
        }

        findViewById<TextView>(R.id.connectionHelpText).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Connection type")
                .setMessage(
                    "Automatic tries every configured transport until one answers.\n\n" +
                        "Wi-Fi is for adapters that open their own hotspot (set IP and port " +
                        "under Settings → Connection).\n\n" +
                        "USB is for wired ELM327 cables plugged into the phone.\n\n" +
                        "Bluetooth is for classic ELM327 adapters paired in Android settings.\n\n" +
                        "Bluetooth LE is for newer low-energy adapters (like vLinker or OBDLink).\n\n" +
                        "Your choice is saved instantly and is what the home screen, Scan OBD, " +
                        "and the dashboard all use when connecting."
                )
                .setPositiveButton("OK", null)
                .show()
        }
    }

    override fun onResume() {
        super.onResume()
        // Reflect changes made elsewhere (e.g. the Adapter settings page).
        highlightConnectionMode(ObdConnectionPreferences.load(this).mode)
        updateVinPanel()
    }

    override fun onDestroy() {
        connectionController.unregister()
        super.onDestroy()
    }

    /**
     * Show the car's VIN: live from the current connection when available,
     * otherwise the last scanned VIN saved in the garage (VINs auto-save on
     * every successful identification).
     */
    private fun updateVinPanel() {
        val vinText = findViewById<TextView>(R.id.vinValueText)
        val statusText = findViewById<TextView>(R.id.vinStatusText)
        val liveVin = ObdConnectionManager.vehicleInfo?.vin?.takeIf { it.isNotBlank() }
            ?: ObdConnectionManager.vehicleIdentity?.vin?.takeIf { it.isNotBlank() }
        val saved = GarageRepository(this).activeVehicle().takeIf { it.identityLocked }
        when {
            liveVin != null -> {
                vinText.text = liveVin
                statusText.text = "Read from the car on the current connection."
            }
            saved != null -> {
                vinText.text = saved.vin
                statusText.text =
                    "From the last scan (${saved.displayName}). Connect to read it again."
            }
            else -> {
                vinText.text = "Not scanned yet"
                statusText.text =
                    "Connect with the ignition on and the VIN is read automatically."
            }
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

    private fun openConnect(@Suppress("UNUSED_PARAMETER") view: View? = null) {
        connectionController.start()
    }

    companion object {
        /** Human-readable name for a connection mode, shared with the home screen. */
        fun label(mode: ObdConnectionMode): String = when (mode) {
            ObdConnectionMode.AUTOMATIC -> "Automatic"
            ObdConnectionMode.WIFI -> "Wi-Fi"
            ObdConnectionMode.USB -> "USB"
            ObdConnectionMode.BLUETOOTH -> "Bluetooth"
            ObdConnectionMode.BLUETOOTH_LE -> "Bluetooth LE"
        }
    }
}
