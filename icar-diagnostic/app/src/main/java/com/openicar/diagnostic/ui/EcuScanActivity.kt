package com.openicar.diagnostic.ui

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.URLSpan
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.openicar.diagnostic.AppLogger
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.DiagnosticTroubleCode
import com.openicar.diagnostic.obd.DtcStatus
import com.openicar.diagnostic.obd.EcuCategory
import com.openicar.diagnostic.obd.EcuReferenceTables
import com.openicar.diagnostic.obd.EcuTarget
import com.openicar.diagnostic.obd.FreezeFrame
import com.openicar.diagnostic.obd.ObdConnectionManager
import com.openicar.diagnostic.obd.ReadinessStatus
import com.openicar.diagnostic.obd.VinDecoder

/**
 * Multi-ECU trouble-code scan. Shows the ECU set that matches the connected car (VW group
 * gets its module map; anything else gets the standard OBD-II set) as a checkbox list, so
 * the user scans as many or as few modules as they like. Each code is presented with its
 * meaning and links to look up the fix and source the part locally and online.
 */
class EcuScanActivity : InsetAwareActivity() {

    private lateinit var category: EcuCategory
    private val checkBoxes = mutableMapOf<EcuTarget, CheckBox>()
    private lateinit var resultsView: TextView
    private lateinit var statusView: TextView
    private lateinit var scanButton: Button
    private lateinit var clearButton: Button
    private var vehicleDesc = "car"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLogger.info("screen", "ECU scan opened")

        val manufacturer = ObdConnectionManager.vehicleIdentity?.manufacturer
            ?: runCatching { GarageRepository(this).activeVehicle().manufacturer }.getOrNull()
        category = EcuReferenceTables.forManufacturer(manufacturer)
        vehicleDesc = buildVehicleDescription(manufacturer)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.canvas))
            setPadding(dp(18), dp(16), dp(18), dp(24))
        }

        root.addView(rowBack())
        root.addView(title("Scan trouble codes"))
        root.addView(body("Vehicle profile: ${category.label}" +
            (ObdConnectionManager.vehicleIdentity?.vin?.let { "\nVIN $it" } ?: "")))

        if (!ObdConnectionManager.isConnected) {
            root.addView(body("No adapter is connected. Connect to your car first, then come back to scan."))
        }

        root.addView(section("Choose the modules to scan"))
        root.addView(body("Tick as many or as few ECUs as you want. Modules your car doesn't have simply report no data."))
        root.addView(selectRow())
        category.targets.forEach { target ->
            val cb = CheckBox(this).apply {
                text = target.name
                isChecked = true
                textSize = 15f
                setTextColor(getColor(R.color.ink))
            }
            checkBoxes[target] = cb
            root.addView(cb)
        }

        scanButton = Button(this).apply {
            text = "Scan selected modules"
            isAllCaps = false
            setOnClickListener { startScan() }
        }
        root.addView(scanButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).apply {
            topMargin = dp(14)
        })

        clearButton = Button(this).apply {
            text = "Clear codes"
            isAllCaps = false
            visibility = View.GONE
            setOnClickListener { confirmClear() }
        }
        root.addView(clearButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).apply {
            topMargin = dp(8)
        })

        root.addView(Button(this).apply {
            text = "On-board monitor tests (Mode 06)…"
            isAllCaps = false
            setOnClickListener { startActivity(Intent(this@EcuScanActivity, Mode06Activity::class.java)) }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).apply {
            topMargin = dp(8)
        })

        statusView = body("")
        statusView.visibility = View.GONE
        root.addView(statusView)

        resultsView = TextView(this).apply {
            textSize = 14f
            setTextColor(getColor(R.color.ink))
            setPadding(0, dp(12), 0, 0)
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        root.addView(resultsView)

        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun selectRow(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(Button(this@EcuScanActivity).apply {
            text = "Select all"; isAllCaps = false
            setOnClickListener { checkBoxes.values.forEach { it.isChecked = true } }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(Button(this@EcuScanActivity).apply {
            text = "Select none"; isAllCaps = false
            setOnClickListener { checkBoxes.values.forEach { it.isChecked = false } }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    }

    private fun startScan() {
        if (!ObdConnectionManager.isConnected) {
            toast("Connect to the adapter before scanning.")
            return
        }
        val selected = category.targets.filter { checkBoxes[it]?.isChecked == true }
        if (selected.isEmpty()) {
            toast("Tick at least one module to scan.")
            return
        }
        scanButton.isEnabled = false
        clearButton.visibility = View.GONE
        resultsView.text = ""
        statusView.visibility = View.VISIBLE
        statusView.text = "Starting scan…"
        AppLogger.info("scan", "ECU scan started modules=${selected.joinToString { it.name }}")

        Thread {
            val results = runCatching {
                ObdConnectionManager.scanModules(selected) { target ->
                    runOnUiThread { statusView.text = "Scanning ${target.name}…" }
                }
            }
            // Freeze frame only exists when a code is stored, so only bother reading it then.
            val freeze = results.getOrNull()
                ?.takeIf { list -> list.sumOf { it.codes.size } > 0 }
                ?.let {
                    runOnUiThread { statusView.text = "Reading freeze frame…" }
                    runCatching { ObdConnectionManager.readFreezeFrame() }.getOrNull()
                }
            // Readiness (Mode 01 PID 01) isn't tied to any one module - read it once per scan.
            val readiness = results.getOrNull()?.let {
                runOnUiThread { statusView.text = "Reading readiness monitors…" }
                runCatching { ObdConnectionManager.readReadiness() }.getOrNull()
            }
            runOnUiThread {
                scanButton.isEnabled = true
                statusView.visibility = View.GONE
                results.onSuccess { render(it, freeze, readiness) }.onFailure {
                    resultsView.text = "Scan could not run.\n\n${it.message ?: "The adapter did not respond."}"
                }
            }
        }.start()
    }

    private fun render(
        results: List<ObdConnectionManager.ModuleScanResult>,
        freeze: FreezeFrame? = null,
        readiness: ReadinessStatus? = null
    ) {
        val totalCodes = results.sumOf { it.codes.size }
        clearButton.visibility = if (totalCodes > 0) View.VISIBLE else View.GONE
        AppLogger.info("scan", "ECU scan complete modules=${results.size} codes=$totalCodes")
        results.forEach { r ->
            AppLogger.info("scan", "  ${r.target.name}: " +
                (r.error?.let { "error $it" } ?: r.codes.joinToString { it.code }.ifBlank { "no codes" }))
        }

        val sb = SpannableStringBuilder()
        sb.append("Scan complete — $totalCodes trouble code${if (totalCodes == 1) "" else "s"} found.\n")
        sb.append("(Full results saved to the app log.)\n\n")
        results.forEach { r ->
            sb.append("▾ ${r.target.name}\n")
            val nonPermanent = r.codes.filter { it.status != DtcStatus.PERMANENT }
            when {
                r.error != null -> sb.append("   No response from this module.\n\n")
                r.codes.isEmpty() -> sb.append("   No trouble codes.\n\n")
                nonPermanent.isEmpty() -> sb.append("   No stored or pending codes.\n\n")
                else -> {
                    nonPermanent.forEach { code -> appendCode(sb, code) }
                    sb.append("\n")
                }
            }
        }
        appendPermanentCodes(sb, results)
        appendFreezeFrame(sb, freeze)
        appendReadiness(sb, readiness)
        resultsView.text = sb
        resultsView.movementMethod = LinkMovementMethod.getInstance()
    }

    /**
     * Readiness monitors: the car's own self-tests, same thing an emissions inspection checks.
     * "Not complete" just means the car hasn't driven the conditions to finish that test yet -
     * it is NOT a fault, so never phrase it as one. Only unsupported-vs-supported matters; an
     * unsupported monitor is normal on many vehicles and isn't shown as a problem.
     */
    private fun appendReadiness(sb: SpannableStringBuilder, readiness: ReadinessStatus?) {
        if (readiness == null) return
        val supported = readiness.supportedMonitors
        if (supported.isEmpty()) return
        sb.append("✅ Readiness monitors")
        sb.append(if (readiness.readyForEmissions) " — ready for emissions\n" else " — not all complete yet\n")
        supported.forEach { monitor ->
            val state = if (monitor.ready) "complete" else "not complete"
            sb.append("   • ${monitor.name}: $state\n")
        }
        sb.append("\n")
    }

    /**
     * Permanent codes (Mode 0A) are confirmed faults the car keeps until it re-runs and
     * passes the related monitor itself — clearing codes or disconnecting the battery does
     * NOT remove them. They're already read as part of each module scan; call this out
     * separately so the owner doesn't mistake them for an ordinary code that "clear" will fix.
     */
    private fun appendPermanentCodes(sb: SpannableStringBuilder, results: List<ObdConnectionManager.ModuleScanResult>) {
        val permanent = results.flatMap { r -> r.codes.filter { it.status == DtcStatus.PERMANENT } }
        if (permanent.isEmpty()) return
        sb.append("🔒 Permanent codes (won't clear until the car passes the related monitor)\n")
        permanent.forEach { code -> appendCode(sb, code) }
        sb.append("\n")
    }

    private fun appendFreezeFrame(sb: SpannableStringBuilder, freeze: FreezeFrame?) {
        if (freeze == null || freeze.isEmpty) return
        val heading = freeze.triggerCode
            ?.let { "❄ Freeze frame (captured when $it set)\n" }
            ?: "❄ Freeze frame (snapshot when the code set)\n"
        sb.append(heading)
        sb.append("   What the engine was doing at the moment the fault happened:\n")
        if (freeze.values.isEmpty()) {
            sb.append("   (No sensor values stored in the freeze frame.)\n\n")
        } else {
            freeze.values.forEach { v ->
                sb.append("   • ${v.name}: ${"%.1f".format(v.value)} ${v.unit}\n")
            }
            sb.append("\n")
        }
        AppLogger.info(
            "scan",
            "Freeze frame trigger=${freeze.triggerCode ?: "?"} " +
                freeze.values.joinToString { "${it.name}=${"%.1f".format(it.value)}${it.unit}" }
        )
    }

    private fun appendCode(sb: SpannableStringBuilder, code: DiagnosticTroubleCode) {
        val desc = code.description ?: "No stored description — look it up below."
        sb.append("   • ${code.code}  (${code.status.name.lowercase()})\n")
        sb.append("      $desc\n")
        sb.append("      ")
        appendLink(sb, "Meaning & how to fix", meaningUrl(code, desc))
        sb.append("   ·   ")
        appendLink(sb, "Find the part", partUrl(code))
        sb.append("   ·   ")
        appendLink(sb, "Parts near me", nearMeUrl())
        sb.append("\n\n")
    }

    private fun confirmClear() {
        if (!ObdConnectionManager.isConnected) {
            toast("Connect to the adapter before clearing codes.")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Clear trouble codes?")
            .setMessage(
                "This sends the clear command (Mode 04) to the vehicle. It erases stored " +
                    "codes and freeze-frame data and resets readiness monitors. Save or note " +
                    "anything you need first. Continue?"
            )
            .setPositiveButton("Clear codes") { _, _ -> clearCodes() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun clearCodes() {
        clearButton.isEnabled = false
        statusView.visibility = View.VISIBLE
        statusView.text = "Clearing codes…"
        AppLogger.info("scan", "Clear trouble codes requested from scan screen")
        Thread {
            val result = runCatching { ObdConnectionManager.clearTroubleCodes() }
            runOnUiThread {
                clearButton.isEnabled = true
                statusView.visibility = View.GONE
                result.onSuccess {
                    AppLogger.info("scan", "Clear command sent")
                    toast("Clear command sent. Re-scanning to confirm…")
                    startScan()
                }.onFailure {
                    AppLogger.error("scan", "Clear codes failed", it)
                    toast("Unable to clear: ${it.message ?: "no response"}")
                }
            }
        }.start()
    }

    private fun appendLink(sb: SpannableStringBuilder, label: String, url: String) {
        val start = sb.length
        sb.append(label)
        sb.setSpan(URLSpan(url), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun meaningUrl(code: DiagnosticTroubleCode, desc: String): String {
        val q = "${code.code} ${desc} $vehicleDesc meaning how to fix"
        return "https://www.google.com/search?q=${Uri.encode(q)}"
    }

    private fun partUrl(code: DiagnosticTroubleCode): String {
        val q = "${code.code} repair part $vehicleDesc"
        return "https://www.google.com/search?tbm=shop&q=${Uri.encode(q)}"
    }

    private fun nearMeUrl(): String =
        "https://www.google.com/maps/search/${Uri.encode("auto parts store near me")}"

    private fun buildVehicleDescription(manufacturer: String?): String {
        val vin = ObdConnectionManager.vehicleIdentity?.vin
        val decoded = vin?.let { VinDecoder.decode(it) }
        return when {
            decoded != null -> "${decoded.manufacturer} ${decoded.modelYear ?: ""}".trim()
            !manufacturer.isNullOrBlank() -> manufacturer
            else -> "car"
        }
    }

    // ---- small view helpers ----
    private fun rowBack(): View = Button(this).apply {
        text = "‹ Back"; isAllCaps = false
        setOnClickListener { finish() }
    }
    private fun title(text: String) = TextView(this).apply {
        this.text = text; textSize = 22f; setTypeface(null, android.graphics.Typeface.BOLD)
        setTextColor(getColor(R.color.ink)); setPadding(0, dp(10), 0, dp(4))
    }
    private fun section(text: String) = TextView(this).apply {
        this.text = text; textSize = 16f; setTypeface(null, android.graphics.Typeface.BOLD)
        setTextColor(getColor(R.color.accent)); setPadding(0, dp(18), 0, dp(2))
    }
    private fun body(text: String) = TextView(this).apply {
        this.text = text; textSize = 13f; setTextColor(getColor(R.color.muted)); setPadding(0, dp(4), 0, dp(4))
    }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
