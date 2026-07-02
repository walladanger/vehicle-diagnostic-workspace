package com.openicar.diagnostic.obd

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.os.Build
import com.hoho.android.usbserial.driver.UsbSerialProber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A complete, human-readable dump of everything the app can observe about its
 * connection environment: device, OS, every relevant permission, the Bluetooth
 * adapter and every bonded device, every attached USB device (with driver match
 * and permission), and the full saved OBD configuration.
 *
 * This is prepended to exported logs so a single export tells us exactly what
 * state the phone was in - no guessing when an adapter log comes back empty.
 */
object ConnectionDiagnostics {

    @SuppressLint("MissingPermission")
    fun snapshot(context: Context): String = buildString {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        appendLine("================ CONNECTION DIAGNOSTICS ================")
        appendLine("Captured ${fmt.format(Date())}")

        // ---- App + device ----
        val pkg = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        appendLine()
        appendLine("[App]")
        appendLine("  package = ${context.packageName}")
        appendLine("  versionName = ${pkg?.versionName}")
        appendLine("  versionCode = ${pkg?.longVersionCode}")
        appendLine()
        appendLine("[Device]")
        appendLine("  manufacturer = ${Build.MANUFACTURER}")
        appendLine("  model = ${Build.MODEL}")
        appendLine("  device = ${Build.DEVICE}")
        appendLine("  Android SDK = ${Build.VERSION.SDK_INT} (release ${Build.VERSION.RELEASE})")

        // ---- Permissions ----
        appendLine()
        appendLine("[Permissions]")
        val perms = listOf(
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN,
            "android.permission.BLUETOOTH",
            "android.permission.BLUETOOTH_ADMIN",
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS
        )
        perms.forEach { permission ->
            val granted = runCatching {
                context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
            }.getOrDefault(false)
            appendLine("  ${permission.substringAfterLast('.')} = ${if (granted) "GRANTED" else "DENIED"}")
        }

        // ---- Bluetooth ----
        appendLine()
        appendLine("[Bluetooth]")
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter? = btManager?.adapter
        if (adapter == null) {
            appendLine("  adapter = NULL (device reports no Bluetooth)")
        } else {
            appendLine("  enabled = ${runCatching { adapter.isEnabled }.getOrDefault(false)}")
            appendLine("  BLE supported = ${context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)}")
            val canList = Build.VERSION.SDK_INT < 31 ||
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
            if (!canList) {
                appendLine("  bonded devices = (cannot list - BLUETOOTH_CONNECT not granted)")
            } else {
                val bonded = runCatching { adapter.bondedDevices }.getOrNull().orEmpty()
                appendLine("  bonded devices = ${bonded.size}")
                bonded.forEach { device ->
                    appendLine("    - name=${runCatching { device.name }.getOrNull()} " +
                        "address=${device.address} type=${bondTypeLabel(device)} " +
                        "uuids=${runCatching { device.uuids?.size ?: 0 }.getOrDefault(0)}")
                }
            }
        }

        // ---- USB ----
        appendLine()
        appendLine("[USB]")
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
        if (usbManager == null) {
            appendLine("  usbManager = NULL")
        } else {
            val all = runCatching { usbManager.deviceList.values.toList() }.getOrNull().orEmpty()
            appendLine("  attached USB devices = ${all.size}")
            all.forEach { device ->
                appendLine("    - name=${device.deviceName} " +
                    "vid=${device.vendorId.toString(16)} pid=${device.productId.toString(16)} " +
                    "product=${runCatching { device.productName }.getOrNull()} " +
                    "permission=${runCatching { usbManager.hasPermission(device) }.getOrDefault(false)}")
            }
            val drivers = runCatching {
                UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)
            }.getOrNull().orEmpty()
            appendLine("  recognized serial drivers = ${drivers.size}")
            drivers.forEach { driver ->
                appendLine("    - ${driver.javaClass.simpleName} on ${driver.device.deviceName} " +
                    "ports=${driver.ports.size}")
            }
        }

        // ---- Saved configuration ----
        appendLine()
        appendLine("[Saved OBD configuration]")
        val config = runCatching { ObdConnectionPreferences.load(context) }.getOrNull()
        if (config == null) {
            appendLine("  (could not load configuration)")
        } else {
            appendLine("  mode = ${config.mode}")
            appendLine("  wifi = ${config.wifiHost}:${config.wifiPort}")
            appendLine("  classicBluetooth = ${config.classicBluetoothName} / ${config.classicBluetoothAddress}")
            appendLine("  usbDevice = ${config.usbDeviceLabel} / ${config.usbDeviceName}")
            appendLine("  usbBaud = ${if (config.usbBaudRate == 0) "AUTO" else config.usbBaudRate.toString()}")
            appendLine("  connectOnLaunch = ${config.connectOnLaunch}")
            appendLine("  ecu.initMode = ${config.ecu.initializationMode}")
            appendLine("  ecu.protocol = ${config.ecu.ecuProtocol} tryOthers=${config.ecu.tryOtherProtocols}")
            appendLine("  ecu.checkCommand = ${config.ecu.connectionCheckCommand}")
            appendLine("  ecu.customInit = ${config.ecu.customInitializationString.replace("\n", " | ")}")
            appendLine("  advanced.attempts = ${config.advanced.connectAttempts}")
            appendLine("  advanced.preWriteDelayMs = ${config.advanced.preWriteDelayMs}")
            appendLine("  advanced.initWithoutDelay = ${config.advanced.initializeWithoutDelay}")
            appendLine("  advanced.ioTimeoutSeconds = ${config.advanced.ioTimeoutSeconds}")
            appendLine("  advanced.noDataThreshold = ${config.advanced.noDataReconnectThreshold}")
            appendLine("  advanced.detectBadClones = ${config.advanced.detectBadClones}")
        }

        // ---- Live connection state ----
        appendLine()
        appendLine("[Live connection]")
        appendLine("  isConnected = ${ObdConnectionManager.isConnected}")
        appendLine("  endpoint = ${ObdConnectionManager.endpoint}")
        appendLine("  adapterName = ${ObdConnectionManager.adapterName}")
        appendLine("  lastDropReason = ${ObdConnectionManager.lastDropReason}")
        appendLine("=======================================================")
        appendLine()
    }

    private fun bondTypeLabel(device: BluetoothDevice): String =
        when (runCatching { device.type }.getOrDefault(BluetoothDevice.DEVICE_TYPE_UNKNOWN)) {
            BluetoothDevice.DEVICE_TYPE_CLASSIC -> "CLASSIC"
            BluetoothDevice.DEVICE_TYPE_LE -> "LE"
            BluetoothDevice.DEVICE_TYPE_DUAL -> "DUAL"
            else -> "UNKNOWN"
        }
}
