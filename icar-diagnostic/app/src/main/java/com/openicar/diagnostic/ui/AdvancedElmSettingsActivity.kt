package com.openicar.diagnostic.ui

import android.app.AlertDialog
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.openicar.diagnostic.AppLogger
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.AdvancedElmSettings
import com.openicar.diagnostic.obd.EcuSettingsValidator
import com.openicar.diagnostic.obd.ObdConnectionPreferences

class AdvancedElmSettingsActivity : InsetAwareActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_advanced_elm_settings)
        AppLogger.info("screen", "Advanced ELM settings opened")

        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }
        findViewById<Button>(R.id.saveButton).setOnClickListener { save() }
        findViewById<Button>(R.id.resetButton).setOnClickListener { resetDefaults() }
        configureHelpPopups()
        load(ObdConnectionPreferences.load(this).advanced)
    }

    private fun load(advanced: AdvancedElmSettings) {
        findViewById<EditText>(R.id.connectAttemptsInput).setText(advanced.connectAttempts.toString())
        findViewById<EditText>(R.id.writeDelayInput).setText(advanced.preWriteDelayMs.toString())
        findViewById<Switch>(R.id.initWithoutDelaySwitch).isChecked = advanced.initializeWithoutDelay
        findViewById<EditText>(R.id.ioTimeoutInput).setText(advanced.ioTimeoutSeconds.toString())
        findViewById<EditText>(R.id.noDataThresholdInput).setText(advanced.noDataReconnectThreshold.toString())
        findViewById<Switch>(R.id.detectClonesSwitch).isChecked = advanced.detectBadClones
    }

    private fun save() {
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
        AppLogger.info(
            "settings",
            "Advanced ELM settings saved attempts=${next.connectAttempts} delay=${next.preWriteDelayMs} " +
                "noDelay=${next.initializeWithoutDelay} noData=${next.noDataReconnectThreshold} " +
                "timeout=${next.ioTimeoutSeconds} clones=${next.detectBadClones}"
        )
        toast("Advanced settings saved.")
    }

    private fun resetDefaults() {
        val current = ObdConnectionPreferences.load(this)
        ObdConnectionPreferences.save(this, current.copy(advanced = AdvancedElmSettings()))
        load(AdvancedElmSettings())
        AppLogger.info("settings", "Advanced ELM settings reset to defaults")
        toast("Advanced settings reset to defaults.")
    }

    private fun configureHelpPopups() {
        findViewById<TextView>(R.id.attemptsHelp).setOnClickListener {
            explain(
                "Number of attempts to connect",
                "If the adapter fails its first connection or handshake, the app closes the " +
                    "link, waits about a second, and starts over. Cheap ELM327 clones often " +
                    "fail their first attempt but succeed on the second or third. Higher " +
                    "values make connecting slower to fail but more forgiving. Default 3."
            )
        }
        findViewById<TextView>(R.id.writeDelayHelp).setOnClickListener {
            explain(
                "Delay before sending data to ELM",
                "A short pause before every command gives slow adapter firmware time to get " +
                    "ready, preventing missed first characters that show up as '?' errors. " +
                    "0 disables the delay for fast genuine adapters; values above 100 ms " +
                    "noticeably slow live data. Default 20 ms."
            )
        }
        findViewById<TextView>(R.id.initDelayHelp).setOnClickListener {
            explain(
                "Initialize adapter without delay",
                "Normally the app waits 500 ms after the Bluetooth socket opens and clears " +
                    "any junk bytes the adapter emits while starting up. Turning this on " +
                    "skips the wait for a faster connection. Only enable with a genuine " +
                    "ELM327 or a well-behaved adapter; clones usually need the warm-up."
            )
        }
        findViewById<TextView>(R.id.ioTimeoutHelp).setOnClickListener {
            explain(
                "I/O timeout",
                "How long the app waits for the vehicle to answer the connection check " +
                    "(0100) and protocol probes. When the ELM327 is set to automatic " +
                    "protocol, the first request triggers a bus search that can take " +
                    "several seconds — don't set this below about 10 s unless your car " +
                    "connects instantly. This does not affect the ATZ reset, which has its " +
                    "own timeout. Default 15 s."
            )
        }
        findViewById<TextView>(R.id.noDataHelp).setOnClickListener {
            explain(
                "'NO DATA' responses threshold",
                "While live data is polling, each unanswered request counts one strike; a " +
                    "real value resets the count. When the count reaches this threshold the " +
                    "app assumes the car's bus went to sleep (for example ignition off) and " +
                    "disconnects cleanly so you can reconnect. Default 40."
            )
        }
        findViewById<TextView>(R.id.clonesHelp).setOnClickListener {
            explain(
                "Detect bad ELM327 clones",
                "Some cheap adapters reject the standard secure Bluetooth connection. With " +
                    "this on, the app retries using an insecure socket and then a legacy " +
                    "channel-1 socket before giving up. Turn off only if the fallbacks " +
                    "confuse a genuine adapter (rare). Default on."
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

    private fun intOf(id: Int): Int =
        findViewById<EditText>(id).text.toString().trim().toIntOrNull() ?: -1

    private fun toast(message: String) =
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
