package com.openicar.diagnostic.ui

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.BleDeviceCandidate
import com.openicar.diagnostic.obd.BleElmSelector
import com.openicar.diagnostic.obd.BluetoothLeElmTransport
import com.openicar.diagnostic.obd.ElmTransport
import com.openicar.diagnostic.obd.ObdConnectionMode
import com.openicar.diagnostic.obd.ObdConnectionManager
import com.openicar.diagnostic.obd.ObdConnectionPreferences
import com.openicar.diagnostic.obd.ObdSession
import com.openicar.diagnostic.obd.VehicleIdentity
import com.openicar.diagnostic.obd.WifiElmTransport
import java.util.UUID

class VehicleDetectionActivity : InsetAwareActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private val scanResults = linkedMapOf<String, ScanResult>()
    private var attempting = false
    private var activeSession: ObdSession? = null
    private var bluetoothAdapter: BluetoothAdapter? = null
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
        bluetoothAdapter =
            (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter
        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }
        findViewById<Button>(R.id.retryButton).setOnClickListener { startDetection() }
        findViewById<Button>(R.id.manualSelectButton).setOnClickListener {
            startActivity(Intent(this, VehicleSelectionActivity::class.java))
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

    private fun startDetection() {
        if (connectionDeadlineAt == 0L) {
            connectionDeadlineAt = SystemClock.elapsedRealtime() + CONNECTION_LIMIT_MILLIS
        }
        scheduleConnectionDeadline()
        if (attempting) return
        findViewById<View>(R.id.vehiclePanel).visibility = View.GONE
        val config = ObdConnectionPreferences.load(this)
        when (config.mode) {
            ObdConnectionMode.WIFI -> connect(
                WifiElmTransport(config.wifiHost, config.wifiPort),
                "Connecting to Wi-Fi adapter"
            )
            ObdConnectionMode.BLUETOOTH_LE -> startBleScan()
            ObdConnectionMode.AUTOMATIC -> {
                setStatus(
                    "Searching for OBD adapter",
                    "Checking ${config.wifiHost}:${config.wifiPort}, then Bluetooth LE."
                )
                attempting = true
                Thread {
                    val wifi = WifiElmTransport(config.wifiHost, config.wifiPort, 2_000)
                    val connected = runCatching { connectBlocking(wifi) }.getOrNull()
                    if (connected != null) {
                        showConnected(connected)
                    } else {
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
        Thread {
            runCatching { connectBlocking(transport) }
                .onSuccess(::showConnected)
                .onFailure { error ->
                    transport.close()
                    runOnUiThread {
                        attempting = false
                        setStatus(
                            "Adapter connection failed",
                            error.message ?: "The adapter did not complete the ELM327 handshake."
                        )
                    }
                }
        }.start()
    }

    private fun connectBlocking(transport: ElmTransport): ConnectionResult {
        val session = ObdSession(transport)
        val adapterInfo = session.connect()
        val identity = session.identifyVehicle()
        activeSession = session
        return ConnectionResult(transport.endpoint, adapterInfo.identity, identity)
    }

    @SuppressLint("MissingPermission")
    private fun startBleScan() {
        if (!hasBluetoothPermissions()) {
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
                ObdConnectionManager.attach(
                    it,
                    result.endpoint,
                    result.adapterIdentity,
                    result.identity
                )
                activeSession = null
            }
            attempting = false
            findViewById<ProgressBar>(R.id.progressBar).visibility = View.GONE
            val identity = result.identity
            if (identity == null) {
                setStatus(
                    "Adapter connected",
                    "${result.adapterIdentity} at ${result.endpoint}. " +
                        "The vehicle did not return a readable VIN; manual selection is available."
                )
            } else {
                setStatus("Vehicle identified", "${identity.manufacturer} detected automatically.")
                findViewById<View>(R.id.vehiclePanel).visibility = View.VISIBLE
                findViewById<TextView>(R.id.vehicleNameText).text = identity.manufacturer
                findViewById<TextView>(R.id.vinText).text = "VIN ${identity.vin}"
            }
            handler.removeCallbacks(connectionDeadline)
            handler.postDelayed({ openDashboard(connectionFailed = false) }, 900)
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
        }
    }

    private data class ConnectionResult(
        val endpoint: String,
        val adapterIdentity: String,
        val identity: VehicleIdentity?
    )

    companion object {
        private const val REQUEST_BLUETOOTH = 811
        private const val BLE_SCAN_MILLIS = 8_000L
        private const val CONNECTION_LIMIT_MILLIS = 30_000L
    }
}
