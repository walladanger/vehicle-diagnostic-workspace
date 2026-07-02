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
import com.openicar.diagnostic.obd.ElmHandshakePhase
import com.openicar.diagnostic.obd.ElmTransport
import com.openicar.diagnostic.obd.ObdConnectionConfig
import com.openicar.diagnostic.obd.ObdConnectionMode
import com.openicar.diagnostic.ui.widget.NightingaleProgressView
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
    private var bleFallbackChain: List<ObdConnectionMode> = emptyList()
    private var connectionDeadlineAt = 0L
    private val connectionDeadline = Runnable {
        if (!isFinishing) openDashboard(connectionFailed = true)
    }
    private val finishBleScan = Runnable {
        stopBleScan()
        val best = selectBestBleDevice()
        if (best != null) {
            bleFallbackChain = emptyList()
            attempting = false
            connect(BluetoothLeElmTransport(this, best), "Connecting to ${best.name ?: "BLE adapter"}")
            return@Runnable
        }
        val remainder = bleFallbackChain
        bleFallbackChain = emptyList()
        attempting = false
        if (remainder.isNotEmpty()) {
            attemptChain(ObdConnectionPreferences.load(this), remainder)
        } else {
            setStatus(
                "No adapter connected",
                "Every transport in the chain came back empty. Check the adapter power, " +
                    "pairing, and ignition, then tap Check again."
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_vehicle_detection)
        AppLogger.info("screen", "Vehicle detection opened")
        bluetoothAdapter =
            (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter
        registerUsbReceiver()
        findViewById<NightingaleProgressView>(R.id.nightingaleProgress)
            .setPhases(NightingaleProgressView.DEFAULT_BLUETOOTH_PHASES)
        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }
        findViewById<Button>(R.id.retryButton).setOnClickListener { startDetection() }
        findViewById<Button>(R.id.manualSelectButton).setOnClickListener {
            startActivity(Intent(this, VehicleSelectionActivity::class.java))
        }
        findViewById<Button>(R.id.ecuSettingsButton).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        startDetection()
    }

    override fun onPause() {
        stopBleScan()
        handler.removeCallbacks(connectionDeadline)
        bleFallbackChain = emptyList()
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
        applyModeChrome(config)
        AppLogger.info("connection", "Detection started mode=${config.mode}")

        // CRITICAL: any chain that includes a Bluetooth transport needs runtime
        // Bluetooth permission. On a fresh install these are not granted, so if we
        // don't prompt here the whole chain silently skips BT/BLE and connects to
        // nothing. Request the permission before running the chain and resume after.
        val chainUsesBluetooth = config.mode != ObdConnectionMode.WIFI &&
            config.mode != ObdConnectionMode.USB
        if (chainUsesBluetooth && !hasBluetoothPermissions()) {
            AppLogger.warn("permission", "Bluetooth permission missing - prompting before connect")
            setStatus("Bluetooth permission needed", "Allow nearby-device access so the app can reach the adapter.")
            requestBluetoothPermissions()
            return
        }
        // If the user picked USB and the adapter needs a permission grant, run the
        // interactive permission flow before entering the chain.
        if (config.mode == ObdConnectionMode.USB && usbNeedsPermission(config.usbDeviceName)) {
            connectUsb()
            return
        }
        attemptChain(config, buildAttemptChain(config.mode))
    }

    /**
     * The selected transport always goes FIRST; the rest of the standard order
     * (USB -> paired Bluetooth -> Bluetooth LE -> Wi-Fi) follows as fallback.
     * AUTOMATIC uses the standard order unchanged.
     */
    private fun buildAttemptChain(selected: ObdConnectionMode): List<ObdConnectionMode> {
        val defaultOrder = listOf(
            ObdConnectionMode.USB,
            ObdConnectionMode.BLUETOOTH,
            ObdConnectionMode.BLUETOOTH_LE,
            ObdConnectionMode.WIFI
        )
        return if (selected == ObdConnectionMode.AUTOMATIC) {
            defaultOrder
        } else {
            listOf(selected) + defaultOrder.filter { it != selected }
        }
    }

    private fun modeLabel(mode: ObdConnectionMode): String = when (mode) {
        ObdConnectionMode.USB -> "USB"
        ObdConnectionMode.BLUETOOTH -> "Bluetooth"
        ObdConnectionMode.BLUETOOTH_LE -> "Bluetooth LE"
        ObdConnectionMode.WIFI -> "Wi-Fi"
        ObdConnectionMode.AUTOMATIC -> "Automatic"
    }

    private fun attemptChain(config: ObdConnectionConfig, chain: List<ObdConnectionMode>) {
        if (attempting || chain.isEmpty()) return
        val btReady = hasBluetoothPermissions() && bluetoothAdapter?.isEnabled == true
        setStatus(
            "Searching for OBD adapter",
            "Trying ${chain.joinToString(" → ") { modeLabel(it) }}."
        )
        attempting = true
        Thread {
            for ((index, mode) in chain.withIndex()) {
                runOnUiThread {
                    findViewById<TextView>(R.id.phaseLabel).text =
                        "Attempting ${modeLabel(mode)} (${index + 1} of ${chain.size})"
                }
                when (mode) {
                    ObdConnectionMode.USB -> {
                        val resolvedUsb = resolveUsbDeviceName(config.usbDeviceName)
                        when {
                            resolvedUsb == null ->
                                AppLogger.info("connection", "USB skipped: no USB serial adapter detected (check the OTG cable and that the adapter is an ELM327 serial type)")
                            usbNeedsPermission(config.usbDeviceName) -> {
                                // Detected but not yet authorized. Prompt on the UI thread;
                                // the permission-granted receiver restarts the connect.
                                AppLogger.info("connection", "USB detected but needs permission - prompting")
                                runOnUiThread { attempting = false; connectUsb() }
                                return@Thread
                            }
                            else -> {
                                AppLogger.info("connection", "USB connecting to $resolvedUsb")
                                val usb = connectUsbBlocking(config.usbDeviceName, config.usbBaudRate)
                                if (usb != null) {
                                    showConnected(usb)
                                    return@Thread
                                }
                                AppLogger.warn("connection", "USB opened but adapter did not answer (see adapter log)")
                            }
                        }
                    }
                    ObdConnectionMode.BLUETOOTH -> {
                        when {
                            !btReady ->
                                AppLogger.info("connection", "Bluetooth skipped: permission missing or Bluetooth off")
                            config.classicBluetoothAddress.isBlank() ->
                                AppLogger.info("connection", "Bluetooth skipped: no paired device selected in Settings")
                            else -> {
                                AppLogger.info("connection", "Bluetooth Classic connecting to ${config.classicBluetoothAddress}")
                                val classic = connectClassicBlocking(config.classicBluetoothAddress)
                                if (classic != null) {
                                    showConnected(classic)
                                    return@Thread
                                }
                                AppLogger.warn("connection", "Bluetooth Classic attempt failed")
                            }
                        }
                    }
                    ObdConnectionMode.BLUETOOTH_LE -> {
                        if (btReady) {
                            // BLE scanning is asynchronous; hand the remainder of the chain
                            // to the scan-finished callback and leave this thread.
                            AppLogger.info("connection", "Bluetooth LE scan starting")
                            val remainder = chain.drop(index + 1)
                            runOnUiThread {
                                attempting = false
                                bleFallbackChain = remainder
                                startBleScan()
                            }
                            return@Thread
                        }
                        AppLogger.info("connection", "Bluetooth LE skipped: permission missing or Bluetooth off")
                    }
                    ObdConnectionMode.WIFI -> {
                        AppLogger.info("connection", "Wi-Fi connecting to ${config.wifiHost}:${config.wifiPort}")
                        val wifi = runCatching {
                            connectBlocking(WifiElmTransport(config.wifiHost, config.wifiPort, 2_000))
                        }.getOrNull()
                        if (wifi != null) {
                            showConnected(wifi)
                            return@Thread
                        }
                        AppLogger.info("connection", "Wi-Fi attempt failed (no adapter at that address)")
                    }
                    ObdConnectionMode.AUTOMATIC -> Unit
                }
            }
            runOnUiThread {
                attempting = false
                resetProgress()
                setStatus(
                    "No adapter connected",
                    "Tried ${chain.joinToString(", ") { modeLabel(it) }} without an answer. " +
                        "Check adapter power, pairing (PIN 1234/0000), and the ignition, " +
                        "then tap Check again."
                )
            }
        }.start()
    }

    private fun usbNeedsPermission(savedDeviceName: String): Boolean {
        val resolved = resolveUsbDeviceName(savedDeviceName) ?: return false
        val usbManager = getSystemService(USB_SERVICE) as UsbManager
        val device = usbManager.deviceList.values.firstOrNull { it.deviceName == resolved }
            ?: return false
        return !usbManager.hasPermission(device)
    }

    private fun connect(transport: ElmTransport, title: String, detail: String? = null) {
        if (attempting) return
        attempting = true
        setStatus(
            title,
            detail ?: "Initializing ELM327 over ${transport.transportLabel} and reading vehicle identity."
        )
        AppLogger.info("connection", "Connecting transport=${transport::class.simpleName} endpoint=${transport.endpoint}")
        Thread {
            runCatching { connectBlocking(transport) }
                .onSuccess(::showConnected)
                .onFailure { error ->
                    AppLogger.error("connection", "Connection failed endpoint=${transport.endpoint}", error)
                    transport.close()
                    runOnUiThread {
                        attempting = false
                        resetProgress()
                        val friendly = friendlyFailureDetail(transport, error)
                        maybeNotify("Adapter connection failed", error.message ?: transport.endpoint)
                        setStatus("Adapter connection failed", friendly)
                    }
                }
        }.start()
    }

    private fun applyModeChrome(config: ObdConnectionConfig) {
        val (title, chip) = when (config.mode) {
            ObdConnectionMode.WIFI -> "Wi-Fi adapter" to "Wi-Fi · ${config.wifiHost}:${config.wifiPort}"
            ObdConnectionMode.BLUETOOTH -> "Bluetooth adapter" to "Bluetooth · ${config.classicBluetoothName.ifBlank { "select paired device" }}"
            ObdConnectionMode.BLUETOOTH_LE -> "Bluetooth LE adapter" to "Bluetooth LE scan"
            ObdConnectionMode.USB -> "USB adapter" to "USB · ${config.usbDeviceLabel.ifBlank { "wired serial" }}"
            ObdConnectionMode.AUTOMATIC -> "Adapter detection" to "Automatic"
        }
        findViewById<TextView>(R.id.screenTitle).text = title
        findViewById<TextView>(R.id.modeChip).text = chip
    }

    private fun friendlyFailureDetail(transport: ElmTransport, error: Throwable): String {
        val raw = error.message.orEmpty()
        val plain = when {
            "UNABLE_TO_CONNECT" in raw || "UNABLE TO CONNECT" in raw ->
                "The car's ECU did not answer. Turn the ignition to ON (or start the engine) and check the OBD-II plug is fully seated."
            "NO_DATA" in raw || "NO DATA" in raw ->
                "The adapter is connected but the ECU returned no data. The bus may be asleep — switch the ignition on and try again."
            "BUS_INIT" in raw ->
                "The OBD-II bus failed to initialize. Make sure the ignition is on and try Check again in a few seconds."
            "CAN_ERROR" in raw ->
                "The CAN bus reported an error. Re-seat the adapter and confirm the ignition is on."
            "STOPPED" in raw ->
                "The adapter aborted the last command. Wait a moment and try Check again."
            "link dropped" in raw || "remote closed" in raw ->
                "The Bluetooth connection dropped. Re-seat the adapter or toggle Bluetooth off and on."
            "timed out waiting for prompt" in raw ->
                "The adapter stopped responding. Power-cycle the dongle (unplug for 5 seconds) and try Check again."
            raw.isBlank() -> "The adapter did not complete the ELM327 handshake."
            else -> raw
        }
        val hint = when (transport.transportLabel) {
            "Bluetooth" -> "Confirm the adapter is paired (PIN 1234 or 0000), the ignition is on, and the OBD-II plug is fully seated."
            "Bluetooth LE" -> "BLE adapters are timing-sensitive. Toggle Bluetooth off/on and try Check again."
            "Wi-Fi" -> "Confirm the phone is joined to the adapter's hotspot and the IP/port match adapter settings."
            "USB" -> "Re-seat the USB-OTG cable and re-grant USB permission from the prompt."
            else -> "Open adapter settings to switch transport mode, or try manual vehicle selection."
        }
        return "$plain\n\n$hint"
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
            UsbElmTransport(this, deviceName, config.usbBaudRate, ::persistDetectedBaud),
            "Connecting to ${config.usbDeviceLabel.ifBlank { "USB adapter" }}"
        )
    }

    private fun persistDetectedBaud(baud: Int) {
        val current = ObdConnectionPreferences.load(this)
        ObdConnectionPreferences.save(this, current.copy(usbBaudRate = baud))
        AppLogger.info("connection", "USB baud auto-detected baud=$baud")
    }

    private fun connectBlocking(transport: ElmTransport): ConnectionResult {
        val config = ObdConnectionPreferences.load(this)
        val session = ObdSession(transport, config)
        val adapterInfo = session.connect { phase ->
            runOnUiThread { advanceProgressPhase(phase) }
        }
        val identity = session.identifyVehicle()
        runOnUiThread { completeProgress() }
        activeSession = session
        return ConnectionResult(transport.endpoint, adapterInfo.identity, identity)
    }

    private fun advanceProgressPhase(phase: ElmHandshakePhase) {
        val view = findViewById<NightingaleProgressView>(R.id.nightingaleProgress) ?: return
        val index = ElmHandshakePhase.values().indexOf(phase)
        view.setActive(index)
        findViewById<TextView>(R.id.phaseLabel).text = when (phase) {
            ElmHandshakePhase.PAIR -> "Step 1 of 6 — opening Bluetooth socket"
            ElmHandshakePhase.WAKE -> "Step 2 of 6 — waking the adapter"
            ElmHandshakePhase.RESET -> "Step 3 of 6 — resetting ELM327"
            ElmHandshakePhase.CONFIGURE -> "Step 4 of 6 — configuring ELM327"
            ElmHandshakePhase.PROBE -> "Step 5 of 6 — asking the car for supported PIDs"
            ElmHandshakePhase.IDENTIFY -> "Step 6 of 6 — reading VIN / vehicle identity"
        }
    }

    private fun completeProgress() {
        findViewById<NightingaleProgressView>(R.id.nightingaleProgress).setAllComplete()
        findViewById<TextView>(R.id.phaseLabel).text = "Ready"
    }

    private fun resetProgress() {
        findViewById<NightingaleProgressView>(R.id.nightingaleProgress).reset()
        findViewById<TextView>(R.id.phaseLabel).text = ""
    }

    private fun connectClassicBlocking(address: String): ConnectionResult? {
        if (address.isBlank() || !hasBluetoothPermissions()) return null
        val adapter = bluetoothAdapter ?: return null
        if (!adapter.isEnabled) return null
        val advanced = ObdConnectionPreferences.load(this).advanced
        return runCatching {
            connectBlocking(BluetoothClassicElmTransport(adapter, address, advanced))
        }.getOrNull()
    }

    private fun connectUsbBlocking(deviceName: String, baudRate: Int): ConnectionResult? {
        val resolved = resolveUsbDeviceName(deviceName) ?: return null
        val usbManager = getSystemService(USB_SERVICE) as UsbManager
        val device = usbManager.deviceList.values.firstOrNull { it.deviceName == resolved } ?: return null
        if (!usbManager.hasPermission(device)) return null
        return runCatching {
            connectBlocking(UsbElmTransport(this, resolved, baudRate, ::persistDetectedBaud))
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
                val saved = GarageRepository(this).autoSaveFromIdentity(identity)
                setStatus(
                    "Vehicle identified",
                    "${saved.displayName} saved to your garage. Open the garage to give it a custom name."
                )
                findViewById<View>(R.id.vehiclePanel).visibility = View.VISIBLE
                findViewById<TextView>(R.id.vehicleNameText).text = saved.displayName
                findViewById<TextView>(R.id.vinText).text = "VIN ${saved.vin}"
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
                AppLogger.info("permission", "Bluetooth permission granted - restarting detection")
                startDetection()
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
