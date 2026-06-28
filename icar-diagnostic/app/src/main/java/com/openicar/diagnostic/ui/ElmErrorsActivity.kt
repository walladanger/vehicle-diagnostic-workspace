package com.openicar.diagnostic.ui

import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.ElmAdapterLog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ElmErrorsActivity : InsetAwareActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_elm_errors)
        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }
        renderErrors()
    }

    private fun renderErrors() {
        val formatter = SimpleDateFormat("HH:mm:ss", Locale.US)
        val errors = ElmAdapterLog.recentErrors()
        findViewById<TextView>(R.id.errorsText).text =
            if (errors.isEmpty()) {
                "No adapter errors recorded."
            } else {
                errors.joinToString("\n\n") { entry ->
                    "${formatter.format(Date(entry.timestampMillis))}  ${entry.error}\n" +
                        "${entry.command}\n${entry.rawResponse.trim()}"
                }
            }
    }
}
