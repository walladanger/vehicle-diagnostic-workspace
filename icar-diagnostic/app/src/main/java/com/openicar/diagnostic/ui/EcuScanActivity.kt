package com.openicar.diagnostic.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.StyleSpan
import android.text.style.URLSpan
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.openicar.diagnostic.AppLogger
import com.openicar.diagnostic.ExportNaming
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.DiagnosticTroubleCode
import com.openicar.diagnostic.obd.HealthScore
import com.openicar.diagnostic.obd.DtcCause
import com.openicar.diagnostic.obd.DtcDetail
import com.openicar.diagnostic.obd.EcuCategory
import com.openicar.diagnostic.obd.FaultCodeTables
import com.openicar.diagnostic.obd.EcuReferenceTables
import com.openicar.diagnostic.obd.EcuTarget
import com.openicar.diagnostic.obd.FreezeFrame
import com.openicar.diagnostic.obd.ObdConnectionManager
import com.openicar.diagnostic.obd.ReadinessReport
import com.openicar.diagnostic.obd.VehicleHealth
import com.openicar.diagnostic.obd.VinDecoder
import com.openicar.diagnostic.report.BrandedReportPdf
import com.openicar.diagnostic.report.CustomerExportPack
import com.openicar.diagnostic.report.ReportModule
import com.openicar.diagnostic.report.ReportVehicle
import com.openicar.diagnostic.report.ScanReport
import com.openicar.diagnostic.report.ShopProfilePreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    private lateinit var readinessButton: Button
    private lateinit var detectButton: Button
    private lateinit var healthGauge: HealthScoreView
    private lateinit var healthReasons: TextView
    private lateinit var reportButton: Button
    private var vehicleDesc = "car"

    // Held so a report can be built after the fact without re-scanning the car.
    private var lastModules: List<ReportModule> = emptyList()
    private var lastReadiness: ReadinessReport? = null
    private var lastFreeze: FreezeFrame? = null
    private var lastHealth: HealthScore? = null
    private var pendingExport: ByteArray? = null
    private var pendingMime = "application/pdf"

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
        root.addView(body("Modules are grouped by area — tap a category to expand. Only modules your adapter can actually reach are pre-ticked once it has probed the car."))
        root.addView(selectRow())

        // Group modules into collapsible categories (Engine, Brakes, Comfort…).
        val grouped = category.targets.groupBy { categoryFor(it.name) }
        CATEGORY_ORDER.filter { grouped.containsKey(it) }.forEach { cat ->
            val targets = grouped.getValue(cat)
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
                setPadding(dp(14), 0, 0, dp(6))
            }
            root.addView(categoryHeader(cat, targets.size, container))
            targets.forEach { target ->
                val cb = CheckBox(this).apply {
                    text = target.name
                    // Before a probe: pre-tick only the standard powertrain that ANY
                    // OBD-II dongle can reach; everything else starts unticked.
                    isChecked = target.requestId in 0x7E0..0x7E7
                    textSize = 15f
                    setTextColor(getColor(R.color.ink))
                }
                checkBoxes[target] = cb
                container.addView(cb)
            }
            // Attach the collapsible body to the layout (starts collapsed).
            root.addView(container)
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

        reportButton = Button(this).apply {
            text = "Export customer report"
            isAllCaps = false
            visibility = View.GONE
            setOnClickListener { chooseReportFormat() }
        }
        root.addView(reportButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(52)
        ).apply { topMargin = dp(8) })

        readinessButton = Button(this).apply {
            text = "Check readiness (emissions)"
            isAllCaps = false
            setOnClickListener { checkReadiness() }
        }
        root.addView(readinessButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).apply {
            topMargin = dp(8)
        })

        detectButton = Button(this).apply {
            text = "Detect reachable modules"
            isAllCaps = false
            setOnClickListener { probeReachableModules() }
        }
        root.addView(detectButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).apply {
            topMargin = dp(8)
        })

        statusView = body("")
        statusView.visibility = View.GONE
        root.addView(statusView)

        // Health score sits directly above the detailed results: the gauge answers "how bad is
        // it?" at a glance, the reasons underneath answer "why?", and the full per-module list
        // follows for anyone who wants it. Hidden until there is a scan to summarise.
        healthGauge = HealthScoreView(this).apply { visibility = View.GONE }
        root.addView(
            healthGauge,
            LinearLayout.LayoutParams(dp(210), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(16)
                gravity = Gravity.CENTER_HORIZONTAL
            }
        )
        healthReasons = body("").apply {
            visibility = View.GONE
            setPadding(0, dp(8), 0, 0)
        }
        root.addView(healthReasons)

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
            setOnClickListener { checkBoxes.filterValues { it.isEnabled }.values.forEach { it.isChecked = true } }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(Button(this@EcuScanActivity).apply {
            text = "Select none"; isAllCaps = false
            setOnClickListener { checkBoxes.values.forEach { it.isChecked = false } }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    }

    /** A collapsible category heading that shows/hides its module [container]. */
    private fun categoryHeader(name: String, count: Int, container: LinearLayout): View {
        var expanded = false
        val header = TextView(this).apply {
            textSize = 16f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(getColor(R.color.accent))
            setPadding(0, dp(12), 0, dp(4))
        }
        fun render() {
            header.text = "${if (expanded) "▾" else "▸"}  $name  ($count)"
            container.visibility = if (expanded) View.VISIBLE else View.GONE
        }
        render()
        header.setOnClickListener { expanded = !expanded; render() }
        return header
    }

    /** Bucket a module name into a user-facing category by keyword. */
    private fun categoryFor(name: String): String {
        val n = name.lowercase()
        return when {
            listOf("engine", "powertrain", "motor", "reductant", "adblue").any { it in n } -> "Engine"
            listOf("transmission", "gear", "clutch", "all-wheel").any { it in n } -> "Transmission"
            listOf("abs", "brake", "esp", "wheel brake").any { it in n } -> "Brakes & Chassis"
            listOf("steer", "suspension", "damp", "ride control", "level").any { it in n } -> "Steering & Suspension"
            listOf("airbag", "pretension", "seatbelt", "crash", "occupant").any { it in n } -> "Safety"
            listOf("assist", "camera", "cruise", "lane", "park", "night vision", "radar", "image proces", "driver-assist").any { it in n } -> "Driver assist"
            listOf("radio", "navig", "sound", "media", "infotain", "telephone", "telematics", "amplifier", "tuner", "tv ").any { it in n } -> "Instruments & Infotainment"
            listOf("instrument", "cluster", "dash", "tacho", "head-up", "display").any { it in n } -> "Instruments & Infotainment"
            listOf("battery", "charger", "energy").any { it in n } -> "Electrical"
            listOf("gateway", "central electron", "lock", "immob", "kessy", "comfort", "door", "roof", "seat", "trunk", "deck", "mirror", "heater", "climate", "air condi", "armrest", "access", "sliding", "central module").any { it in n } -> "Comfort & Body"
            else -> "Other"
        }
    }

    /**
     * Ask the adapter which modules actually respond, then pre-tick only those and
     * disable/dim the rest — so the list reflects what this car+dongle can really read.
     */
    private fun probeReachableModules() {
        if (!ObdConnectionManager.isConnected) {
            toast("Connect to the adapter first.")
            return
        }
        detectButton.isEnabled = false
        scanButton.isEnabled = false
        statusView.visibility = View.VISIBLE
        statusView.text = "Checking which modules your adapter can reach… (this can take a minute)"
        AppLogger.info("scan", "Module presence probe started (${category.targets.size} modules)")
        Thread {
            val reachable = runCatching { ObdConnectionManager.probeModules(category.targets) }
                .getOrDefault(emptySet())
            runOnUiThread {
                statusView.visibility = View.GONE
                detectButton.isEnabled = true
                scanButton.isEnabled = true
                checkBoxes.forEach { (target, cb) ->
                    val ok = target in reachable
                    cb.isChecked = ok
                    cb.isEnabled = ok
                    cb.alpha = if (ok) 1f else 0.4f
                }
                toast(
                    if (reachable.isEmpty()) "No modules responded — check the connection."
                    else "${reachable.size} reachable module${if (reachable.size == 1) "" else "s"} pre-selected."
                )
            }
        }.start()
    }

    private companion object {
        const val REQUEST_EXPORT_REPORT = 4101
        val CATEGORY_ORDER = listOf(
            "Engine", "Transmission", "Brakes & Chassis", "Steering & Suspension",
            "Safety", "Driver assist", "Instruments & Infotainment",
            "Comfort & Body", "Electrical", "Other"
        )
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
        reportButton.visibility = View.GONE
        healthGauge.visibility = View.GONE
        healthReasons.visibility = View.GONE
        healthGauge.clear()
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
            // Readiness feeds the health score, so read it as part of the scan rather than
            // making the owner press the separate button. Failure is fine — the score simply
            // leaves monitors out of the reckoning.
            val readiness = if (results.isSuccess) {
                runOnUiThread { statusView.text = "Reading readiness monitors…" }
                runCatching { ObdConnectionManager.readReadiness() }.getOrNull()
            } else {
                null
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
        readiness: ReadinessReport? = null
    ) {
        val totalCodes = results.sumOf { it.codes.size }
        clearButton.visibility = if (totalCodes > 0) View.VISIBLE else View.GONE

        // Keep the scan so a report can be exported later without going back to the car.
        lastModules = results.map {
            ReportModule(it.target.name, it.codes, reachable = it.error == null)
        }
        lastReadiness = readiness
        lastFreeze = freeze
        reportButton.visibility = View.VISIBLE

        showHealthScore(results.flatMap { it.codes }, readiness)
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
            when {
                r.error != null -> sb.append("   No response from this module.\n\n")
                r.codes.isEmpty() -> sb.append("   No trouble codes.\n\n")
                else -> {
                    r.codes.forEach { code -> appendCode(sb, code) }
                    sb.append("\n")
                }
            }
        }
        appendFreezeFrame(sb, freeze)
        resultsView.text = sb
        resultsView.movementMethod = LinkMovementMethod.getInstance()
    }

    // ----------------------------------------------------------- customer report

    private fun chooseReportFormat() {
        if (lastModules.isEmpty()) {
            toast("Run a scan first, then export the report.")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Export report")
            .setItems(arrayOf("PDF only", "Full pack (PDF + CSV + JSON)")) { _, which ->
                if (which == 0) exportPdf() else exportPack()
            }
            .show()
    }

    /** Gather the last scan into the report model the writers read from. */
    private fun buildReport(): ScanReport {
        val identity = ObdConnectionManager.vehicleIdentity
        return ScanReport(
            shop = ShopProfilePreferences.load(this),
            vehicle = ReportVehicle(
                description = vehicleDesc,
                vin = identity?.vin,
                manufacturer = identity?.manufacturer
            ),
            generatedAt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()),
            appVersion = ExportNaming.appVersion(this),
            modules = lastModules,
            health = lastHealth,
            readiness = lastReadiness,
            freezeFrame = lastFreeze
        )
    }

    private fun exportPdf() {
        val report = buildReport()
        pendingExport = runCatching { BrandedReportPdf.render(report) }.getOrElse {
            AppLogger.error("scan", "Report PDF failed", it)
            toast("Could not build the PDF.")
            return
        }
        pendingMime = "application/pdf"
        askWhereToSave(ExportNaming.stamped(this, "scan-report", "pdf"))
    }

    private fun exportPack() {
        val report = buildReport()
        pendingExport = runCatching { CustomerExportPack.build(this, report) }.getOrElse {
            AppLogger.error("scan", "Report pack failed", it)
            toast("Could not build the export pack.")
            return
        }
        pendingMime = "application/zip"
        askWhereToSave(CustomerExportPack.packName(this))
    }

    private fun askWhereToSave(name: String) {
        startActivityForResult(
            Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType(pendingMime)
                .putExtra(Intent.EXTRA_TITLE, name),
            REQUEST_EXPORT_REPORT
        )
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_EXPORT_REPORT || resultCode != Activity.RESULT_OK) return
        val uri = data?.data ?: return
        val bytes = pendingExport ?: return
        runCatching {
            contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: error("Unable to create the file.")
        }.onSuccess {
            AppLogger.info("scan", "Report exported (${bytes.size} bytes)")
            toast("Report saved.")
        }.onFailure {
            AppLogger.error("scan", "Report export failed", it)
            toast(it.message ?: "Export failed.")
        }
        pendingExport = null
    }

    /** Show the gauge plus the plain-English reasons behind the number. */
    private fun showHealthScore(
        codes: List<DiagnosticTroubleCode>,
        readiness: ReadinessReport?
    ) {
        val health = VehicleHealth.score(codes, readiness)
        lastHealth = health
        AppLogger.info("scan", "Health score ${health.score} (${health.band.label})")

        healthGauge.visibility = View.VISIBLE
        healthGauge.setScore(health)

        healthReasons.text = if (health.isClean) {
            health.summary()
        } else {
            buildString {
                append("Vehicle health: ").append(health.score).append("/100\n")
                health.deductions.forEach { append("• ").append(it.reason).append('\n') }
                if (readiness == null) {
                    append("\nThis car didn't return readiness data, so emissions monitors ")
                    append("aren't included in the score.")
                }
            }.trimEnd()
        }
        healthReasons.visibility = View.VISIBLE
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
        // The rich detail is keyed on the plain generic code, without any UDS
        // failure-type suffix (e.g. "P0420-64" → "P0420").
        val baseCode = code.code.substringBefore("-")
        val detail = FaultCodeTables.detail(baseCode)
        sb.append("   • ")
        val codeStart = sb.length
        sb.append(code.code)
        if (detail != null) {
            sb.setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) = showDetailDialog(code.code, detail)
            }, codeStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        sb.setSpan(StyleSpan(android.graphics.Typeface.BOLD), codeStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.append("  (${code.status.name.lowercase()})")
        if (detail != null) sb.append("   ▸ tap for details")
        sb.append("\n")
        sb.append("      $desc\n")
        sb.append("      ")
        appendLink(sb, "Meaning & how to fix", meaningUrl(code, desc))
        sb.append("   ·   ")
        appendLink(sb, "Find the part", partUrl(code))
        sb.append("   ·   ")
        appendLink(sb, "Parts near me", nearMeUrl())
        sb.append("\n\n")
    }

    /** Rich generic detail for a code, from the bundled OBDex-derived dataset. */
    private fun showDetailDialog(code: String, detail: DtcDetail) {
        val body = SpannableStringBuilder()
        detail.title?.let { appendBold(body, it); body.append("\n\n") }
        detail.description?.let { body.append(it); body.append("\n\n") }

        if (detail.causes.isNotEmpty()) {
            appendBold(body, "Likely causes\n")
            detail.causes.forEach { c: DtcCause ->
                val chance = c.likelihood?.let { " (${it.lowercase()})" } ?: ""
                body.append("   • ${c.label}$chance\n")
            }
            body.append("\n")
        }
        if (detail.components.isNotEmpty()) {
            appendBold(body, "Parts involved\n")
            body.append("   ${detail.components.joinToString(", ")}\n\n")
        }

        val repairBits = buildList {
            detail.difficulty?.let { add("Difficulty: ${it.replaceFirstChar(Char::uppercase)}") }
            detail.costText?.let { add("Est. parts: $it") }
            detail.hoursText?.let { add("Labour: $it") }
            detail.diyPossible?.let { add(if (it) "DIY: possible" else "DIY: not advised") }
        }
        if (repairBits.isNotEmpty()) {
            appendBold(body, "Repair estimate\n")
            repairBits.forEach { body.append("   • $it\n") }
            body.append("\n")
        }

        val flagBits = buildList {
            if (detail.mil == true) add("Turns on the check-engine light")
            if (detail.emissionsRelevant == true) add("Emissions-related (can fail a smog/MOT test)")
            if (detail.limpModePossible == true) add("May trigger reduced-power / limp mode")
        }
        if (flagBits.isNotEmpty()) {
            appendBold(body, "Good to know\n")
            flagBits.forEach { body.append("   • $it\n") }
        }

        AlertDialog.Builder(this)
            .setTitle(code)
            .setMessage(body.trim())
            .setPositiveButton("Close", null)
            .setNeutralButton("Search online") { _, _ ->
                val q = "$code ${detail.title ?: ""} $vehicleDesc meaning how to fix"
                startActivity(
                    android.content.Intent(
                        android.content.Intent.ACTION_VIEW,
                        Uri.parse("https://www.google.com/search?q=${Uri.encode(q)}")
                    )
                )
            }
            .show()
    }

    private fun appendBold(sb: SpannableStringBuilder, text: String) {
        val start = sb.length
        sb.append(text)
        sb.setSpan(StyleSpan(android.graphics.Typeface.BOLD), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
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

    private fun checkReadiness() {
        if (!ObdConnectionManager.isConnected) {
            toast("Connect to the adapter before checking readiness.")
            return
        }
        readinessButton.isEnabled = false
        statusView.visibility = View.VISIBLE
        statusView.text = "Reading emissions readiness…"
        AppLogger.info("scan", "Readiness monitors requested")
        Thread {
            val report = runCatching { ObdConnectionManager.readReadiness() }
            runOnUiThread {
                readinessButton.isEnabled = true
                statusView.visibility = View.GONE
                report.onSuccess { showReadinessDialog(it) }.onFailure {
                    AppLogger.error("scan", "Readiness read failed", it)
                    toast("Couldn't read readiness: ${it.message ?: "no response"}")
                }
            }
        }.start()
    }

    /**
     * Plain-language "will it pass a smog / MOT emissions test?" view of Mode 01 PID 01.
     * A car is generally ready when every supported monitor has finished self-testing
     * (most areas allow one or two incomplete monitors, but zero is the safe target).
     */
    private fun showReadinessDialog(report: ReadinessReport?) {
        if (report == null) {
            AlertDialog.Builder(this)
                .setTitle("Emissions readiness")
                .setMessage("This car didn't return readiness data (Mode 01 PID 01). Some older or non-OBD-II vehicles don't support it.")
                .setPositiveButton("Close", null)
                .show()
            return
        }
        AppLogger.info(
            "scan",
            "Readiness mil=${report.milOn} dtc=${report.dtcCount} " +
                "incomplete=${report.incompleteCount} " +
                report.supportedMonitors.joinToString { "${it.name}=${if (it.complete) "ok" else "not ready"}" }
        )
        val body = SpannableStringBuilder()
        val verdict = when {
            report.milOn -> "❌ Check-engine light is ON — it will not pass until that's fixed."
            report.allComplete -> "✅ All monitors complete — ready for an emissions test."
            report.incompleteCount == 1  -> "⚠ 1 monitor not ready — most regions allow one; likely OK, but drive a bit more to be safe."
            else -> "⚠ ${report.incompleteCount} monitors not ready — drive a few normal cycles, then re-check before testing."
        }
        appendBold(body, verdict)
        body.append("\n\n")
        body.append("Confirmed emissions codes: ${report.dtcCount}\n")
        body.append("Engine type: ${if (report.compressionIgnition) "Compression (diesel)" else "Spark (petrol)"}\n\n")

        appendBold(body, "Monitors\n")
        report.monitors.forEach { m ->
            val mark = when {
                !m.supported -> "—"
                m.complete -> "✅"
                else -> "⏳"
            }
            val state = when {
                !m.supported -> "not supported on this car"
                m.complete -> "complete"
                else -> "not ready"
            }
            body.append("   $mark ${m.name} — $state\n")
        }

        AlertDialog.Builder(this)
            .setTitle("Emissions readiness")
            .setMessage(body.trim())
            .setPositiveButton("Close", null)
            .show()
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
