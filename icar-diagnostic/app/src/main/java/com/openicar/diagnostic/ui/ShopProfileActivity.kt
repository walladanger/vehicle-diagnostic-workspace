package com.openicar.diagnostic.ui

import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.openicar.diagnostic.R
import com.openicar.diagnostic.report.ShopProfile
import com.openicar.diagnostic.report.ShopProfilePreferences

/**
 * Who the customer report says it came from — the letterhead on an exported PDF.
 *
 * Everything here is optional. Left blank, reports print a generic heading, which is the
 * right default for someone scanning their own car rather than handing a customer a receipt.
 */
class ShopProfileActivity : InsetAwareActivity() {

    private lateinit var nameField: EditText
    private lateinit var straplineField: EditText
    private lateinit var phoneField: EditText
    private lateinit var emailField: EditText
    private lateinit var addressField: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
            setBackgroundColor(getColor(R.color.chrome))
        }

        root.addView(Button(this).apply {
            text = "Back"
            isAllCaps = false
            setOnClickListener { finish() }
        })

        root.addView(TextView(this).apply {
            text = "Report details"
            textSize = 22f
            setTextColor(getColor(R.color.chrome_text))
            setPadding(0, dp(12), 0, dp(2))
        })

        root.addView(TextView(this).apply {
            text = "Printed at the top of exported reports. All optional — leave blank " +
                "and reports use a generic heading."
            textSize = 13f
            setTextColor(getColor(R.color.dashboard_muted))
            setPadding(0, 0, 0, dp(8))
            setOnClickListener { explain() }
        })

        val existing = ShopProfilePreferences.load(this)
        nameField = field(root, "Name", existing.name, InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        straplineField = field(root, "Strapline", existing.strapline, InputType.TYPE_CLASS_TEXT)
        phoneField = field(root, "Phone", existing.phone, InputType.TYPE_CLASS_PHONE)
        emailField =
            field(root, "Email", existing.email, InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        addressField = field(root, "Address", existing.address, InputType.TYPE_CLASS_TEXT)

        root.addView(Button(this).apply {
            text = "Save"
            isAllCaps = false
            setOnClickListener { save() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).apply {
            topMargin = dp(16)
        })

        root.addView(Button(this).apply {
            text = "Clear all"
            isAllCaps = false
            setOnClickListener { confirmClear() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)).apply {
            topMargin = dp(8)
        })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun field(
        parent: LinearLayout,
        label: String,
        value: String,
        inputType: Int
    ): EditText {
        parent.addView(TextView(this).apply {
            text = label
            textSize = 13f
            setTextColor(getColor(R.color.dashboard_muted))
            setPadding(0, dp(12), 0, dp(2))
        })
        val edit = EditText(this).apply {
            setText(value)
            setTextColor(getColor(R.color.chrome_text))
            this.inputType = inputType
            textSize = 15f
        }
        parent.addView(edit)
        return edit
    }

    private fun save() {
        ShopProfilePreferences.save(
            this,
            ShopProfile(
                name = nameField.text.toString(),
                strapline = straplineField.text.toString(),
                phone = phoneField.text.toString(),
                email = emailField.text.toString(),
                address = addressField.text.toString()
            )
        )
        Toast.makeText(this, "Report details saved.", Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun confirmClear() {
        AlertDialog.Builder(this)
            .setTitle("Clear report details?")
            .setMessage("Reports will go back to a generic heading. Nothing else is affected.")
            .setPositiveButton("Clear") { _, _ ->
                ShopProfilePreferences.save(this, ShopProfile())
                listOf(nameField, straplineField, phoneField, emailField, addressField)
                    .forEach { it.setText("") }
                Toast.makeText(this, "Cleared.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Keep", null)
            .show()
    }

    private fun explain() {
        AlertDialog.Builder(this)
            .setTitle("Report details")
            .setMessage(
                "When you export a scan as a customer report, these details print at the " +
                    "top of the page like a letterhead.\n\n" +
                    "If you are scanning your own car there is no need to fill any of it " +
                    "in — reports simply print \"${ShopProfile.DEFAULT_HEADING}\" instead.\n\n" +
                    "Nothing here is sent anywhere. It is stored on this phone only, and " +
                    "appears solely in files you choose to export."
            )
            .setPositiveButton("Got it", null)
            .show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
