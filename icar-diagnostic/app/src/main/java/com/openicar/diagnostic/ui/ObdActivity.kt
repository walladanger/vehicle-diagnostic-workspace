package com.openicar.diagnostic.ui

import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.openicar.diagnostic.AppLogger
import com.openicar.diagnostic.ExportNaming
import com.openicar.diagnostic.R
import com.openicar.diagnostic.export.ObdReportExporter
import com.openicar.diagnostic.obd.DiagnosticTroubleCode
import com.openicar.diagnostic.obd.DtcStatus
import com.openicar.diagnostic.obd.FaultCodeTables
import com.openicar.diagnostic.obd.ObdConnectionManager
import com.openicar.diagnostic.obd.ReadinessReport
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The dedicated "OBD and Fault Codes" screen, opened from the landing page (no
 * longer buried in the Visual Dashboard). Engine-bay hero on top, a clean central
 * results window, and the five OBD actions below. Reuses the existing engine
 * (`ObdConnectionManager`) and the multi-module scan (`EcuScanActivity`).
 */
class ObdActivity : InsetAwareActivity() {

    private lateinit var results: TextView
    private lateinit var status: TextView
    private var lastReportText: String = ""
    private lateinit var connectionController: ConnectionController
    private var connecting = false

    private val connectionListener = object : ConnectionController.Listener {
        override fun onStatus(title: String, detail: String) {
            updateProjectVehiclePanel()
        }

        override fun onBusy(busy: Boolean) {
            connecting = busy
        }

        override fun onConnected() {
            connecting = false
            updateProjectVehiclePanel()
        }

        override fun onFailed(friendly: String) {
            connecting = false
            updateProjectVehiclePanel()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_obd)
        AppLogger.info("screen", "OBD and Fault Codes opened")

        results = findViewById(R.id.obdResults)
        status = findViewById(R.id.obdStatus)

        // Same engine-bay hero as the landing page, from the shared asset.
        runCatching {
            assets.open("hero/photos/cc-hero-enginebay.jpg").use(BitmapFactory::decodeStream)
        }.getOrNull()?.let { findViewById<ImageView>(R.id.obdHeroImage).setImageBitmap(it) }

        connectionController = ConnectionController(this, connectionListener)
        connectionController.register()

        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }
        findViewById<Button>(R.id.connectButton).setOnClickListener(::openConnect)
        findViewById<Button>(R.id.scanObdButton).setOnClickListener {
            startActivity(Intent(this, EcuScanActivity::class.java))
        }
        findViewById<Button>(R.id.currentCodesButton).setOnClickListener { readCurrentCodes() }
        findViewById<Button>(R.id.historyButton).setOnClickListener { showHistory() }
        findViewById<Button>(R.id.clearCodesButton).setOnClickListener { confirmClear() }
        findViewById<Button>(R.id.emissionsButton).setOnClickListener { runEmissionsTest() }
        findViewById<Button>(R.id.exportButton).setOnClickListener { chooseExportFormat() }
    }

    override fun onDestroy() {
        connectionController.unregister()
        super.onDestroy()
    }

    // ---- Export (PDF / Word / TXT / CSV) ----

    private var pendingExport: ByteArray = ByteArray(0)

    private fun chooseExportFormat() {
        if (lastReportText.isBlank()) {
            toast("Run an action first, then export the results.")
            return
        }
        val formats = ObdReportExporter.Format.values()
        val labels = arrayOf("PDF", "Word (.docx)", "Text (.txt)", "CSV")
        AlertDialog.Builder(this)
            .setTitle("Export results as")
            .setItems(labels) { _, which -> startExport(formats[which]) }
            .show()
    }

    private fun startExport(format: ObdReportExporter.Format) {
        pendingExport = runCatching {
            ObdReportExporter.export(format, "OBD report", lastReportText)
        }.getOrElse {
            toast("Could not build the ${format.name} file."); return
        }
        val name = ExportNaming.stamped(this, "obd-report", format.extension)
        startActivityForResult(
            Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType(format.mime)
                .putExtra(Intent.EXTRA_TITLE, name),
            REQUEST_EXPORT
        )
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_EXPORT && resultCode == Activity.RESULT_OK) {
            data?.data?.let(::writeExport)
        }
    }

    private fun writeExport(uri: Uri) {
        runCatching {
            contentResolver.openOutputStream(uri)?.use { it.write(pendingExport) }
                ?: error("Unable to create the file.")
        }.onSuccess { toast("Export saved.") }
            .onFailure { toast(it.message ?: "Export failed.") }
    }

    // ---- Current fault codes (Mode 03/07) ----

    private fun readCurrentCodes() {
        if (!requireConnected()) return
        busy("Reading fault codes…")
        Thread {
            val result = runCatching { ObdConnectionManager.readTroubleCodes() }
            runOnUiThread {
                idle()
                result.onSuccess { renderCodes(it) }.onFailure { fail(it) }
            }
        }.start()
    }

    private fun renderCodes(codes: List<DiagnosticTroubleCode>) {
        val sb = StringBuilder()
        sb.append(header("Fault codes"))
        if (codes.isEmpty()) {
            sb.append("No stored, pending or permanent fault codes. ✅\n")
        } else {
            sb.append("${codes.size} code${if (codes.size == 1) "" else "s"} found:\n\n")
            codes.forEach { c ->
                val desc = c.description ?: FaultCodeTables.description(c.code) ?: "No stored description."
                sb.append("• ${c.code}  (${c.status.name.lowercase()})\n    $desc\n\n")
            }
            if (codes.any { it.status == DtcStatus.PERMANENT }) {
                sb.append(
                    "About \"permanent\": the car will not let you clear these. They only " +
                        "disappear once the fault is actually fixed and the car re-runs and " +
                        "passes its own self-check on a few drives.\n\n"
                )
            }
            sb.append("Tip: use \"Scan OBD\" for a full multi-module scan with tap-for-detail.\n")
        }
        show(sb.toString())
    }

    // ---- History (last 10) ----

    private fun showHistory() {
        val vin = currentVin()
        val entries = VehicleHistoryLog.entries(this, vin).takeLast(10).reversed()
        val sb = StringBuilder(header("History — last 10"))
        if (entries.isEmpty()) {
            sb.append("No history recorded yet.\n")
        } else {
            val fmt = SimpleDateFormat("d MMM yyyy HH:mm", Locale.getDefault())
            entries.forEach { (time, text) ->
                sb.append("• ${fmt.format(Date(time))} — $text\n")
            }
        }
        show(sb.toString())
    }

    // ---- Clear codes ----

    private fun confirmClear() {
        if (!requireConnected()) return
        AlertDialog.Builder(this)
            .setTitle("Clear trouble codes?")
            .setMessage(
                "This sends the clear command (Mode 04) to the vehicle. It erases stored " +
                    "codes and freeze-frame data and resets readiness monitors. Codes listed " +
                    "as \"permanent\" will NOT be erased — only fixing the fault clears " +
                    "those. Continue?"
            )
            .setPositiveButton("Clear codes") { _, _ -> clearCodes() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun clearCodes() {
        busy("Clearing codes…")
        Thread {
            val result = runCatching { ObdConnectionManager.clearTroubleCodes() }
            runOnUiThread {
                idle()
                result.onSuccess {
                    show(header("Clear codes") + "Clear command sent. Re-read Current Fault Codes to confirm.\n")
                    toast("Clear command sent.")
                }.onFailure { fail(it) }
            }
        }.start()
    }

    // ---- Emissions readiness ----

    private fun runEmissionsTest() {
        if (!requireConnected()) return
        busy("Reading emissions readiness…")
        Thread {
            val result = runCatching { ObdConnectionManager.readReadiness() }
            runOnUiThread {
                idle()
                result.onSuccess { renderReadiness(it) }.onFailure { fail(it) }
            }
        }.start()
    }

    private fun renderReadiness(report: ReadinessReport?) {
        val sb = StringBuilder(header("Emissions readiness"))
        if (report == null) {
            sb.append("This car didn't return readiness data (Mode 01 PID 01).\n")
            show(sb.toString()); return
        }
        val verdict = when {
            report.milOn -> "❌ Check-engine light is ON — it will not pass until fixed."
            report.allComplete -> "✅ All monitors complete — ready for an emissions test."
            report.incompleteCount == 1 -> "⚠ 1 monitor not ready — most regions allow one; likely OK."
            else -> "⚠ ${report.incompleteCount} monitors not ready — drive a few cycles, then re-check."
        }
        sb.append("$verdict\n\n")
        sb.append("Confirmed emissions codes: ${report.dtcCount}\n")
        sb.append("Engine: ${if (report.compressionIgnition) "Compression (diesel)" else "Spark (petrol)"}\n\n")
        report.monitors.forEach { m ->
            val mark = when { !m.supported -> "—"; m.complete -> "✅"; else -> "⏳" }
            val state = when { !m.supported -> "not supported"; m.complete -> "complete"; else -> "not ready" }
            sb.append("$mark ${m.name} — $state\n")
        }
        show(sb.toString())
    }

    // ---- helpers ----

    private fun currentVin(): String? =
        ObdConnectionManager.vehicleIdentity?.vin?.takeIf { it.isNotBlank() }
            ?: ObdConnectionManager.vehicleInfo?.vin?.takeIf { it.isNotBlank() }
            ?: runCatching { GarageRepository(this).activeVehicle().vin }.getOrNull()

    private fun requireConnected(): Boolean {
        if (!ObdConnectionManager.isConnected) {
            toast("Connect to the adapter first.")
            show(header("Not connected") + "Connect your OBD adapter, then try again.\n")
            return false
        }
        return true
    }

    private fun header(title: String): String = "▸ $title\n\n"

    private fun show(text: String) {
        lastReportText = text
        results.text = text
        findViewById<Button>(R.id.exportButton).visibility = TextView.VISIBLE
    }

    private fun busy(message: String) {
        status.visibility = TextView.VISIBLE
        status.text = message
        setButtonsEnabled(false)
    }

    private fun idle() {
        status.visibility = TextView.GONE
        setButtonsEnabled(true)
    }

    private fun setButtonsEnabled(enabled: Boolean) {
        listOf(
            R.id.scanObdButton, R.id.currentCodesButton, R.id.historyButton,
            R.id.clearCodesButton, R.id.emissionsButton
        ).forEach { findViewById<Button>(it).isEnabled = enabled }
    }

    private fun fail(error: Throwable) {
        AppLogger.error("obd", "OBD action failed", error)
        show(header("Error") + (error.message ?: "The adapter did not respond.") + "\n")
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun openConnect(@Suppress("UNUSED_PARAMETER") view: View? = null) {
        connectionController.start()
    }

    private fun updateProjectVehiclePanel() {
        // Update UI state if needed; currently just updates button state
    }

    private companion object {
        const val REQUEST_EXPORT = 811
    }
}
