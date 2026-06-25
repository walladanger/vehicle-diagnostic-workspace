package com.openicar.diagnostic.ui

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import com.openicar.diagnostic.R

class LoginActivity : InsetAwareActivity() {
    private lateinit var titleText: TextView
    private lateinit var detailText: TextView
    private lateinit var displayNameInput: EditText
    private lateinit var usernameInput: EditText
    private lateinit var pinInput: EditText
    private lateinit var confirmPinInput: EditText
    private lateinit var staySignedInCheck: CheckBox
    private lateinit var primaryButton: Button
    private lateinit var modeButton: Button
    private var createMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (
            AccountPreferences.hasAccount(this) &&
            AccountPreferences.isSignedIn(this) &&
            !AccountPreferences.requirePinOnLaunch(this)
        ) {
            openMain()
            return
        }
        setContentView(R.layout.activity_login)
        titleText = findViewById(R.id.titleText)
        detailText = findViewById(R.id.detailText)
        displayNameInput = findViewById(R.id.displayNameInput)
        usernameInput = findViewById(R.id.usernameInput)
        pinInput = findViewById(R.id.pinInput)
        confirmPinInput = findViewById(R.id.confirmPinInput)
        staySignedInCheck = findViewById(R.id.staySignedInCheck)
        primaryButton = findViewById(R.id.primaryButton)
        modeButton = findViewById(R.id.modeButton)
        pinInput.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        confirmPinInput.inputType =
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD

        primaryButton.setOnClickListener {
            if (createMode) createAccount() else signIn()
        }
        modeButton.setOnClickListener { renderMode(!createMode) }
        renderMode(!AccountPreferences.hasAccount(this))
    }

    private fun renderMode(create: Boolean) {
        createMode = create
        displayNameInput.visibility = if (create) View.VISIBLE else View.GONE
        confirmPinInput.visibility = if (create) View.VISIBLE else View.GONE
        titleText.text = if (create) "Create local profile" else "Sign in"
        detailText.text = if (create) {
            "Create an account stored only on this device."
        } else {
            "Unlock your diagnostic workspace."
        }
        primaryButton.text = if (create) "Create profile" else "Sign in"
        modeButton.text = if (create) "Already have a profile? Sign in" else "Create a new local profile"
        if (!create) usernameInput.setText(AccountPreferences.username(this))
    }

    private fun createAccount() {
        val displayName = displayNameInput.text.toString().trim()
        val username = usernameInput.text.toString().trim()
        val pin = pinInput.text.toString()
        val confirmPin = confirmPinInput.text.toString()
        when {
            displayName.isBlank() -> showError("Enter a display name.")
            username.length < 3 -> showError("Username must be at least 3 characters.")
            pin.length < 4 -> showError("PIN must contain at least 4 digits.")
            pin != confirmPin -> showError("PIN entries do not match.")
            else -> {
                AccountPreferences.createAccount(
                    this,
                    displayName,
                    username,
                    pin,
                    staySignedInCheck.isChecked
                )
                openMain()
            }
        }
    }

    private fun signIn() {
        val username = usernameInput.text.toString()
        val pin = pinInput.text.toString()
        if (AccountPreferences.verify(this, username, pin)) {
            AccountPreferences.setSignedIn(this, staySignedInCheck.isChecked)
            openMain()
        } else {
            showError("Username or PIN is incorrect.")
        }
    }

    private fun openMain() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }

    private fun showError(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}
