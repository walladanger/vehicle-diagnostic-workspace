package com.openicar.diagnostic.ui

import android.app.Activity
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.openicar.diagnostic.R
import com.openicar.diagnostic.records.ComboRecordDocument
import com.openicar.diagnostic.records.ComboRecordException
import com.openicar.diagnostic.records.ComboRecordRepository

class RecordViewerActivity : Activity() {
    private lateinit var titleText: TextView
    private lateinit var metaText: TextView
    private lateinit var rowsContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_record_viewer)

        titleText = findViewById(R.id.titleText)
        metaText = findViewById(R.id.metaText)
        rowsContainer = findViewById(R.id.rowsContainer)
        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }

        val value = intent.getStringExtra(EXTRA_RECORD_URI)
        if (value == null) {
            showError("No record folder was supplied.")
            return
        }
        Thread {
            try {
                val document = ComboRecordRepository(this).load(Uri.parse(value))
                runOnUiThread { render(document) }
            } catch (error: ComboRecordException) {
                runOnUiThread { showError(error.message ?: "Unable to open record.") }
            }
        }.start()
    }

    private fun render(document: ComboRecordDocument) {
        titleText.text = document.info.title.ifBlank { document.info.recordTime }
        metaText.text =
            "${document.info.carType}  |  ${document.info.path}  |  " +
                "${document.info.appVersion}  |  ${document.rows.size} rows"
        rowsContainer.removeAllViews()
        document.rows.forEach { row ->
            val rowView = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                weightSum = row.cells.filterNotNull().sumOf { it.columnWeight }.toFloat()
            }
            row.cells.filterNotNull().forEachIndexed { index, cell ->
                rowView.addView(
                    TextView(this).apply {
                        text = cell.text
                        gravity = Gravity.CENTER_VERTICAL
                        setTextColor(getColor(R.color.ink))
                        textSize = 15f
                        if (index == 0) setTypeface(typeface, Typeface.BOLD)
                        setBackgroundResource(R.drawable.grid_cell_background)
                        layoutParams = LinearLayout.LayoutParams(
                            0,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            cell.columnWeight.toFloat()
                        ).apply {
                            setMargins(0, 0, dp(8), dp(8))
                        }
                        minHeight = dp(56)
                    }
                )
            }
            rowsContainer.addView(rowView)
        }
    }

    private fun showError(message: String) {
        titleText.text = "Unable to open ComboRecord"
        metaText.text = message
        rowsContainer.removeAllViews()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_RECORD_URI = "recordUri"
    }
}
