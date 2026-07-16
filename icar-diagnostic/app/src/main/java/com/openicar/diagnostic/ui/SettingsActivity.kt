package com.openicar.diagnostic.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.openicar.diagnostic.AppLogger
import com.openicar.diagnostic.ExportNaming
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.AdvancedElmSettings
import com.openicar.diagnostic.obd.EcuConnectionSettings
import com.openicar.diagnostic.obd.EcuInitializationMode
import com.openicar.diagnostic.obd.EcuSettingsValidator
import com.openicar.diagnostic.obd.ConnectionDiagnostics
import com.openicar.diagnostic.obd.ElmAdapterLog
import com.openicar.diagnostic.obd.ElmAdaptiveTiming
import com.openicar.diagnostic.obd.ObdConfigCodec
import com.openicar.diagnostic.obd.ObdConnectionManager
import com.openicar.diagnostic.obd.ObdConnectionMode
import com.openicar.diagnostic.obd.ObdConnectionPreferences
import com.openicar.diagnostic.obd.label

/**
 * All settings on ONE page, organized as expandable categories:
 * Connection, ECU/Protocol, Advanced ELM327, Logs, Account.
 *
 * Connection type and device selections persist IMMEDIATELY when picked —
 * no separate save step — so the choice can never silently revert.
 */
class SettingsActivity : InsetAwareActivity() {
    private data class ClassicDeviceChoice(val name: String, val address: String) {
        override fun toString(): String =
            if (address.isBlank()) name else "$name  $address"
    }

    private data class UsbDeviceChoice(val label: String, val deviceName: String) {
        override fun toString(): String = label
    }

    private val modes = listOf(
        ObdConnectionMode.AUTOMATIC,
        ObdConnectionMode.USB,
        ObdConnectionMode.BLUETOOTH,
        ObdConnectionMode.BLUETOOTH_LE,
        ObdConnectionMode.WIFI
    )
    private val modeLabels = listOf("Automatic", "USB / Wired", "Bluetooth", "Bluetooth LE (4.0+)", "Wi-Fi")
    private var classicChoices = listOf(ClassicDeviceChoice("No paired Bluetooth adapter selected", ""))
    private var usbChoices = listOf(UsbDeviceChoice("No USB serial adapter selected", ""))
    private val baudRates = listOf(0, 9600, 38400, 115200, 500000)
    private val nightModes = listOf(
        ThemePreferences.MODE_SYSTEM,
        ThemePreferences.MODE_LIGHT,
        ThemePreferences.MODE_NIGHT
    )
    private val nightModeLabels = listOf(
        "Follow phone setting",
        "Graphite (standard)",
        "Deep black (night)"
    )
    private val atstOptions = listOf("64", "32", "96", "FF")
    private var loadingUi = false
    private var pendingExportContent = ""
    private var pendingExportName = "export.txt"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        AppLogger.info("screen", "Settings opened")

        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }
        findViewById<Button>(R.id.exitAppButton).setOnClickListener {
            AppLogger.info("app", "Exit requested from settings")
            ObdConnectionManager.disconnect()
            finishAffinity()
        }
        findViewById<TextView>(R.id.appVersionText).text =
            "App version ${packageManager.getPackageInfo(packageName, 0).versionName}"

        wireSection(R.id.connectionHeader, R.id.connectionContent, R.id.connectionChevron)
        wireSection(R.id.ecuHeader, R.id.ecuContent, R.id.ecuChevron)
        wireSection(R.id.advancedHeader, R.id.advancedContent, R.id.advancedChevron)
        wireSection(R.id.logsHeader, R.id.logsContent, R.id.logsChevron)
        wireSection(R.id.displayHeader, R.id.displayContent, R.id.displayChevron)
        wireSection(R.id.accountHeader, R.id.accountContent, R.id.accountChevron)

        wireConnectionSection()
        wireEcuSection()
        wireAdvancedSection()
        wireLogsSection()
        wireDisplaySection()
        wireAccountSection()
        configureHelpPopups()
        loadAll()
    }

    private fun wireSection(headerId: Int, contentId: Int, chevronId: Int) {
        findViewById<View>(headerId).setOnClickListener {
            val content = findViewById<View>(contentId)
            val expanded = content.visibility == View.VISIBLE
            content.visibility = if (expanded) View.GONE else View.VISIBLE
            findViewById<TextView>(chevronId).text = if (expanded) "▸" else "▾"
        }
    }

    // ------------------------------------------------------------------ load

    private fun loadAll() {
        loadingUi = true
        loadClassicDevices()
        loadUsbDevices()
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
            baudRates.indexOf(config.usbBaudRate).coerceAtLeast(0)
        )

        val ecu = config.ecu
        findViewById<Spinner>(R.id.initModeSpinner).setSelection(
            if (ecu.initializationMode == EcuInitializationMode.DEFAULT) 0 else 1
        )
        findViewById<Switch>(R.id.decodePositiveSwitch).isChecked = ecu.decodePositiveResponse
        findViewById<EditText>(R.id.customInitInput).setText(ecu.customInitializationString)
        findViewById<Spinner>(R.id.protocolSpinner).setSelection(ecu.ecuProtocol.coerceIn(0, 9))
        findViewById<Switch>(R.id.tryOtherProtocolsSwitch).isChecked = ecu.tryOtherProtocols
        findViewById<Spinner>(R.id.adaptiveTimingSpinner)
            .setSelection(ElmAdaptiveTiming.entries.indexOf(ecu.adaptiveTiming).coerceAtLeast(0))
        findViewById<Spinner>(R.id.atstSpinner)
            .setSelection(atstOptions.indexOf(ecu.atstTimeoutHex.uppercase()).coerceAtLeast(0))
        findViewById<EditText>(R.id.customHeaderInput).setText(ecu.customFunctionalHeader)
        findViewById<EditText>(R.id.checkCommandInput).setText(ecu.connectionCheckCommand)
        findViewById<EditText>(R.id.keepAliveCommandInput).setText(ecu.keepAliveCommand)
        findViewById<Switch>(R.id.useObd2Switch).isChecked = ecu.useObd2Pids
        findViewById<Switch>(R.id.requestEcuInfoSwitch).isChecked = ecu.requestEcuInformation
        findViewById<EditText>(R.id.mode01PrefixInput).setText(ecu.obdMode01Prefix)

        loadAdvanced(config.advanced)

        findViewById<Switch>(R.id.verboseLoggingSwitch).isChecked = AppLogger.verboseEnabled
        findViewById<Spinner>(R.id.nightModeSpinner).setSelection(
            nightModes.indexOf(ThemePreferences.nightMode(this)).coerceAtLeast(0)
        )
        findViewById<TextView>(R.id.displayNameText).text = AccountPreferences.displayName(this)
        findViewById<TextView>(R.id.usernameText).text = "@${AccountPreferences.username(this)}"
        findViewById<Switch>(R.id.requirePinSwitch).isChecked = AccountPreferences.requirePinOnLaunch(this)
        findViewById<Switch>(R.id.safetyConfirmationSwitch).isChecked =
            AccountPreferences.requireSafetyConfirmation(this)
        val regions = listOf("Europe", "Asia", "America", "Automatic")
        findViewById<Spinner>(R.id.regionSpinner).setSelection(
            regions.indexOf(AccountPreferences.preferredRegion(this)).coerceAtLeast(0)
        )
        loadingUi = false
    }

    private fun loadAdvanced(advanced: AdvancedElmSettings) {
        findViewById<EditText>(R.id.connectAttemptsInput).setText(advanced.connectAttempts.toString())
        findViewById<EditText>(R.id.writeDelayInput).setText(advanced.preWriteDelayMs.toString())
        findViewById<Switch>(R.id.initWithoutDelaySwitch).isChecked = advanced.initializeWithoutDelay
        findViewById<EditText>(R.id.ioTimeoutInput).setText(advanced.ioTimeoutSeconds.toString())
        findViewById<EditText>(R.id.noDataThresholdInput).setText(advanced.noDataReconnectThreshold.toString())
        findViewById<Switch>(R.id.detectClonesSwitch).isChecked = advanced.detectBadClones
    }

    // ---------------------------------------------------------- connection

    private fun wireConnectionSection() {
        findViewById<Spinner>(R.id.connectionTypeSpinner).adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, modeLabels
        )
        findViewById<Spinner>(R.id.usbBaudSpinner).adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            baudRates.map { if (it == 0) "Auto (recommended)" else "$it baud" }
        )
        // Selections persist the moment they change - no Save button required.
        persistOnSelect(R.id.connectionTypeSpinner) { config, position ->
            config.copy(mode = modes[position])
        }
        persistOnSelect(R.id.classicDeviceSpinner) { config, position ->
            val choice = classicChoices.getOrNull(position) ?: return@persistOnSelect config
            config.copy(classicBluetoothAddress = choice.address, classicBluetoothName = choice.name)
        }
        persistOnSelect(R.id.usbDeviceSpinner) { config, position ->
            val choice = usbChoices.getOrNull(position) ?: return@persistOnSelect config
            config.copy(usbDeviceName = choice.deviceName, usbDeviceLabel = choice.label)
                .also { requestUsbPermissionIfNeeded(choice.deviceName) }
        }
        persistOnSelect(R.id.usbBaudSpinner) { config, position ->
            config.copy(usbBaudRate = baudRates.getOrElse(position) { 0 })
        }
        persistOnToggle(R.id.connectOnLaunchSwitch) { c, v -> c.copy(connectOnLaunch = v) }
        persistOnToggle(R.id.openDashboardSwitch) { c, v -> c.copy(openDashboardAfterConnect = v) }
        persistOnToggle(R.id.workBackgroundSwitch) { c, v -> c.copy(workInBackground = v) }
        persistOnToggle(R.id.sleepLockSwitch) { c, v -> c.copy(requestSleepLock = v) }
        persistOnToggle(R.id.notificationSwitch) { c, v ->
            if (v && Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_POST_NOTIFICATIONS)
            }
            c.copy(showConnectionNotification = v)
        }

        findViewById<Button>(R.id.refreshUsbButton).setOnClickListener {
            loadingUi = true
            loadUsbDevices()
            val config = ObdConnectionPreferences.load(this)
            findViewById<Spinner>(R.id.usbDeviceSpinner).setSelection(
                usbChoices.indexOfFirst { it.deviceName == config.usbDeviceName }.coerceAtLeast(0)
            )
            loadingUi = false
        }
        findViewById<Button>(R.id.batteryOptimizationButton).setOnClickListener {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
        findViewById<Button>(R.id.loadConfigButton).setOnClickListener { loadConfigFile() }
        findViewById<Button>(R.id.saveConfigButton).setOnClickListener { saveConfigFile() }
        findViewById<Button>(R.id.saveAdapterButton).setOnClickListener { saveTextFields() }
    }

    private fun persistOnSelect(
        spinnerId: Int,
        update: (com.openicar.diagnostic.obd.ObdConnectionConfig, Int) -> com.openicar.diagnostic.obd.ObdConnectionConfig
    ) {
        findViewById<Spinner>(spinnerId).onItemSelectedListener =
            object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    if (loadingUi) return
                    val current = ObdConnectionPreferences.load(this@SettingsActivity)
                    val next = update(current, position)
                    if (next != current) {
                        ObdConnectionPreferences.save(this@SettingsActivity, next)
                        AppLogger.info("settings", "Setting persisted immediately (spinner $spinnerId)")
                    }
                }

                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
    }

    private fun persistOnToggle(
        switchId: Int,
        update: (com.openicar.diagnostic.obd.ObdConnectionConfig, Boolean) -> com.openicar.diagnostic.obd.ObdConnectionConfig
    ) {
        findViewById<Switch>(switchId).setOnCheckedChangeListener { _, checked ->
            if (loadingUi) return@setOnCheckedChangeListener
            val current = ObdConnectionPreferences.load(this)
            ObdConnectionPreferences.save(this, update(current, checked))
        }
    }

    private fun saveTextFields() {
        val current = ObdConnectionPreferences.load(this)
        val host = findViewById<EditText>(R.id.wifiHostInput).text.toString().trim()
        val port = findViewById<EditText>(R.id.wifiPortInput).text.toString().toIntOrNull() ?: -1
        val reconnectMinutes =
            findViewById<EditText>(R.id.reconnectMinutesInput).text.toString().toIntOrNull() ?: -1
        val next = current.copy(wifiHost = host, wifiPort = port, reconnectMinutes = reconnectMinutes)
        val error = EcuSettingsValidator.validate(next)
        if (error != null) {
            toast(error)
            return
        }
        ObdConnectionPreferences.save(this, next)
        toast("Connection settings saved.")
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
        findViewById<Spinner>(R.id.classicDeviceSpinner).adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, classicChoices
        )
    }

    private fun loadUsbDevices() {
        val usbManager = getSystemService(USB_SERVICE) as UsbManager
        val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)
        usbChoices = listOf(UsbDeviceChoice("No USB serial adapter selected", "")) +
            drivers.map { driver -> UsbDeviceChoice(driver.device.label(), driver.device.deviceName) }
        findViewById<Spinner>(R.id.usbDeviceSpinner).adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, usbChoices
        )
    }

    private fun requestUsbPermissionIfNeeded(deviceName: String) {
        if (deviceName.isBlank()) return
        val usbManager = getSystemService(USB_SERVICE) as UsbManager
        val device = usbManager.deviceList.values.firstOrNull { it.deviceName == deviceName } ?: return
        if (usbManager.hasPermission(device)) return
        usbManager.requestPermission(
            device,
            PendingIntent.getBroadcast(
                this,
                REQUEST_USB_PERMISSION,
                Intent(ACTION_USB_PERMISSION).setPackage(packageName),
                PendingIntent.FLAG_IMMUTABLE
            )
        )
    }

    // ----------------------------------------------------------------- ecu

    private fun wireEcuSection() {
        findViewById<Spinner>(R.id.initModeSpinner).adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, listOf("Default", "Custom")
        )
        findViewById<Spinner>(R.id.protocolSpinner).adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf(
                "Automatically",
                "SAE J1850 PWM",
                "SAE J1850 VPW",
                "ISO 9141-2",
                "ISO 14230-4 KWP 5 baud",
                "ISO 14230-4 KWP fast",
                "ISO 15765-4 CAN 11/500",
                "ISO 15765-4 CAN 29/500",
                "ISO 15765-4 CAN 11/250",
                "ISO 15765-4 CAN 29/250"
            )
        )
        findViewById<Spinner>(R.id.adaptiveTimingSpinner).adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item,
            ElmAdaptiveTiming.entries.map { it.label }
        )
        findViewById<Spinner>(R.id.atstSpinner).adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, atstOptions.map { "Send $it" }
        )
        findViewById<Button>(R.id.saveEcuButton).setOnClickListener { saveEcu() }
        findViewById<Button>(R.id.resetEcuButton).setOnClickListener {
            val current = ObdConnectionPreferences.load(this)
            ObdConnectionPreferences.save(this, current.copy(ecu = EcuConnectionSettings()))
            loadAll()
            toast("ECU settings reset.")
        }
    }

    private fun saveEcu() {
        val current = ObdConnectionPreferences.load(this)
        val ecu = EcuConnectionSettings(
            initializationMode = if (findViewById<Spinner>(R.id.initModeSpinner).selectedItemPosition == 0) {
                EcuInitializationMode.DEFAULT
            } else {
                EcuInitializationMode.CUSTOM
            },
            decodePositiveResponse = findViewById<Switch>(R.id.decodePositiveSwitch).isChecked,
            customInitializationString = findViewById<EditText>(R.id.customInitInput).text.toString(),
            customFunctionalHeader = normalized(R.id.customHeaderInput),
            connectionCheckCommand = normalized(R.id.checkCommandInput),
            keepAliveCommand = normalized(R.id.keepAliveCommandInput),
            useObd2Pids = findViewById<Switch>(R.id.useObd2Switch).isChecked,
            requestEcuInformation = findViewById<Switch>(R.id.requestEcuInfoSwitch).isChecked,
            obdMode01Prefix = normalized(R.id.mode01PrefixInput),
            ecuProtocol = findViewById<Spinner>(R.id.protocolSpinner).selectedItemPosition,
            tryOtherProtocols = findViewById<Switch>(R.id.tryOtherProtocolsSwitch).isChecked,
            adaptiveTiming = ElmAdaptiveTiming.entries[
                findViewById<Spinner>(R.id.adaptiveTimingSpinner).selectedItemPosition
            ],
            atstTimeoutHex = atstOptions[findViewById<Spinner>(R.id.atstSpinner).selectedItemPosition]
        )
        val error = EcuSettingsValidator.validateEcu(ecu)
        if (error != null) {
            toast(error)
            return
        }
        ObdConnectionPreferences.save(this, current.copy(ecu = ecu))
        toast("ECU settings saved.")
    }

    // ------------------------------------------------------------ advanced

    private fun wireAdvancedSection() {
        findViewById<Button>(R.id.saveAdvancedButton).setOnClickListener { saveAdvanced() }
        findViewById<Button>(R.id.resetAdvancedButton).setOnClickListener {
            val current = ObdConnectionPreferences.load(this)
            ObdConnectionPreferences.save(this, current.copy(advanced = AdvancedElmSettings()))
            loadAdvanced(AdvancedElmSettings())
            toast("Advanced settings reset to defaults.")
        }
    }

    private fun saveAdvanced() {
        val next = AdvancedElmSettings(
            connectAttempts = intOf(R.id.connectAttemptsInput),
            preWriteDelayMs = intOf(R.id.writeDelayInput),
            initializeWithoutDelay = findViewById<Switch>(R.id.initWithoutDelaySwitch).isChecked,
            noDataReconnectThreshold = intOf(R.id.noDataThresholdInput),
            ioTimeoutSeconds = intOf(R.id.ioTimeoutInput),
            detectBadClones = findViewById<Switch>(R.id.detectClonesSwitch).isChecked
        )
        val error = EcuSettingsValidator.validateAdvanced(next)
        if (error != null) {
            toast(error)
            return
        }
        val current = ObdConnectionPreferences.load(this)
        ObdConnectionPreferences.save(this, current.copy(advanced = next))
        toast("Advanced settings saved.")
    }

    // ---------------------------------------------------------------- logs

    private fun wireLogsSection() {
        findViewById<Switch>(R.id.verboseLoggingSwitch).setOnCheckedChangeListener { _, checked ->
            if (!loadingUi) AppLogger.setVerboseEnabled(checked)
        }
        findViewById<Button>(R.id.exportAppLogButton).setOnClickListener {
            val full = ConnectionDiagnostics.snapshot(this) + AppLogger.exportText()
            previewThenExport("App log", full, "app-log", REQUEST_EXPORT_APP_LOG)
        }
        findViewById<Button>(R.id.exportAdapterLogButton).setOnClickListener {
            val full = ConnectionDiagnostics.snapshot(this) + ElmAdapterLog.exportText()
            previewThenExport("Adapter log", full, "adapter-log", REQUEST_EXPORT_ADAPTER_LOG)
        }
        findViewById<Button>(R.id.elmErrorsButton).setOnClickListener {
            startActivity(Intent(this, ElmErrorsActivity::class.java))
        }
        findViewById<Button>(R.id.vagDataPackButton).setOnClickListener {
            startActivity(Intent(this, VagDataPackActivity::class.java))
        }
    }

    // ------------------------------------------------------------- display

    private fun wireDisplaySection() {
        findViewById<Spinner>(R.id.nightModeSpinner).adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, nightModeLabels
        )
        findViewById<Spinner>(R.id.nightModeSpinner).onItemSelectedListener =
            object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    if (loadingUi) return
                    val mode = nightModes.getOrElse(position) { ThemePreferences.MODE_SYSTEM }
                    if (mode != ThemePreferences.nightMode(this@SettingsActivity)) {
                        AppLogger.info("settings", "Night mode set to $mode")
                        // Persisting also re-applies the theme, which recreates
                        // open screens in the new palette immediately.
                        ThemePreferences.setNightMode(this@SettingsActivity, mode)
                    }
                }

                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
    }

    // ------------------------------------------------------------- account

    private fun wireAccountSection() {
        val regions = listOf("Europe", "Asia", "America", "Automatic")
        findViewById<Spinner>(R.id.regionSpinner).adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, regions
        )
        findViewById<Switch>(R.id.requirePinSwitch).setOnCheckedChangeListener { _, checked ->
            if (!loadingUi) AccountPreferences.setRequirePinOnLaunch(this, checked)
        }
        findViewById<Switch>(R.id.safetyConfirmationSwitch).setOnCheckedChangeListener { _, checked ->
            if (!loadingUi) AccountPreferences.setRequireSafetyConfirmation(this, checked)
        }
        findViewById<Button>(R.id.updatePinButton).setOnClickListener {
            val pin = findViewById<EditText>(R.id.newPinInput).text.toString()
            val confirm = findViewById<EditText>(R.id.confirmPinInput).text.toString()
            when {
                pin.length < 4 -> toast("PIN must contain at least 4 digits.")
                pin != confirm -> toast("PIN entries do not match.")
                else -> {
                    AccountPreferences.updatePin(this, pin)
                    findViewById<EditText>(R.id.newPinInput).text.clear()
                    findViewById<EditText>(R.id.confirmPinInput).text.clear()
                    toast("PIN updated.")
                }
            }
        }
        findViewById<Button>(R.id.signOutButton).setOnClickListener {
            findViewById<Spinner>(R.id.regionSpinner).selectedItem?.toString()?.let {
                AccountPreferences.setPreferredRegion(this, it)
            }
            AccountPreferences.setSignedIn(this, false)
            startActivity(
                Intent(this, LoginActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            finish()
        }
    }

    override fun onPause() {
        super.onPause()
        findViewById<Spinner>(R.id.regionSpinner).selectedItem?.toString()?.let {
            AccountPreferences.setPreferredRegion(this, it)
        }
    }

    // ----------------------------------------------------------- help/files

    private fun configureHelpPopups() {
        help(R.id.connectionHelpText, "Connection type",
            "The selected transport is always tried FIRST when connecting; if it fails, the app falls back through the remaining transports (USB, Bluetooth, Bluetooth LE, Wi-Fi). Automatic uses the standard order. Your selection is saved the moment you pick it.")
        help(R.id.wifiHelpText, "Wi-Fi adapter",
            "Most Wi-Fi ELM327 adapters expose a small TCP server, commonly at 192.168.0.10:35000. Use the IP and port printed in the adapter documentation.")
        help(R.id.reconnectHelpText, "Reconnect",
            "Controls how long the app keeps trying to reconnect after a failed or dropped adapter connection. Use 0 only when you intentionally want endless retry.")
        help(R.id.initHelpText, "Initialization",
            "Default mode sends the normal ELM327 post-reset setup sequence. Custom mode replaces that setup with the commands in the custom initialization box. ATZ always runs first.")
        help(R.id.protocolHelpText, "Protocol and timing",
            "Protocol selects the bus format via the ELM327 ATSP command. Automatically (ATSP0) searches for the correct protocol. A fixed protocol connects faster when you already know it.")
        help(R.id.timingHelpText, "Adaptive timing and ATST",
            "ATAT1 uses normal adaptive response timing; ATAT2 is more aggressive. Send 64 sets the ECU response timeout to hex 0x64 (about 400 ms).")
        help(R.id.commandHelpText, "Custom commands",
            "The functional header targets a specific ECU address. The check command confirms communication (usually 0100). The keepalive command keeps the session alive.")
        help(R.id.obdHelpText, "OBD-II options",
            "Use OBD2 PIDs enables standard Mode 01 live data. Request ECU information asks for the VIN after connecting. Mode 01 prefix supports unusual adapters.")
        help(R.id.attemptsHelp, "Number of attempts to connect",
            "If the adapter fails its first connection or handshake, the app closes the link, waits about a second, and starts over. Cheap clones often succeed on the second or third try. Default 3.")
        help(R.id.writeDelayHelp, "Delay before sending data to ELM",
            "A short pause before every command gives slow adapter firmware time to get ready. 0 disables it; values above 100 ms slow live data. Default 20 ms.")
        help(R.id.initDelayHelp, "Initialize adapter without delay",
            "Normally the app waits 500 ms after the Bluetooth socket opens and clears junk bytes clones emit at startup. Enable only with a well-behaved adapter.")
        help(R.id.ioTimeoutHelp, "I/O timeout",
            "How long the app waits for the vehicle to answer the connection check (0100). With automatic protocol the first request triggers a bus search that can take several seconds — do not go below about 10 s. Default 15 s.")
        help(R.id.noDataHelp, "'NO DATA' responses threshold",
            "Each unanswered live-data request counts one strike; a real value resets the count. At the threshold the app assumes the bus went to sleep and disconnects cleanly. Default 40.")
        help(R.id.nightModeHelpText, "Night mode",
            "The app always uses the dark CC Garage look. Night mode pushes every background from graphite to near-pure black — easier on the eyes in a dark garage and saves battery on OLED screens. Follow phone setting switches with Android's dark theme; the other two options force one look. The change applies immediately — no restart needed.")
        help(R.id.clonesHelp, "Detect bad ELM327 clones",
            "Some cheap adapters reject the standard secure Bluetooth connection. With this on, the app retries using an insecure socket and then a legacy channel-1 socket. Default on.")
    }

    private fun help(id: Int, title: String, message: String) {
        findViewById<TextView>(id).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("OK", null)
                .show()
        }
    }

    private fun createDocument(fileName: String, requestCode: Int) {
        startActivityForResult(
            Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, fileName),
            requestCode
        )
    }

    private fun saveConfigFile() {
        startActivityForResult(
            Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json")
                .putExtra(
                    Intent.EXTRA_TITLE,
                    ExportNaming.stamped(this, "open-vehicle-obd-config", "json")
                ),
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

    /**
     * Show the log content in a scrollable dialog first so it can be reviewed before
     * committing it to a file. The export filename is stamped with the app version and
     * a timestamp so builds are never confused with each other.
     */
    private fun previewThenExport(title: String, content: String, prefix: String, requestCode: Int) {
        pendingExportContent = content
        pendingExportName = ExportNaming.stamped(this, prefix, "txt")
        val preview = if (content.length > 4000) content.take(4000) + "\n\n…(truncated in preview; full log is saved to the file)" else content
        val body = TextView(this).apply {
            text = preview
            textSize = 11f
            setTextIsSelectable(true)
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val scroller = android.widget.ScrollView(this).apply { addView(body) }
        AlertDialog.Builder(this)
            .setTitle("$title preview")
            .setView(scroller)
            .setPositiveButton("Save to file") { _, _ ->
                createDocument(pendingExportName, requestCode)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != Activity.RESULT_OK) return
        when (requestCode) {
            REQUEST_EXPORT_APP_LOG, REQUEST_EXPORT_ADAPTER_LOG ->
                data?.data?.let { writeText(it, pendingExportContent) }
            REQUEST_EXPORT_CONFIG -> data?.data?.let(::writeConfig)
            REQUEST_IMPORT_CONFIG -> data?.data?.let(::readConfig)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_BLUETOOTH_CONNECT &&
            grantResults.isNotEmpty() &&
            grantResults.all { it == PackageManager.PERMISSION_GRANTED }
        ) {
            loadAll()
        }
    }

    private fun writeText(uri: Uri, text: String) {
        runCatching {
            contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(text.toByteArray(Charsets.UTF_8))
            } ?: error("Unable to open the export file.")
        }.onSuccess {
            toast("Exported.")
        }.onFailure {
            toast(it.message ?: "Unable to export.")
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
            loadAll()
            toast("Config loaded.")
        }.onFailure {
            toast(it.message ?: "Unable to load config.")
        }
    }

    private fun normalized(id: Int): String =
        findViewById<EditText>(id).text.toString().trim().uppercase()

    private fun intOf(id: Int): Int =
        findViewById<EditText>(id).text.toString().trim().toIntOrNull() ?: -1

    private fun toast(message: String) =
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    companion object {
        private const val REQUEST_EXPORT_APP_LOG = 781
        private const val REQUEST_EXPORT_CONFIG = 782
        private const val REQUEST_IMPORT_CONFIG = 783
        private const val REQUEST_EXPORT_ADAPTER_LOG = 784
        private const val REQUEST_BLUETOOTH_CONNECT = 785
        private const val REQUEST_POST_NOTIFICATIONS = 786
        private const val REQUEST_USB_PERMISSION = 787
        private const val ACTION_USB_PERMISSION = "com.openicar.diagnostic.USB_PERMISSION"
    }
}
