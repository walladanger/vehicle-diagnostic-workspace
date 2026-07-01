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
import com.openicar.diagnostic.AppLogger
import com.openicar.diagnostic.R

class AccountSecurityActivity : InsetAwareActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_account_security)
        AppLogger.info("screen", "Account and security opened")

        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }
        findViewById<TextView>(R.id.displayNameText).text = AccountPreferences.displayName(this)
        findViewById<TextView>(R.id.usernameText).text = "@${AccountPreferences.username(this)}"

        val requirePinSwitch = findViewById<Switch>(R.id.requirePinSwitch)
        requirePinSwitch.isChecked = AccountPreferences.requirePinOnLaunch(this)
        requirePinSwitch.setOnCheckedChangeListener { _, checked ->
            AccountPreferences.setRequirePinOnLaunch(this, checked)
            AppLogger.info("settings", "Require PIN changed to $checked")
        }

        val safetySwitch = findViewById<Switch>(R.id.safetyConfirmationSwitch)
        safetySwitch.isChecked = AccountPreferences.requireSafetyConfirmation(this)
        safetySwitch.setOnCheckedChangeListener { _, checked ->
            AccountPreferences.setRequireSafetyConfirmation(this, checked)
            AppLogger.info("settings", "Safety confirmation changed to $checked")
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
                    AppLogger.info("settings", "PIN updated")
                    toast("PIN updated.")
                }
            }
        }

        findViewById<Button>(R.id.signOutButton).setOnClickListener {
            AccountPreferences.setPreferredRegion(this, regionSpinner.selectedItem.toString())
            AccountPreferences.setSignedIn(this, false)
            AppLogger.info("account", "User signed out")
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

    private fun toast(message: String) =
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
