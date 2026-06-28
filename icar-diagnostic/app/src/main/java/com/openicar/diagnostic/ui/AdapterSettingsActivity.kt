package com.openicar.diagnostic.ui

import android.app.Activity
import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.bluetooth.BluetoothManager
import android.app.PendingIntent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.openicar.diagnostic.AppLogger
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.EcuSettingsValidator
import com.openicar.diagnostic.obd.ElmAdapterLog
import com.openicar.diagnostic.obd.ObdConfigCodec
import com.openicar.diagnostic.obd.ObdConnectionConfig
import com.openicar.diagnostic.obd.ObdConnectionMode
import com.openicar.diagnostic.obd.ObdConnectionPreferences
import com.openicar.diagnostic.obd.label
import com.hoho.android.usbserial.driver.UsbSerialProber

class AdapterSettingsActivity : InsetAwareActivity() {
    private data class ClassicDeviceChoice(val name: String, val address: String) {
        override fun toString(): String =
            if (address.isBlank()) name else "$name  $address"
    }
    private data class UsbDeviceChoice(val label: String, val deviceName: String) {
        override fun toString(): String = label
    }

    private val modes = listOf(
        ObdConnectionMode.WIFI,
        ObdConnectionMode.BLUETOOTH,
        ObdConnectionMode.BLUETOOTH_LE,
        ObdConnectionMode.USB
    )
    private var classicChoices = listOf(ClassicDeviceChoice("No paired Bluetooth adapter selected", ""))
    private var usbChoices = listOf(UsbDeviceChoice("No USB serial adapter detected", ""))
    private val baudRates = listOf(9600, 38400, 115200, 500000)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_adapter_settings)
        AppLogger.info("screen", "Adapter settings opened")

        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }
        findViewById<Button>(R.id.ecuSettingsButton).setOnClickListener {
            startActivity(Intent(this, EcuConnectionSettingsActivity::class.java))
        }
        findViewById<Button>(R.id.elmErrorsButton).setOnClickListener {
            startActivity(Intent(this, ElmErrorsActivity::class.java))
        }
        findViewById<Button>(R.id.batteryOptimizationButton).setOnClickListener {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
        findViewById<Button>(R.id.exportLogButton).setOnClickListener { exportLog() }
        findViewById<Button>(R.id.loadConfigButton).setOnClickListener { loadConfigFile() }
        findViewById<Button>(R.id.saveConfigButton).setOnClickListener { saveConfigFile() }
        findViewById<Button>(R.id.saveButton).setOnClickListener { save() }
        configureHelpPopups()

        val spinner = findViewById<Spinner>(R.id.connectionTypeSpinner)
        spinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("Wi-Fi", "Bluetooth", "Bluetooth LE (4.0+)", "USB / Wired")
        )
        findViewById<Spinner>(R.id.usbBaudSpinner).adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            baudRates.map { "$it baud" }
        )
        findViewById<Button>(R.id.refreshUsbButton).setOnClickListener {
            loadUsbDevices()
            load()
        }
        loadClassicDevices()
        loadUsbDevices()
        load()
    }

    private fun configureHelpPopups() {
        findViewById<TextView>(R.id.connectionHelpText).setOnClickListener {
            explain(
                "Connection type",
                "Choose the physical transport used by the ELM327 adapter. Wi-Fi uses an IP address and TCP port. Bluetooth uses a paired Android device. Bluetooth LE scans nearby BLE adapters. USB uses a wired serial adapter through Android USB host mode."
            )
        }
        findViewById<TextView>(R.id.wifiHelpText).setOnClickListener {
            explain(
                "Wi-Fi adapter",
                "Most Wi-Fi ELM327 adapters expose a small TCP server. Common defaults are 192.168.0.10:35000 or 192.168.0.10:35000 depending on the adapter. Use the IP and port printed in the adapter documentation or shown by your phone's Wi-Fi connection."
            )
        }
        findViewById<TextView>(R.id.reconnectHelpText).setOnClickListener {
            explain(
                "Reconnect",
                "This controls how long the app keeps trying to reconnect after a failed or dropped adapter connection. Use 0 only when you intentionally want endless retry. For normal use, 1 to 30 minutes avoids draining the phone."
            )
        }
    }

    private fun explain(title: String, message: String) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("OK", null)
            .show()
    }

    @SuppressLint("MissingPermission")
    private fun loadClassicDevices() {
        if (Build.VERSION.SDK_INT >= 31 &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQUEST_BLUETOOTH_CONNECT)
            return
        }
        val adapter = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter
        val paired = adapter?.bondedDevices.orEmpty()
            .sortedBy { it.name ?: it.address }
            .map { ClassicDeviceChoice(it.name ?: "Bluetooth device", it.address) }
        classicChoices = listOf(ClassicDeviceChoice("No paired Bluetooth adapter selected", "")) + paired
        AppLogger.info("settings", "Loaded ${paired.size} paired Bluetooth devices")
        findViewById<Spinner>(R.id.classicDeviceSpinner).adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            classicChoices
        )
    }

    private fun loadUsbDevices() {
        val usbManager = getSystemService(USB_SERVICE) as UsbManager
        val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)
        usbChoices = listOf(UsbDeviceChoice("No USB serial adapter selected", "")) +
            drivers.map { driver ->
                UsbDeviceChoice(driver.device.label(), driver.device.deviceName)
            }
        AppLogger.info("settings", "Loaded ${drivers.size} USB serial devices")
        findViewById<Spinner>(R.id.usbDeviceSpinner).adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            usbChoices
        )
    }

    private fun load() {
        val config = ObdConnectionPreferences.load(this)
        findViewById<Spinner>(R.id.connectionTypeSpinner)
            .setSelection(modes.indexOf(config.mode).coerceAtLeast(0))
        findViewById<EditText>(R.id.wifiHostInput).setText(config.wifiHost)
        findViewById<EditText>(R.id.wifiPortInput).setText(config.wifiPort.toString())
        findViewById<Switch>(R.id.connectOnLaunchSwitch).isChecked = config.connectOnLaunch
        findViewById<Switch>(R.id.openDashboardSwitch).isChecked = config.openDashboardAfterConnect
        findViewById<Switch>(R.id.workBackgroundSwitch).isChecked = config.workInBackground
        findViewById<Switch>(R.id.sleepLockSwitch).isChecked = config.requestSleepLock
        findViewById<Switch>(R.id.notificationSwitch).isChecked = config.showConnectionNotification
        findViewById<EditText>(R.id.reconnectMinutesInput).setText(config.reconnectMinutes.toString())
        findViewById<Spinner>(R.id.classicDeviceSpinner).setSelection(
            classicChoices.indexOfFirst { it.address == config.classicBluetoothAddress }
                .coerceAtLeast(0)
        )
        findViewById<Spinner>(R.id.usbDeviceSpinner).setSelection(
            usbChoices.indexOfFirst { it.deviceName == config.usbDeviceName }.coerceAtLeast(0)
        )
        findViewById<Spinner>(R.id.usbBaudSpinner).setSelection(
            baudRates.indexOf(config.usbBaudRate).coerceAtLeast(baudRates.indexOf(115200))
        )
        findViewById<TextView>(R.id.classicBluetoothNote).visibility = View.GONE
    }

    private fun save() {
        val current = ObdConnectionPreferences.load(this)
        val host = findViewById<EditText>(R.id.wifiHostInput).text.toString().trim()
        val port = findViewById<EditText>(R.id.wifiPortInput).text.toString().toIntOrNull() ?: -1
        val reconnectMinutes =
            findViewById<EditText>(R.id.reconnectMinutesInput).text.toString().toIntOrNull() ?: -1
        val mode = modes[findViewById<Spinner>(R.id.connectionTypeSpinner).selectedItemPosition]
        val selectedClassic =
            classicChoices[findViewById<Spinner>(R.id.classicDeviceSpinner).selectedItemPosition]
        val selectedUsb =
            usbChoices[findViewById<Spinner>(R.id.usbDeviceSpinner).selectedItemPosition]
        val usbBaud = baudRates[findViewById<Spinner>(R.id.usbBaudSpinner).selectedItemPosition]
        val next = ObdConnectionConfig(
            mode = mode,
            wifiHost = host,
            wifiPort = port,
            classicBluetoothAddress = selectedClassic.address,
            classicBluetoothName = selectedClassic.name,
            usbDeviceName = selectedUsb.deviceName,
            usbDeviceLabel = selectedUsb.label,
            usbBaudRate = usbBaud,
            connectOnLaunch = findViewById<Switch>(R.id.connectOnLaunchSwitch).isChecked,
            openDashboardAfterConnect = findViewById<Switch>(R.id.openDashboardSwitch).isChecked,
            workInBackground = findViewById<Switch>(R.id.workBackgroundSwitch).isChecked,
            requestSleepLock = findViewById<Switch>(R.id.sleepLockSwitch).isChecked,
            showConnectionNotification = findViewById<Switch>(R.id.notificationSwitch).isChecked,
            reconnectMinutes = reconnectMinutes,
            ecu = current.ecu
        )
        val error = EcuSettingsValidator.validate(next)
        if (error != null) {
            AppLogger.warn("settings", "Adapter settings validation failed: $error")
            toast(error)
            return
        }
        ObdConnectionPreferences.save(this, next)
        requestUsbPermissionIfNeeded(selectedUsb.deviceName)
        AppLogger.info(
            "settings",
            "Adapter settings saved mode=${next.mode} classicSelected=${next.classicBluetoothAddress.isNotBlank()} usbSelected=${next.usbDeviceName.isNotBlank()} reconnect=${next.reconnectMinutes}"
        )
        if (next.showConnectionNotification &&
            Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_POST_NOTIFICATIONS)
        }
        findViewById<TextView>(R.id.classicBluetoothNote).visibility = View.GONE
        toast("Adapter settings saved.")
    }

    private fun requestUsbPermissionIfNeeded(deviceName: String) {
        if (deviceName.isBlank()) return
        val usbManager = getSystemService(USB_SERVICE) as UsbManager
        val device = usbManager.deviceList.values.firstOrNull { it.deviceName == deviceName } ?: return
        if (usbManager.hasPermission(device)) return
        val intent = PendingIntent.getBroadcast(
            this,
            REQUEST_USB_PERMISSION,
            Intent(ACTION_USB_PERMISSION).setPackage(packageName),
            PendingIntent.FLAG_IMMUTABLE
        )
        usbManager.requestPermission(device, intent)
        AppLogger.info("settings", "USB permission requested device=${device.label()}")
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            REQUEST_BLUETOOTH_CONNECT -> {
                if (grantResults.isNotEmpty() &&
                    grantResults.all { it == PackageManager.PERMISSION_GRANTED }
                ) {
                    loadClassicDevices()
                    load()
                }
            }
            REQUEST_POST_NOTIFICATIONS -> Unit
        }
    }

    private fun exportLog() {
        startActivityForResult(
            Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, "adapter-log.txt"),
            REQUEST_EXPORT_LOG
        )
    }

    private fun saveConfigFile() {
        save()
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

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_EXPORT_LOG && resultCode == Activity.RESULT_OK) {
            data?.data?.let(::writeLog)
        } else if (requestCode == REQUEST_EXPORT_CONFIG && resultCode == Activity.RESULT_OK) {
            data?.data?.let(::writeConfig)
        } else if (requestCode == REQUEST_IMPORT_CONFIG && resultCode == Activity.RESULT_OK) {
            data?.data?.let(::readConfig)
        }
    }

    private fun writeLog(uri: Uri) {
        runCatching {
            contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(ElmAdapterLog.exportText().toByteArray(Charsets.UTF_8))
            } ?: error("Unable to open log file.")
        }.onSuccess {
            AppLogger.info("settings", "Adapter log exported")
            toast("Adapter log exported.")
        }.onFailure {
            AppLogger.error("settings", "Adapter log export failed", it)
            toast(it.message ?: "Unable to export log.")
        }
    }

    private fun writeConfig(uri: Uri) {
        val config = ObdConnectionPreferences.load(this)
        runCatching {
            contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(ObdConfigCodec.encode(config).toString(2).toByteArray(Charsets.UTF_8))
            } ?: error("Unable to open config file.")
        }.onSuccess {
            toast("Config file saved.")
        }.onFailure {
            AppLogger.error("settings", "Config export failed", it)
            toast(it.message ?: "Unable to save config.")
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
            loadClassicDevices()
            loadUsbDevices()
            load()
            toast("Config loaded.")
        }.onFailure {
            AppLogger.error("settings", "Config import failed", it)
            toast(it.message ?: "Unable to load config.")
        }
    }

    private fun toast(message: String) =
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    companion object {
        private const val REQUEST_EXPORT_LOG = 771
        private const val REQUEST_BLUETOOTH_CONNECT = 772
        private const val REQUEST_POST_NOTIFICATIONS = 773
        private const val REQUEST_USB_PERMISSION = 774
        private const val REQUEST_EXPORT_CONFIG = 775
        private const val REQUEST_IMPORT_CONFIG = 776
        private const val ACTION_USB_PERMISSION = "com.openicar.diagnostic.USB_PERMISSION"
    }
}
