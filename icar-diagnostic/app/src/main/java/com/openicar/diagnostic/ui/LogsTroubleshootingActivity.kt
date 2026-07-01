package com.openicar.diagnostic.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.Switch
import android.widget.Toast
import com.openicar.diagnostic.AppLogger
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.ElmAdapterLog

class LogsTroubleshootingActivity : InsetAwareActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_logs_troubleshooting)
        AppLogger.info("screen", "Logs and troubleshooting opened")

        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }

        val verboseLoggingSwitch = findViewById<Switch>(R.id.verboseLoggingSwitch)
        verboseLoggingSwitch.isChecked = AppLogger.verboseEnabled
        verboseLoggingSwitch.setOnCheckedChangeListener { _, checked ->
            AppLogger.setVerboseEnabled(checked)
        }
        findViewById<Button>(R.id.exportAppLogButton).setOnClickListener {
            createDocument("app-troubleshooting-log.txt", REQUEST_EXPORT_APP_LOG)
        }
        findViewById<Button>(R.id.clearAppLogButton).setOnClickListener {
            AppLogger.clear()
            toast("App log cleared.")
        }
        findViewById<Button>(R.id.exportAdapterLogButton).setOnClickListener {
            createDocument("adapter-log.txt", REQUEST_EXPORT_ADAPTER_LOG)
        }
        findViewById<Button>(R.id.elmErrorsButton).setOnClickListener {
            startActivity(Intent(this, ElmErrorsActivity::class.java))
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

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != Activity.RESULT_OK) return
        when (requestCode) {
            REQUEST_EXPORT_APP_LOG -> data?.data?.let { writeText(it, AppLogger.exportText()) }
            REQUEST_EXPORT_ADAPTER_LOG -> data?.data?.let { writeText(it, ElmAdapterLog.exportText()) }
        }
    }

    private fun writeText(uri: Uri, text: String) {
        runCatching {
            contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(text.toByteArray(Charsets.UTF_8))
            } ?: error("Unable to open the export file.")
        }.onSuccess {
            AppLogger.info("settings", "Log exported")
            toast("Log exported.")
        }.onFailure {
            AppLogger.error("settings", "Log export failed", it)
            toast(it.message ?: "Unable to export log.")
        }
    }

    private fun toast(message: String) =
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    companion object {
        private const val REQUEST_EXPORT_APP_LOG = 761
        private const val REQUEST_EXPORT_ADAPTER_LOG = 762
    }
}
