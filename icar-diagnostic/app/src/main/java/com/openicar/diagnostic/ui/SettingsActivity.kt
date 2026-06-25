package com.openicar.diagnostic.ui

import android.content.Intent
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.ObdConnectionConfig
import com.openicar.diagnostic.obd.ObdConnectionMode
import com.openicar.diagnostic.obd.ObdConnectionPreferences

class SettingsActivity : InsetAwareActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }
        findViewById<TextView>(R.id.displayNameText).text = AccountPreferences.displayName(this)
        findViewById<TextView>(R.id.usernameText).text = "@${AccountPreferences.username(this)}"

        val requirePinSwitch = findViewById<Switch>(R.id.requirePinSwitch)
        requirePinSwitch.isChecked = AccountPreferences.requirePinOnLaunch(this)
        requirePinSwitch.setOnCheckedChangeListener { _, checked ->
            AccountPreferences.setRequirePinOnLaunch(this, checked)
        }

        val safetySwitch = findViewById<Switch>(R.id.safetyConfirmationSwitch)
        safetySwitch.isChecked = AccountPreferences.requireSafetyConfirmation(this)
        safetySwitch.setOnCheckedChangeListener { _, checked ->
            AccountPreferences.setRequireSafetyConfirmation(this, checked)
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

        val connectionModes = listOf("Automatic", "Bluetooth LE", "Wi-Fi")
        val modeSpinner = findViewById<Spinner>(R.id.connectionModeSpinner)
        modeSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            connectionModes
        )
        val connectionConfig = ObdConnectionPreferences.load(this)
        modeSpinner.setSelection(connectionConfig.mode.ordinal)
        findViewById<EditText>(R.id.wifiHostInput).setText(connectionConfig.wifiHost)
        findViewById<EditText>(R.id.wifiPortInput).setText(connectionConfig.wifiPort.toString())
        findViewById<Button>(R.id.saveConnectionButton).setOnClickListener {
            val host = findViewById<EditText>(R.id.wifiHostInput).text.toString().trim()
            val port = findViewById<EditText>(R.id.wifiPortInput).text.toString().toIntOrNull()
            if (host.isBlank() || port == null || port !in 1..65535) {
                showMessage("Enter a valid Wi-Fi host and port.")
            } else {
                ObdConnectionPreferences.save(
                    this,
                    ObdConnectionConfig(
                        ObdConnectionMode.entries[modeSpinner.selectedItemPosition],
                        host,
                        port
                    )
                )
                showMessage("Adapter settings saved.")
            }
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
                    showMessage("PIN updated.")
                }
            }
        }

        findViewById<Button>(R.id.signOutButton).setOnClickListener {
            AccountPreferences.setPreferredRegion(this, regionSpinner.selectedItem.toString())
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
        val spinner = findViewById<Spinner>(R.id.regionSpinner)
        spinner.selectedItem?.toString()?.let {
            AccountPreferences.setPreferredRegion(this, it)
        }
    }

    private fun showMessage(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}
