package com.openicar.diagnostic.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.openicar.diagnostic.R
import com.openicar.diagnostic.diagnostic.DiagnosticPage
import com.openicar.diagnostic.diagnostic.SimulatedDiagnosticRuntime
import com.openicar.diagnostic.records.ComboRecordDocument
import com.openicar.diagnostic.records.ComboRecordException
import com.openicar.diagnostic.records.ComboRecordInfo
import com.openicar.diagnostic.records.ComboRecordRepository

class DiagnosticSimulatorActivity : InsetAwareActivity() {
    private lateinit var runtime: SimulatedDiagnosticRuntime
    private lateinit var pathText: TextView
    private lateinit var titleText: TextView
    private lateinit var bodyText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var continueButton: Button
    private lateinit var restartButton: Button
    private lateinit var exportButton: Button
    private lateinit var dataPanel: View
    private lateinit var dataRowsContainer: LinearLayout
    private var currentPage: DiagnosticPage? = null
    private var pendingDocument: ComboRecordDocument? = null
    private lateinit var serviceCode: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_diagnostic_simulator)

        serviceCode = intent.getStringExtra(EXTRA_SERVICE_CODE) ?: "DEMO"
        runtime = SimulatedDiagnosticRuntime(serviceCode)
        pathText = findViewById(R.id.pathText)
        titleText = findViewById(R.id.titleText)
        bodyText = findViewById(R.id.bodyText)
        progressBar = findViewById(R.id.progressBar)
        continueButton = findViewById(R.id.continueButton)
        exportButton = findViewById(R.id.exportButton)
        dataPanel = findViewById(R.id.dataPanel)
        dataRowsContainer = findViewById(R.id.dataRowsContainer)

        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }
        restartButton = findViewById(R.id.restartButton)
        restartButton.setOnClickListener {
            render(runtime.restart())
        }
        continueButton.setOnClickListener {
            render(runtime.continueProcedure())
        }
        exportButton.setOnClickListener { exportCurrentPage() }

        render(runtime.start(serviceCode))
    }

    private fun render(page: DiagnosticPage) {
        currentPage = page
        pathText.text = page.path
        titleText.text = page.title
        bodyText.text = page.body
        progressBar.progress = page.progress
        renderDataRows(page)
        continueButton.text = page.continueLabel
        val isComplete = page.progress >= 100
        continueButton.visibility = if (isComplete) View.GONE else View.VISIBLE
        restartButton.visibility = if (isComplete) View.VISIBLE else View.GONE
        exportButton.visibility =
            if (isComplete && page.gridRows.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun renderDataRows(page: DiagnosticPage) {
        dataRowsContainer.removeAllViews()
        dataPanel.visibility = if (page.gridRows.isEmpty()) View.GONE else View.VISIBLE
        page.gridRows.forEachIndexed { index, row ->
            val label = row.cells.getOrNull(0)?.text.orEmpty()
            val value = row.cells.getOrNull(1)?.text.orEmpty()
            dataRowsContainer.addView(
                LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(0, dp(10), 0, dp(10))
                    if (index > 0) {
                        background = android.graphics.drawable.ColorDrawable(getColor(R.color.surface))
                    }
                    addView(TextView(this@DiagnosticSimulatorActivity).apply {
                        text = label
                        setTextColor(getColor(R.color.muted))
                        textSize = 13f
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    addView(TextView(this@DiagnosticSimulatorActivity).apply {
                        text = value
                        setTextColor(
                            getColor(
                                if ("PASS" in value || "complete" in value.lowercase()) {
                                    R.color.brand
                                } else {
                                    R.color.ink
                                }
                            )
                        )
                        textSize = 14f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        gravity = android.view.Gravity.END
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    })
                }
            )
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_EXPORT_FOLDER || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val flags = data.flags and
            (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        try {
            contentResolver.takePersistableUriPermission(uri, flags)
        } catch (_: SecurityException) {
            Toast.makeText(this, "Persistent folder access was not granted.", Toast.LENGTH_LONG).show()
        }
        RecordFolderPreferences.set(this, uri)
        pendingDocument?.let { saveDocument(uri, it) }
        pendingDocument = null
    }

    private fun exportCurrentPage() {
        val page = currentPage ?: return
        if (page.gridRows.isEmpty()) return
        val document = ComboRecordDocument(
            info = ComboRecordInfo(
                appVersion = "V0.1.0",
                carType = "SIM",
                path = "SIM/$serviceCode/",
                recordTime = "",
                recordTotal = page.gridRows.size,
                title = page.title
            ),
            rows = page.gridRows
        )
        val savedUri = RecordFolderPreferences.get(this)
        if (savedUri != null) {
            saveDocument(savedUri, document)
        } else {
            pendingDocument = document
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                    addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                    )
                },
                REQUEST_EXPORT_FOLDER
            )
        }
    }

    private fun saveDocument(uri: Uri, document: ComboRecordDocument) {
        exportButton.isEnabled = false
        Thread {
            try {
                ComboRecordRepository(this).save(uri, document)
                runOnUiThread {
                    exportButton.isEnabled = true
                    Toast.makeText(this, R.string.record_saved, Toast.LENGTH_SHORT).show()
                }
            } catch (error: ComboRecordException) {
                runOnUiThread {
                    exportButton.isEnabled = true
                    Toast.makeText(this, error.message, Toast.LENGTH_LONG).show()
                }
            } catch (error: SecurityException) {
                runOnUiThread {
                    exportButton.isEnabled = true
                    Toast.makeText(this, "Folder access was revoked.", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    companion object {
        const val EXTRA_SERVICE_CODE = "serviceCode"
        private const val REQUEST_EXPORT_FOLDER = 602
    }
}
