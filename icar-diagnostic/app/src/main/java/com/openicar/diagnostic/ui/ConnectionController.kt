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
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.openicar.diagnostic.AppLogger
import com.openicar.diagnostic.obd.BleDeviceCandidate
import com.openicar.diagnostic.obd.BleElmSelector
import com.openicar.diagnostic.obd.BluetoothClassicElmTransport
import com.openicar.diagnostic.obd.BluetoothLeElmTransport
import com.openicar.diagnostic.obd.ConnectionStatusNotifier
import com.openicar.diagnostic.obd.ElmTransport
import com.openicar.diagnostic.obd.ObdConnectionConfig
import com.openicar.diagnostic.obd.ObdConnectionManager
import com.openicar.diagnostic.obd.ObdConnectionMode
import com.openicar.diagnostic.obd.ObdConnectionPreferences
import com.openicar.diagnostic.obd.ObdSession
import com.openicar.diagnostic.obd.UsbElmTransport
import com.openicar.diagnostic.obd.VehicleInfo
import com.openicar.diagnostic.obd.WifiElmTransport
import java.util.UUID

/**
 * All OBD connection logic, decoupled from any screen. The old full-screen
 * VehicleDetectionActivity used to own this; now the dashboard hosts a controller so
 * connection runs in the background and reports status into the car/hero panel while the
 * rest of the app stays usable.
 *
 * The controller also hands ObdConnectionManager a "reconnector" - a way to rebuild the
 * exact transport that just worked - so a dropped link is retried automatically instead
 * of ending the session. Only the user's Disconnect stops it.
 */
class ConnectionController(
    private val activity: AppCompatActivity,
    private val listener: Listener
) {
    interface Listener {
        /** A human-readable connection status for the hero panel. */
        fun onStatus(title: String, detail: String)
        /** Show/hide the panel's progress strip. */
        fun onBusy(busy: Boolean)
        /** A live adapter is attached to ObdConnectionManager. */
        fun onConnected()
        /** Every transport failed; connection gave up (until the user retries). */
        fun onFailed(friendly: String)
    }

    private val handler = Handler(Looper.getMainLooper())
    private val scanResults = linkedMapOf<String, ScanResult>()
    private var attempting = false
    private var activeSession: ObdSession? = null
    private var bluetoothAdapter: BluetoothAdapter? =
        (activity.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
    private var pendingUsbDeviceName: String? = null
    private var bleFallbackChain: List<ObdConnectionMode> = emptyList()
    private var lastBleDevice: BluetoothDevice? = null
    private var usbReceiverRegistered = false

    private val finishBleScan = Runnable {
        stopBleScan()
        val best = selectBestBleDevice()
        if (best != null) {
            bleFallbackChain = emptyList()
            attempting = false
            lastBleDevice = best
            connect(BluetoothLeElmTransport(activity, best), "Connecting", "Bluetooth LE ${best.name ?: "adapter"}")
            return@Runnable
        }
        val remainder = bleFallbackChain
        bleFallbackChain = emptyList()
        attempting = false
        if (remainder.isNotEmpty()) {
            attemptChain(ObdConnectionPreferences.load(activity), remainder)
        } else {
            fail("No adapter found. Check the adapter power, pairing, and ignition, then tap Connect.")
        }
    }

    // ------------------------------------------------------------------ lifecycle

    fun register() {
        if (usbReceiverRegistered) return
        val filter = IntentFilter(ACTION_USB_PERMISSION)
        if (Build.VERSION.SDK_INT >= 33) {
            activity.registerReceiver(usbPermissionReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            activity.registerReceiver(usbPermissionReceiver, filter)
        }
        usbReceiverRegistered = true
    }

    fun unregister() {
        stopBleScan()
        if (usbReceiverRegistered) {
            runCatching { activity.unregisterReceiver(usbPermissionReceiver) }
            usbReceiverRegistered = false
        }
    }

    // ------------------------------------------------------------------ start

    /** Begin (or restart) a connection attempt using the saved configuration. */
    fun start() {
        if (ObdConnectionManager.isConnected) {
            listener.onConnected()
            return
        }
        if (attempting) return
        val config = ObdConnectionPreferences.load(activity)
        AppLogger.info("connection", "Detection started mode=${config.mode}")

        val chainUsesBluetooth = config.mode != ObdConnectionMode.WIFI &&
            config.mode != ObdConnectionMode.USB
        if (chainUsesBluetooth && !hasBluetoothPermissions()) {
            AppLogger.warn("permission", "Bluetooth permission missing - prompting before connect")
            listener.onStatus("Bluetooth permission needed", "Allow nearby-device access so the app can reach the adapter.")
            requestBluetoothPermissions()
            return
        }
        if (config.mode == ObdConnectionMode.USB && usbNeedsPermission(config.usbDeviceName)) {
            connectUsb()
            return
        }
        attemptChain(config, buildAttemptChain(config.mode))
    }

    fun retry() = start()

    /**
     * The selected transport always goes FIRST; the rest of the standard order
     * (USB -> paired Bluetooth -> Bluetooth LE -> Wi-Fi) follows as fallback.
     */
    private fun buildAttemptChain(selected: ObdConnectionMode): List<ObdConnectionMode> {
        val defaultOrder = listOf(
            ObdConnectionMode.USB,
            ObdConnectionMode.BLUETOOTH,
            ObdConnectionMode.BLUETOOTH_LE,
            ObdConnectionMode.WIFI
        )
        return if (selected == ObdConnectionMode.AUTOMATIC) defaultOrder
        else listOf(selected) + defaultOrder.filter { it != selected }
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
        status("Searching for OBD adapter", "Trying ${chain.joinToString(" → ") { modeLabel(it) }}.")
        listener.onBusy(true)
        attempting = true
        Thread {
            for ((index, mode) in chain.withIndex()) {
                runOnUiThread { status("Connecting", "Attempting ${modeLabel(mode)} (${index + 1} of ${chain.size})") }
                when (mode) {
                    ObdConnectionMode.USB -> {
                        val resolvedUsb = resolveUsbDeviceName(config.usbDeviceName)
                        when {
                            resolvedUsb == null ->
                                AppLogger.info("connection", "USB skipped: no USB serial adapter detected (check the OTG cable and that the adapter is an ELM327 serial type)")
                            usbNeedsPermission(config.usbDeviceName) -> {
                                AppLogger.info("connection", "USB detected but needs permission - prompting")
                                runOnUiThread { attempting = false; connectUsb() }
                                return@Thread
                            }
                            else -> {
                                AppLogger.info("connection", "USB connecting to $resolvedUsb")
                                val usb = connectUsbBlocking(config.usbDeviceName, config.usbBaudRate)
                                if (usb != null) { showConnected(usb, ObdConnectionMode.USB); return@Thread }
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
                                if (classic != null) { showConnected(classic, ObdConnectionMode.BLUETOOTH); return@Thread }
                                AppLogger.warn("connection", "Bluetooth Classic attempt failed")
                            }
                        }
                    }
                    ObdConnectionMode.BLUETOOTH_LE -> {
                        if (btReady) {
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
                        if (wifi != null) { showConnected(wifi, ObdConnectionMode.WIFI); return@Thread }
                        AppLogger.info("connection", "Wi-Fi attempt failed (no adapter at that address)")
                    }
                    ObdConnectionMode.AUTOMATIC -> Unit
                }
            }
            runOnUiThread {
                attempting = false
                fail("Tried ${chain.joinToString(", ") { modeLabel(it) }} without an answer. " +
                    "Check adapter power, pairing (PIN 1234/0000), and the ignition, then tap Connect.")
            }
        }.start()
    }

    // ------------------------------------------------------------------ transports

    private fun connect(transport: ElmTransport, title: String, detail: String, mode: ObdConnectionMode = ObdConnectionMode.AUTOMATIC) {
        if (attempting) return
        attempting = true
        listener.onBusy(true)
        status(title, detail)
        AppLogger.info("connection", "Connecting transport=${transport::class.simpleName} endpoint=${transport.endpoint}")
        Thread {
            runCatching { connectBlocking(transport) }
                .onSuccess { showConnected(it, mode) }
                .onFailure { error ->
                    AppLogger.error("connection", "Connection failed endpoint=${transport.endpoint}", error)
                    transport.close()
                    runOnUiThread {
                        attempting = false
                        fail(friendlyFailureDetail(error))
                        maybeNotify("Adapter connection failed", error.message ?: transport.endpoint)
                    }
                }
        }.start()
    }

    private fun connectUsb() {
        val config = ObdConnectionPreferences.load(activity)
        val deviceName = resolveUsbDeviceName(config.usbDeviceName)
        if (deviceName == null) {
            attempting = false
            fail("No USB adapter found. Plug in a wired ELM327, then choose USB / Wired in settings.")
            return
        }
        val usbManager = activity.getSystemService(Context.USB_SERVICE) as UsbManager
        val device = usbManager.deviceList.values.firstOrNull { it.deviceName == deviceName }
        if (device != null && !usbManager.hasPermission(device)) {
            attempting = false
            pendingUsbDeviceName = deviceName
            usbManager.requestPermission(
                device,
                PendingIntent.getBroadcast(
                    activity, REQUEST_USB_PERMISSION,
                    Intent(ACTION_USB_PERMISSION).setPackage(activity.packageName),
                    PendingIntent.FLAG_IMMUTABLE
                )
            )
            status("USB permission required", "Approve access to the wired adapter to connect.")
            AppLogger.info("permission", "USB permission requested device=$deviceName")
            return
        }
        connect(
            UsbElmTransport(activity, deviceName, config.usbBaudRate, ::persistDetectedBaud),
            "Connecting", config.usbDeviceLabel.ifBlank { "USB adapter" }, ObdConnectionMode.USB
        )
    }

    private fun persistDetectedBaud(baud: Int) {
        val current = ObdConnectionPreferences.load(activity)
        ObdConnectionPreferences.save(activity, current.copy(usbBaudRate = baud))
        AppLogger.info("connection", "USB baud auto-detected baud=$baud")
    }

    private fun connectBlocking(transport: ElmTransport): ObdConnectionManager.ConnectionResult {
        val config = ObdConnectionPreferences.load(activity)
        val session = ObdSession(transport, config)
        val adapterInfo = session.connect { phase ->
            runOnUiThread { status("Connecting", "ELM327 ${phase.name.lowercase()}…") }
        }
        val identity = session.identifyVehicle()
        // Read the rest of the car's info (odometer, fuel, ECU/calibration) while we're here.
        runOnUiThread { status("Connecting", "Reading vehicle information…") }
        pendingInfo = runCatching { session.readVehicleInfo(identity?.vin) }.getOrNull()
        activeSession = session
        return ObdConnectionManager.ConnectionResult(transport.endpoint, adapterInfo.identity, identity)
    }

    @Volatile private var pendingInfo: VehicleInfo? = null

    private fun connectClassicBlocking(address: String): ObdConnectionManager.ConnectionResult? {
        if (address.isBlank() || !hasBluetoothPermissions()) return null
        val adapter = bluetoothAdapter ?: return null
        if (!adapter.isEnabled) return null
        val advanced = ObdConnectionPreferences.load(activity).advanced
        return runCatching { connectBlocking(BluetoothClassicElmTransport(adapter, address, advanced)) }.getOrNull()
    }

    private fun connectUsbBlocking(deviceName: String, baudRate: Int): ObdConnectionManager.ConnectionResult? {
        val resolved = resolveUsbDeviceName(deviceName) ?: return null
        val usbManager = activity.getSystemService(Context.USB_SERVICE) as UsbManager
        val device = usbManager.deviceList.values.firstOrNull { it.deviceName == resolved } ?: return null
        if (!usbManager.hasPermission(device)) return null
        return runCatching {
            connectBlocking(UsbElmTransport(activity, resolved, baudRate, ::persistDetectedBaud))
        }.getOrNull()
    }

    private fun resolveUsbDeviceName(savedDeviceName: String): String? {
        val usbManager = activity.getSystemService(Context.USB_SERVICE) as UsbManager
        val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)
        return drivers.firstOrNull { it.device.deviceName == savedDeviceName }?.device?.deviceName
            ?: drivers.firstOrNull()?.device?.deviceName
    }

    private fun usbNeedsPermission(savedDeviceName: String): Boolean {
        val resolved = resolveUsbDeviceName(savedDeviceName) ?: return false
        val usbManager = activity.getSystemService(Context.USB_SERVICE) as UsbManager
        val device = usbManager.deviceList.values.firstOrNull { it.deviceName == resolved } ?: return false
        return !usbManager.hasPermission(device)
    }

    // ------------------------------------------------------------------ success + reconnect

    private fun showConnected(result: ObdConnectionManager.ConnectionResult, mode: ObdConnectionMode) {
        runOnUiThread {
            val session = activeSession ?: return@runOnUiThread
            val config = ObdConnectionPreferences.load(activity)
            ObdConnectionManager.attach(
                session, result.endpoint, result.adapterIdentity, result.identity,
                activity.applicationContext, config,
                reconnect = buildReconnector(mode)
            )
            activeSession = null
            attempting = false
            listener.onBusy(false)
            maybeNotify("Adapter connected", "${result.adapterIdentity} at ${result.endpoint}")
            if (result.identity != null) {
                val vin = result.identity.vin
                val repository = GarageRepository(activity)
                // Known VIN? Pull that car up from the garage automatically:
                // its saved name/notes become the active vehicle everywhere.
                val known = repository.list().any { it.vin == vin }
                val saved = repository.autoSaveFromIdentity(result.identity)
                VehicleHistoryLog.append(activity, vin, "Connected via ${result.adapterIdentity}")
                if (known) {
                    activity.getSharedPreferences("garage", Context.MODE_PRIVATE).edit()
                        .putString("name", saved.name)
                        .putString("notes", saved.notes)
                        .apply()
                    AppLogger.info("connection", "Known VIN — garage vehicle loaded vin=$vin")
                    Toast.makeText(
                        activity,
                        "Known vehicle: ${saved.displayName} — garage and history loaded.",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    VehicleHistoryLog.append(activity, vin, "First scan — saved to the garage")
                }
                AppLogger.info("connection", "Vehicle identified manufacturer=${result.identity.manufacturer}")
            } else {
                AppLogger.info("connection", "Adapter connected without vehicle identity endpoint=${result.endpoint}")
            }
            // Record + persist the full vehicle-info read so it shows on the dashboard and
            // survives offline, keyed by VIN.
            pendingInfo?.takeUnless { it.isEmpty() }?.let { info ->
                ObdConnectionManager.recordVehicleInfo(info)
                AppLogger.info("connection", "Vehicle info read: ${info.displayLines().joinToString(" | ")}")
                val vin = info.vin ?: result.identity?.vin
                if (!vin.isNullOrBlank()) {
                    activity.getSharedPreferences(VEHICLE_INFO_PREFS, Context.MODE_PRIVATE)
                        .edit().putString(vin, info.encode()).apply()
                }
            }
            pendingInfo = null
            listener.onConnected()
        }
    }

    /**
     * Returns a factory that rebuilds the transport that just worked and returns a freshly
     * connected session, or null if it can't (yet). ObdConnectionManager calls this off the
     * UI thread whenever the live link drops, retrying until it succeeds or the user stops.
     */
    private fun buildReconnector(mode: ObdConnectionMode): (() -> ObdSession?)? {
        val appContext = activity.applicationContext
        val bleDevice = lastBleDevice
        return recon@{
            val config = ObdConnectionPreferences.load(appContext)
            val transport: ElmTransport? = when (mode) {
                ObdConnectionMode.USB -> {
                    val resolved = resolveUsbDeviceName(config.usbDeviceName) ?: return@recon null
                    val usbManager = appContext.getSystemService(Context.USB_SERVICE) as UsbManager
                    val device = usbManager.deviceList.values.firstOrNull { it.deviceName == resolved }
                    if (device == null || !usbManager.hasPermission(device)) return@recon null
                    UsbElmTransport(appContext, resolved, config.usbBaudRate, ::persistDetectedBaud)
                }
                ObdConnectionMode.BLUETOOTH -> {
                    val adapter = bluetoothAdapter ?: return@recon null
                    if (config.classicBluetoothAddress.isBlank() || !hasBluetoothPermissions() || !adapter.isEnabled) return@recon null
                    BluetoothClassicElmTransport(adapter, config.classicBluetoothAddress, config.advanced)
                }
                ObdConnectionMode.WIFI -> WifiElmTransport(config.wifiHost, config.wifiPort, 2_000)
                ObdConnectionMode.BLUETOOTH_LE -> {
                    val device = bleDevice ?: return@recon null
                    if (!hasBluetoothPermissions()) return@recon null
                    BluetoothLeElmTransport(appContext, device)
                }
                ObdConnectionMode.AUTOMATIC -> return@recon null
            }
            transport ?: return@recon null
            runCatching {
                val session = ObdSession(transport, config)
                session.connect { }
                session
            }.getOrElse { runCatching { transport.close() }; null }
        }
    }

    private fun friendlyFailureDetail(error: Throwable): String {
        val raw = error.message.orEmpty()
        return when {
            "UNABLE_TO_CONNECT" in raw || "UNABLE TO CONNECT" in raw ->
                "The car's ECU did not answer. Turn the ignition ON (or start the engine) and check the OBD-II plug is fully seated."
            "NO_DATA" in raw || "NO DATA" in raw ->
                "The adapter is connected but the ECU returned no data. Switch the ignition on and try again."
            "link dropped" in raw || "remote closed" in raw ->
                "The connection dropped. Re-seat the adapter or toggle Bluetooth off and on."
            "timed out waiting for prompt" in raw ->
                "The adapter stopped responding. Power-cycle the dongle (unplug 5 s) and try Connect again."
            raw.isBlank() -> "The adapter did not complete the ELM327 handshake."
            else -> raw
        }
    }

    // ------------------------------------------------------------------ BLE scan

    @SuppressLint("MissingPermission")
    private fun startBleScan() {
        if (!hasBluetoothPermissions()) { requestBluetoothPermissions(); return }
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) { fail("Bluetooth is off. Enable it or choose Wi-Fi/USB."); return }
        val scanner = adapter.bluetoothLeScanner ?: run { fail("This device cannot scan for BLE adapters."); return }
        attempting = true
        listener.onBusy(true)
        scanResults.clear()
        status("Scanning", "Looking for a Bluetooth LE OBD adapter…")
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
                result.scanRecord?.serviceUuids?.map { UUID.fromString(it.uuid.toString()) }?.toSet().orEmpty(),
                result.rssi
            )
        }
        val selected = BleElmSelector.rank(candidates).firstOrNull(BleElmSelector::isLikelyElm)
        return selected?.let { scanResults[it.address]?.device }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) { scanResults[result.device.address] = result }
        override fun onBatchScanResults(results: MutableList<ScanResult>) { results.forEach { scanResults[it.device.address] = it } }
        override fun onScanFailed(errorCode: Int) {
            attempting = false
            fail("Bluetooth scan failed (error $errorCode).")
            AppLogger.warn("connection", "BLE scan failed code=$errorCode")
        }
    }

    // ------------------------------------------------------------------ permissions

    fun hasBluetoothPermissions(): Boolean {
        val permissions = if (Build.VERSION.SDK_INT >= 31) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return permissions.all { activity.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    }

    private fun requestBluetoothPermissions() {
        val permissions = if (Build.VERSION.SDK_INT >= 31) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        activity.requestPermissions(permissions, REQUEST_BLUETOOTH)
    }

    /** Forward Activity.onRequestPermissionsResult here. Returns true if handled. */
    fun onPermissionResult(requestCode: Int, grantResults: IntArray): Boolean {
        if (requestCode != REQUEST_BLUETOOTH) return false
        if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            AppLogger.info("permission", "Bluetooth permission granted - restarting detection")
            start()
        } else {
            fail("Bluetooth permission is needed. Allow nearby-device access, or choose Wi-Fi/USB.")
            AppLogger.warn("permission", "Bluetooth permission denied")
        }
        return true
    }

    private val usbPermissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != ACTION_USB_PERMISSION) return
            val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
            AppLogger.info("permission", "USB permission result granted=$granted")
            if (granted) { pendingUsbDeviceName = null; connectUsb() }
            else fail("USB adapter access is required for a wired connection.")
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun status(title: String, detail: String) {
        listener.onStatus(title, detail)
        AppLogger.debug("status", "$title - $detail")
    }

    private fun fail(detail: String) {
        listener.onBusy(false)
        listener.onFailed(detail)
    }

    private fun maybeNotify(title: String, detail: String) {
        if (ObdConnectionPreferences.load(activity).showConnectionNotification) {
            ConnectionStatusNotifier.show(activity, title, detail)
        }
    }

    private fun runOnUiThread(block: () -> Unit) = activity.runOnUiThread(block)

    companion object {
        private const val REQUEST_BLUETOOTH = 811
        private const val REQUEST_USB_PERMISSION = 812
        private const val ACTION_USB_PERMISSION = "com.openicar.diagnostic.USB_PERMISSION"
        private const val BLE_SCAN_MILLIS = 8_000L
        /** SharedPreferences file holding the last vehicle-info read, keyed by VIN. */
        const val VEHICLE_INFO_PREFS = "vehicle-info"
    }
}
