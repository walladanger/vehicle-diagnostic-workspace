package com.openicar.diagnostic.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.openicar.diagnostic.AppLogger
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.ObdConnectionConfig
import com.openicar.diagnostic.obd.ObdConfigCodec
import com.openicar.diagnostic.obd.ObdConnectionMode
import com.openicar.diagnostic.obd.ObdConnectionPreferences

class SettingsActivity : InsetAwareActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }
        AppLogger.info("screen", "Settings opened")
        findViewById<TextView>(R.id.displayNameText).text = AccountPreferences.displayName(this)
        findViewById<TextView>(R.id.usernameText).text = "@${AccountPreferences.username(this)}"

        val requirePinSwitch = findViewById<Switch>(R.id.requirePinSwitch)
        requirePinSwitch.isChecked = AccountPreferences.requirePinOnLaunch(this)
        requirePinSwitch.setOnCheckedChangeListener { _, checked ->
            AccountPreferences.setRequirePinOnLaunch(this, checked)
            AppLogger.info("settings", "Require PIN changed to $checked")
        }

        val safetySwitch = findViewById<Switch>(R.id.safetyConfirmationSwitch)
        safetySwitch.isChecked = AccountPreferences.requireSafetyConfirmation(this)
        safetySwitch.setOnCheckedChangeListener { _, checked ->
            AccountPreferences.setRequireSafetyConfirmation(this, checked)
            AppLogger.info("settings", "Safety confirmation changed to $checked")
        }

        val regions = listOf("Europe", "Asia", "America", "Automatic")
        val regionSpinner = findViewById<Spinner>(R.id.regionSpinner)
        regionSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            regions
        )
        regionSpinner.setSelection(
            regions.indexOf(AccountPreferences.preferredRegion(this)).coerceAtLeast(0)
        )

        val connectionModeValues = listOf(
            ObdConnectionMode.AUTOMATIC,
            ObdConnectionMode.BLUETOOTH_LE,
            ObdConnectionMode.WIFI,
            ObdConnectionMode.USB
        )
        val connectionModes = listOf("Automatic", "Bluetooth LE", "Wi-Fi", "USB / Wired")
        val modeSpinner = findViewById<Spinner>(R.id.connectionModeSpinner)
        modeSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            connectionModes
        )
        val connectionConfig = ObdConnectionPreferences.load(this)
        modeSpinner.setSelection(connectionModeValues.indexOf(connectionConfig.mode).coerceAtLeast(0))
        findViewById<EditText>(R.id.wifiHostInput).setText(connectionConfig.wifiHost)
        findViewById<EditText>(R.id.wifiPortInput).setText(connectionConfig.wifiPort.toString())
        findViewById<Button>(R.id.adapterSettingsButton).setOnClickListener {
            startActivity(Intent(this, AdapterSettingsActivity::class.java))
        }
        findViewById<Button>(R.id.loadConfigButton).setOnClickListener { loadConfigFile() }
        findViewById<Button>(R.id.saveConfigButton).setOnClickListener { saveConfigFile() }
        findViewById<Button>(R.id.saveConnectionButton).setOnClickListener {
            val host = findViewById<EditText>(R.id.wifiHostInput).text.toString().trim()
            val port = findViewById<EditText>(R.id.wifiPortInput).text.toString().toIntOrNull()
            if (host.isBlank() || port == null || port !in 1..65535) {
                showMessage("Enter a valid Wi-Fi host and port.")
            } else {
                ObdConnectionPreferences.save(
                    this,
                    ObdConnectionConfig(
                        connectionModeValues[modeSpinner.selectedItemPosition],
                        host,
                        port,
                        classicBluetoothAddress = connectionConfig.classicBluetoothAddress,
                        classicBluetoothName = connectionConfig.classicBluetoothName,
                        usbDeviceName = connectionConfig.usbDeviceName,
                        usbDeviceLabel = connectionConfig.usbDeviceLabel,
                        usbBaudRate = connectionConfig.usbBaudRate,
                        connectOnLaunch = connectionConfig.connectOnLaunch,
                        openDashboardAfterConnect = connectionConfig.openDashboardAfterConnect,
                        workInBackground = connectionConfig.workInBackground,
                        requestSleepLock = connectionConfig.requestSleepLock,
                        showConnectionNotification = connectionConfig.showConnectionNotification,
                        reconnectMinutes = connectionConfig.reconnectMinutes,
                        ecu = connectionConfig.ecu
                    )
                )
                AppLogger.info(
                    "settings",
                    "Adapter quick settings saved mode=${connectionModeValues[modeSpinner.selectedItemPosition]}"
                )
                showMessage("Adapter settings saved.")
            }
        }

        val verboseLoggingSwitch = findViewById<Switch>(R.id.verboseLoggingSwitch)
        verboseLoggingSwitch.isChecked = AppLogger.verboseEnabled
        verboseLoggingSwitch.setOnCheckedChangeListener { _, checked ->
            AppLogger.setVerboseEnabled(checked)
        }
        findViewById<Button>(R.id.exportAppLogButton).setOnClickListener {
            startActivityForResult(
                Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_TITLE, "app-troubleshooting-log.txt"),
                REQUEST_EXPORT_APP_LOG
            )
        }
        findViewById<Button>(R.id.clearAppLogButton).setOnClickListener {
            AppLogger.clear()
            showMessage("App log cleared.")
        }

        findViewById<Button>(R.id.updatePinButton).setOnClickListener {
            val pin = findViewById<EditText>(R.id.newPinInput).text.toString()
            val confirm = findViewById<EditText>(R.id.confirmPinInput).text.toString()
            when {
                pin.length < 4 -> showMessage("PIN must contain at least 4 digits.")
                pin != confirm -> showMessage("PIN entries do not match.")
                else -> {
                    AccountPreferences.updatePin(this, pin)
                    findViewById<EditText>(R.id.newPinInput).text.clear()
                    findViewById<EditText>(R.id.confirmPinInput).text.clear()
                    AppLogger.info("settings", "PIN updated")
                    showMessage("PIN updated.")
                }
            }
        }

        findViewById<Button>(R.id.signOutButton).setOnClickListener {
            AccountPreferences.setPreferredRegion(this, regionSpinner.selectedItem.toString())
            AccountPreferences.setSignedIn(this, false)
            AppLogger.info("account", "User signed out")
            startActivity(
                Intent(this, LoginActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            finish()
        }
    }

    override fun onPause() {
        super.onPause()
        val spinner = findViewById<Spinner>(R.id.regionSpinner)
        spinner.selectedItem?.toString()?.let {
            AccountPreferences.setPreferredRegion(this, it)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_EXPORT_APP_LOG && resultCode == Activity.RESULT_OK) {
            data?.data?.let(::writeAppLog)
        } else if (requestCode == REQUEST_EXPORT_CONFIG && resultCode == Activity.RESULT_OK) {
            data?.data?.let(::writeConfig)
        } else if (requestCode == REQUEST_IMPORT_CONFIG && resultCode == Activity.RESULT_OK) {
            data?.data?.let(::readConfig)
        }
    }

    private fun saveConfigFile() {
        startActivityForResult(
            Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, "open-vehicle-obd-config.json"),
            REQUEST_EXPORT_CONFIG
        )
    }

    private fun loadConfigFile() {
        startActivityForResult(
            Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json"),
            REQUEST_IMPORT_CONFIG
        )
    }

    private fun writeConfig(uri: Uri) {
        runCatching {
            contentResolver.openOutputStream(uri)?.use { stream ->
                val config = ObdConnectionPreferences.load(this)
                stream.write(ObdConfigCodec.encode(config).toString(2).toByteArray(Charsets.UTF_8))
            } ?: error("Unable to open config file.")
        }.onSuccess {
            showMessage("Config file saved.")
        }.onFailure {
            AppLogger.error("settings", "Config export failed", it)
            showMessage(it.message ?: "Unable to save config.")
        }
    }

    private fun readConfig(uri: Uri) {
        runCatching {
            val raw = contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                ?: error("Unable to open config file.")
            ObdConnectionPreferences.save(
                this,
                ObdConfigCodec.decode(raw, ObdConnectionPreferences.load(this))
            )
        }.onSuccess {
            showMessage("Config loaded. Reopen Settings to refresh visible fields.")
        }.onFailure {
            AppLogger.error("settings", "Config import failed", it)
            showMessage(it.message ?: "Unable to load config.")
        }
    }

    private fun writeAppLog(uri: Uri) {
        runCatching {
            contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(AppLogger.exportText().toByteArray(Charsets.UTF_8))
            } ?: error("Unable to open app log file.")
        }.onSuccess {
            AppLogger.info("settings", "App log exported")
            showMessage("App log exported.")
        }.onFailure {
            AppLogger.error("settings", "App log export failed", it)
            showMessage(it.message ?: "Unable to export app log.")
        }
    }

    private fun showMessage(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val REQUEST_EXPORT_APP_LOG = 781
        private const val REQUEST_EXPORT_CONFIG = 782
        private const val REQUEST_IMPORT_CONFIG = 783
    }
}
