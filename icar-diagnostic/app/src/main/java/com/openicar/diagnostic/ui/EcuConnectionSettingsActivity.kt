package com.openicar.diagnostic.ui

import android.os.Bundle
import android.app.AlertDialog
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.Switch
import android.widget.Toast
import com.openicar.diagnostic.AppLogger
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.EcuConnectionSettings
import com.openicar.diagnostic.obd.EcuInitializationMode
import com.openicar.diagnostic.obd.EcuSettingsValidator
import com.openicar.diagnostic.obd.ElmAdaptiveTiming
import com.openicar.diagnostic.obd.ObdConnectionPreferences

class EcuConnectionSettingsActivity : InsetAwareActivity() {
    private val atstOptions = listOf("64", "32", "96", "FF")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_ecu_connection_settings)
        AppLogger.info("screen", "ECU connection settings opened")

        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }
        findViewById<Button>(R.id.saveButton).setOnClickListener { save() }
        findViewById<Button>(R.id.resetButton).setOnClickListener {
            ObdConnectionPreferences.resetDefaults(this)
            load()
            AppLogger.info("settings", "ECU settings reset")
            toast("ECU settings reset.")
        }
        configureHelpPopups()
        configureSpinners()
        load()
    }

    private fun configureHelpPopups() {
        findViewById<android.widget.TextView>(R.id.initHelpText).setOnClickListener {
            explain(
                "Initialization",
                "Default mode sends the normal ELM327 post-reset setup sequence. Custom mode replaces that post-reset setup with the commands in the custom initialization box. The adapter reset itself is still mandatory and always runs first as ATZ so the adapter starts from a known state."
            )
        }
        findViewById<android.widget.TextView>(R.id.protocolHelpText).setOnClickListener {
            explain(
                "Protocol and timing",
                "Protocol selects the bus format used by the ELM327 ATSP command. Automatically means ATSP0, where the adapter searches for the correct vehicle protocol. Fixed protocol can connect faster when you already know the vehicle protocol. Try other protocols lets the app fall back through alternatives if the first connection check fails."
            )
        }
        findViewById<android.widget.TextView>(R.id.timingHelpText).setOnClickListener {
            explain(
                "Adaptive timing and ATST",
                "Automatically #1 is the ELM327 command ATAT1. Automatically #2 is ATAT2. They are not hidden app scripts; they are adapter timing modes built into ELM327-compatible firmware. ATAT1 uses normal adaptive response timing. ATAT2 is more aggressive and may be faster on some vehicles but less stable on weak adapters. Send 64 means the app sends ATST64, setting the ECU response timeout to hex 0x64. In ELM327 timing units that is roughly 400 ms."
            )
        }
        findViewById<android.widget.TextView>(R.id.commandHelpText).setOnClickListener {
            explain(
                "Custom commands",
                "The functional header targets a specific ECU request address. The check command is used to confirm communication, usually 0100. The keepalive command is sent periodically so the session does not go quiet while connected."
            )
        }
        findViewById<android.widget.TextView>(R.id.obdHelpText).setOnClickListener {
            explain(
                "OBD-II options",
                "Use OBD2 PIDs enables standard Mode 01 live data such as RPM, speed, coolant, and load. Request ECU information asks for VIN/calibration data after connection. Mode 01 prefix changes the request prefix for unusual adapters or vehicle protocols."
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

    private fun configureSpinners() {
        findViewById<Spinner>(R.id.initModeSpinner).adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("Default", "Custom")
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
            this,
            android.R.layout.simple_spinner_dropdown_item,
            ElmAdaptiveTiming.entries.map { it.label }
        )
        findViewById<Spinner>(R.id.atstSpinner).adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            atstOptions.map { "Send $it" }
        )
    }

    private fun load() {
        val ecu = ObdConnectionPreferences.load(this).ecu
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
    }

    private fun save() {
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
            AppLogger.warn("settings", "ECU settings validation failed: $error")
            toast(error)
            return
        }
        ObdConnectionPreferences.save(this, current.copy(ecu = ecu))
        AppLogger.info(
            "settings",
            "ECU settings saved init=${ecu.initializationMode} protocol=${ecu.ecuProtocol} fallback=${ecu.tryOtherProtocols}"
        )
        toast("ECU settings saved.")
    }

    private fun normalized(id: Int): String =
        findViewById<EditText>(id).text.toString().trim().uppercase()

    private fun toast(message: String) =
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
