package com.openicar.diagnostic.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import com.openicar.diagnostic.AppLogger
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.BleDeviceCandidate
import com.openicar.diagnostic.obd.BleElmSelector
import com.openicar.diagnostic.obd.BluetoothClassicElmTransport
import com.openicar.diagnostic.obd.BluetoothLeElmTransport
import com.openicar.diagnostic.obd.ConnectionStatusNotifier
import com.openicar.diagnostic.obd.ElmTransport
import com.openicar.diagnostic.obd.ObdConnectionMode
import com.openicar.diagnostic.obd.ObdConnectionManager
import com.openicar.diagnostic.obd.ObdConnectionPreferences
import com.openicar.diagnostic.obd.ObdSession
import com.openicar.diagnostic.obd.UsbElmTransport
import com.openicar.diagnostic.obd.VehicleIdentity
import com.openicar.diagnostic.obd.WifiElmTransport
import com.openicar.diagnostic.obd.label
import com.hoho.android.usbserial.driver.UsbSerialProber
import java.util.UUID

class VehicleDetectionActivity : InsetAwareActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private val scanResults = linkedMapOf<String, ScanResult>()
    private var attempting = false
    private var activeSession: ObdSession? = null
    private var bluetoothAdapter: BluetoothAdapter? = null
    private var pendingUsbDeviceName: String? = null
    private var connectionDeadlineAt = 0L
    private val connectionDeadline = Runnable {
        if (!isFinishing) openDashboard(connectionFailed = true)
    }
    private val finishBleScan = Runnable {
        stopBleScan()
        val best = selectBestBleDevice()
        if (best == null) {
            attempting = false
            setStatus(
                "No Bluetooth OBD adapter found",
                "Waiting until the 30-second limit. You can also use manual selection."
            )
        } else {
            attempting = false
            connect(BluetoothLeElmTransport(this, best), "Connecting to ${best.name ?: "BLE adapter"}")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_vehicle_detection)
        AppLogger.info("screen", "Vehicle detection opened")
        bluetoothAdapter =
            (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter
        registerUsbReceiver()
        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }
        findViewById<Button>(R.id.retryButton).setOnClickListener { startDetection() }
        findViewById<Button>(R.id.manualSelectButton).setOnClickListener {
            startActivity(Intent(this, VehicleSelectionActivity::class.java))
        }
        findViewById<Button>(R.id.ecuSettingsButton).setOnClickListener {
            startActivity(Intent(this, EcuConnectionSettingsActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        startDetection()
    }

    override fun onPause() {
        stopBleScan()
        handler.removeCallbacks(connectionDeadline)
        activeSession?.close()
        activeSession = null
        super.onPause()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(usbPermissionReceiver) }
        super.onDestroy()
    }

    private fun startDetection() {
        if (connectionDeadlineAt == 0L) {
            connectionDeadlineAt = SystemClock.elapsedRealtime() + CONNECTION_LIMIT_MILLIS
        }
        scheduleConnectionDeadline()
        if (attempting) return
        findViewById<View>(R.id.vehiclePanel).visibility = View.GONE
        val config = ObdConnectionPreferences.load(this)
        AppLogger.info("connection", "Detection started mode=${config.mode}")
        when (config.mode) {
            ObdConnectionMode.WIFI -> connect(
                WifiElmTransport(config.wifiHost, config.wifiPort),
                "Connecting to Wi-Fi adapter"
            )
            ObdConnectionMode.BLUETOOTH -> connectClassicBluetooth()
            ObdConnectionMode.BLUETOOTH_LE -> startBleScan()
            ObdConnectionMode.USB -> connectUsb()
            ObdConnectionMode.AUTOMATIC -> {
                setStatus(
                    "Searching for OBD adapter",
                    "Checking ${config.wifiHost}:${config.wifiPort}, USB, paired Bluetooth, then Bluetooth LE."
                )
                attempting = true
                Thread {
                    val wifi = WifiElmTransport(config.wifiHost, config.wifiPort, 2_000)
                    val connected = runCatching { connectBlocking(wifi) }.getOrNull()
                    if (connected != null) {
                        showConnected(connected)
                    } else {
                        val usb = connectUsbBlocking(config.usbDeviceName, config.usbBaudRate)
                        if (usb != null) {
                            showConnected(usb)
                            return@Thread
                        }
                        val classic = connectClassicBlocking(config.classicBluetoothAddress)
                        if (classic != null) {
                            showConnected(classic)
                            return@Thread
                        }
                        runOnUiThread {
                            attempting = false
                            startBleScan()
                        }
                    }
                }.start()
            }
        }
    }

    private fun connect(transport: ElmTransport, title: String) {
        if (attempting) return
        attempting = true
        setStatus(title, "Initializing ELM327 and requesting vehicle identity.")
        AppLogger.info("connection", "Connecting transport=${transport::class.simpleName} endpoint=${transport.endpoint}")
        Thread {
            runCatching { connectBlocking(transport) }
                .onSuccess(::showConnected)
                .onFailure { error ->
                    AppLogger.error("connection", "Connection failed endpoint=${transport.endpoint}", error)
                    transport.close()
                    runOnUiThread {
                        attempting = false
                        maybeNotify("Adapter connection failed", error.message ?: transport.endpoint)
                        setStatus(
                            "Adapter connection failed",
                            error.message ?: "The adapter did not complete the ELM327 handshake."
                        )
                    }
                }
        }.start()
    }

    private fun connectClassicBluetooth() {
        val config = ObdConnectionPreferences.load(this)
        if (!hasBluetoothPermissions()) {
            AppLogger.warn("permission", "Bluetooth permission missing for Classic connection")
            requestBluetoothPermissions()
            return
        }
        if (config.classicBluetoothAddress.isBlank()) {
            attempting = false
            setStatus(
                "No Bluetooth adapter selected",
                "Open adapter settings and choose a paired Bluetooth OBDII device."
            )
            AppLogger.warn("connection", "Bluetooth Classic selected without paired device")
            return
        }
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            attempting = false
            setStatus("Bluetooth is off", "Enable Bluetooth or choose Wi-Fi/manual selection.")
            return
        }
        connect(
            BluetoothClassicElmTransport(adapter, config.classicBluetoothAddress),
            "Connecting to ${config.classicBluetoothName.ifBlank { "Bluetooth adapter" }}"
        )
    }

    private fun connectUsb() {
        val config = ObdConnectionPreferences.load(this)
        val deviceName = resolveUsbDeviceName(config.usbDeviceName)
        if (deviceName == null) {
            attempting = false
            setStatus(
                "No USB adapter found",
                "Plug in a wired ELM327 adapter, then choose USB / Wired in adapter settings."
            )
            return
        }
        val usbManager = getSystemService(USB_SERVICE) as UsbManager
        val device = usbManager.deviceList.values.firstOrNull { it.deviceName == deviceName }
        if (device != null && !usbManager.hasPermission(device)) {
            attempting = false
            pendingUsbDeviceName = deviceName
            usbManager.requestPermission(
                device,
                PendingIntent.getBroadcast(
                    this,
                    REQUEST_USB_PERMISSION,
                    Intent(ACTION_USB_PERMISSION).setPackage(packageName),
                    PendingIntent.FLAG_IMMUTABLE
                )
            )
            setStatus("USB permission required", "Approve access to ${device.label()} to connect.")
            AppLogger.info("permission", "USB permission requested device=${device.label()}")
            return
        }
        connect(
            UsbElmTransport(this, deviceName, config.usbBaudRate),
            "Connecting to ${config.usbDeviceLabel.ifBlank { "USB adapter" }}"
        )
    }

    private fun connectBlocking(transport: ElmTransport): ConnectionResult {
        val config = ObdConnectionPreferences.load(this)
        val session = ObdSession(transport, config)
        val adapterInfo = session.connect()
        val identity = session.identifyVehicle()
        activeSession = session
        return ConnectionResult(transport.endpoint, adapterInfo.identity, identity)
    }

    private fun connectClassicBlocking(address: String): ConnectionResult? {
        if (address.isBlank() || !hasBluetoothPermissions()) return null
        val adapter = bluetoothAdapter ?: return null
        if (!adapter.isEnabled) return null
        return runCatching {
            connectBlocking(BluetoothClassicElmTransport(adapter, address))
        }.getOrNull()
    }

    private fun connectUsbBlocking(deviceName: String, baudRate: Int): ConnectionResult? {
        val resolved = resolveUsbDeviceName(deviceName) ?: return null
        val usbManager = getSystemService(USB_SERVICE) as UsbManager
        val device = usbManager.deviceList.values.firstOrNull { it.deviceName == resolved } ?: return null
        if (!usbManager.hasPermission(device)) return null
        return runCatching {
            connectBlocking(UsbElmTransport(this, resolved, baudRate))
        }.getOrNull()
    }

    private fun resolveUsbDeviceName(savedDeviceName: String): String? {
        val usbManager = getSystemService(USB_SERVICE) as UsbManager
        val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)
        return drivers.firstOrNull { it.device.deviceName == savedDeviceName }?.device?.deviceName
            ?: drivers.firstOrNull()?.device?.deviceName
    }

    @SuppressLint("MissingPermission")
    private fun startBleScan() {
        if (!hasBluetoothPermissions()) {
            AppLogger.warn("permission", "Bluetooth permission missing for BLE scan")
            requestBluetoothPermissions()
            return
        }
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            setStatus("Bluetooth is off", "Enable Bluetooth or choose Wi-Fi/manual selection.")
            return
        }
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            setStatus("Bluetooth LE unavailable", "This device cannot scan for BLE adapters.")
            return
        }
        attempting = true
        scanResults.clear()
        setStatus("Scanning for Bluetooth OBD adapter", "Looking for ELM327-compatible BLE services.")
        AppLogger.info("connection", "BLE scan started")
        scanner.startScan(scanCallback)
        handler.postDelayed(finishBleScan, BLE_SCAN_MILLIS)
    }

    @SuppressLint("MissingPermission")
    private fun stopBleScan() {
        if (hasBluetoothPermissions()) {
            runCatching { bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallback) }
        }
        handler.removeCallbacks(finishBleScan)
    }

    @SuppressLint("MissingPermission")
    private fun selectBestBleDevice(): BluetoothDevice? {
        val candidates = scanResults.values.map { result ->
            BleDeviceCandidate(
                result.device.address,
                result.device.name ?: result.scanRecord?.deviceName,
                result.scanRecord?.serviceUuids
                    ?.map { UUID.fromString(it.uuid.toString()) }
                    ?.toSet()
                    .orEmpty(),
                result.rssi
            )
        }
        val selected = BleElmSelector.rank(candidates).firstOrNull(BleElmSelector::isLikelyElm)
        return selected?.let { scanResults[it.address]?.device }
    }

    private fun showConnected(result: ConnectionResult) {
        runOnUiThread {
            activeSession?.let {
                val config = ObdConnectionPreferences.load(this)
                ObdConnectionManager.attach(
                    it,
                    result.endpoint,
                    result.adapterIdentity,
                    result.identity,
                    this,
                    config
                )
                activeSession = null
            }
            attempting = false
            findViewById<ProgressBar>(R.id.progressBar).visibility = View.GONE
            val identity = result.identity
            maybeNotify("Adapter connected", "${result.adapterIdentity} at ${result.endpoint}")
            if (identity == null) {
                AppLogger.info("connection", "Adapter connected without vehicle identity endpoint=${result.endpoint}")
                setStatus(
                    "Adapter connected",
                    "${result.adapterIdentity} at ${result.endpoint}. " +
                        "The vehicle did not return a readable VIN; manual selection is available."
                )
            } else {
                AppLogger.info("connection", "Vehicle identified manufacturer=${identity.manufacturer}")
                setStatus("Vehicle identified", "${identity.manufacturer} detected automatically.")
                findViewById<View>(R.id.vehiclePanel).visibility = View.VISIBLE
                findViewById<TextView>(R.id.vehicleNameText).text = identity.manufacturer
                findViewById<TextView>(R.id.vinText).text = "VIN ${identity.vin}"
            }
            handler.removeCallbacks(connectionDeadline)
            if (ObdConnectionPreferences.load(this).openDashboardAfterConnect) {
                handler.postDelayed({ openDashboard(connectionFailed = false) }, 900)
            }
        }
    }

    private fun openDashboard(connectionFailed: Boolean) {
        handler.removeCallbacks(connectionDeadline)
        connectionDeadlineAt = 0L
        startActivity(
            Intent(this, VehicleDashboardActivity::class.java)
                .putExtra(VehicleDashboardActivity.EXTRA_CONNECTION_FAILED, connectionFailed)
        )
        finish()
    }

    private fun scheduleConnectionDeadline() {
        handler.removeCallbacks(connectionDeadline)
        val remaining = connectionDeadlineAt - SystemClock.elapsedRealtime()
        if (remaining <= 0L) {
            handler.post(connectionDeadline)
        } else {
            handler.postDelayed(connectionDeadline, remaining)
        }
    }

    private fun setStatus(title: String, detail: String) {
        findViewById<ProgressBar>(R.id.progressBar).visibility = View.VISIBLE
        findViewById<TextView>(R.id.statusTitle).text = title
        findViewById<TextView>(R.id.statusDetail).text = detail
        AppLogger.debug("status", "$title - $detail")
    }

    private fun maybeNotify(title: String, detail: String) {
        if (ObdConnectionPreferences.load(this).showConnectionNotification) {
            ConnectionStatusNotifier.show(this, title, detail)
        }
    }

    private fun hasBluetoothPermissions(): Boolean {
        val permissions = if (Build.VERSION.SDK_INT >= 31) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return permissions.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    }

    private fun requestBluetoothPermissions() {
        val permissions = if (Build.VERSION.SDK_INT >= 31) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        requestPermissions(permissions, REQUEST_BLUETOOTH)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_BLUETOOTH) {
            if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                startBleScan()
            } else {
                setStatus(
                    "Bluetooth permission required",
                    "Allow nearby-device access, choose Wi-Fi, or use manual vehicle selection."
                )
                AppLogger.warn("permission", "Bluetooth permission denied")
            }
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            scanResults[result.device.address] = result
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach { scanResults[it.device.address] = it }
        }

        override fun onScanFailed(errorCode: Int) {
            attempting = false
            setStatus("Bluetooth scan failed", "Android scan error $errorCode.")
            AppLogger.warn("connection", "BLE scan failed code=$errorCode")
        }
    }

    private fun registerUsbReceiver() {
        val filter = IntentFilter(ACTION_USB_PERMISSION)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(usbPermissionReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(usbPermissionReceiver, filter)
        }
    }

    private val usbPermissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != ACTION_USB_PERMISSION) return
            val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
            AppLogger.info("permission", "USB permission result granted=$granted")
            if (granted) {
                pendingUsbDeviceName = null
                connectUsb()
            } else {
                setStatus("USB permission denied", "USB adapter access is required for wired connection.")
            }
        }
    }

    private data class ConnectionResult(
        val endpoint: String,
        val adapterIdentity: String,
        val identity: VehicleIdentity?
    )

    companion object {
        private const val REQUEST_BLUETOOTH = 811
        private const val REQUEST_USB_PERMISSION = 812
        private const val ACTION_USB_PERMISSION = "com.openicar.diagnostic.USB_PERMISSION"
        private const val BLE_SCAN_MILLIS = 8_000L
        private const val CONNECTION_LIMIT_MILLIS = 30_000L
    }
}
