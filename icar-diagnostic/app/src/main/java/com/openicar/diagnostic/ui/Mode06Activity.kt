package com.openicar.diagnostic.ui

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.openicar.diagnostic.AppLogger
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.Mode06Result
import com.openicar.diagnostic.obd.ObdConnectionManager

/**
 * Read-only Mode 06 ("on-board monitor test results") screen. This is deliberately a raw
 * table, not a pass/fail report: which monitor IDs a car supports, and what each test ID
 * (TID) / unit-and-scaling ID (UAID) actually measures, is manufacturer-specific and this
 * app doesn't have a verified reference table for it yet. Showing the raw numbers is honest;
 * inventing human labels or "PASS"/"FAIL" wording here would risk telling the owner
 * something false. See Work Order 3 in the migration handoff docs.
 */
class Mode06Activity : InsetAwareActivity() {

    private lateinit var statusView: TextView
    private lateinit var resultsView: TextView
    private lateinit var runButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLogger.info("screen", "Mode 06 monitor test screen opened")

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.canvas))
            setPadding(dp(18), dp(16), dp(18), dp(24))
        }

        root.addView(rowBack())
        root.addView(title("On-board monitor tests"))
        root.addView(
            body(
                "Mode 06 raw test results — the same self-check data behind readiness " +
                    "monitors, at the individual test level. Values shown here are exactly what " +
                    "the car sent, with no unit conversion or pass/fail wording applied: the " +
                    "meaning of each test ID differs by manufacturer, and this app doesn't have " +
                    "a verified reference table for your ECU yet. “Within range” only " +
                    "compares the raw value against the raw limits the car itself reported."
            )
        )

        if (!ObdConnectionManager.isConnected) {
            root.addView(body("No adapter is connected. Connect to your car first, then come back here."))
        }

        runButton = Button(this).apply {
            text = "Check monitor IDs 01–0A"
            isAllCaps = false
            setOnClickListener { runScan() }
        }
        root.addView(runButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).apply {
            topMargin = dp(14)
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

    private fun runScan() {
        if (!ObdConnectionManager.isConnected) {
            toast("Connect to the adapter before running this.")
            return
        }
        runButton.isEnabled = false
        resultsView.text = ""
        statusView.visibility = View.VISIBLE
        statusView.text = "Checking monitor 01…"
        AppLogger.info("mode06", "On-board monitor scan started")

        Thread {
            val results = MONITOR_IDS.mapNotNull { monitorId ->
                runOnUiThread {
                    statusView.text = "Checking monitor ${hex2(monitorId)}…"
                }
                runCatching { ObdConnectionManager.readOnBoardMonitor(monitorId) }.getOrNull()
            }
            runOnUiThread {
                runButton.isEnabled = true
                statusView.visibility = View.GONE
                render(results)
            }
        }.start()
    }

    private fun render(results: List<Mode06Result>) {
        val withTests = results.filter { it.tests.isNotEmpty() }
        AppLogger.info("mode06", "Scan complete monitorsWithData=${withTests.size}")

        val sb = StringBuilder()
        if (withTests.isEmpty()) {
            sb.append(
                "No data back from monitor IDs 01–0A. Either this car doesn't support " +
                    "Mode 06, or it uses different monitor IDs than this app currently checks."
            )
        } else {
            sb.append("${withTests.sumOf { it.tests.size }} test result(s) across ${withTests.size} monitor(s).\n\n")
            withTests.forEach { result ->
                sb.append("▾ Monitor ${hex2(result.monitorId)}\n")
                result.tests.forEach { test ->
                    val range = when (test.withinLimits) {
                        true -> "within range"
                        false -> "outside range"
                        null -> "no comparable limit"
                    }
                    sb.append(
                        "   • TID ${hex2(test.testId)}  UAID ${hex2(test.unitAndScalingId)}" +
                            "  value 0x${hex4(test.value)}" +
                            "  min ${test.minLimit?.let { "0x${hex4(it)}" } ?: "—"}" +
                            "  max ${test.maxLimit?.let { "0x${hex4(it)}" } ?: "—"}" +
                            "  ($range)\n"
                    )
                }
                sb.append("\n")
            }
        }
        resultsView.text = sb.toString()
    }

    private fun hex2(value: Int) = value.toString(16).padStart(2, '0').uppercase()
    private fun hex4(value: Int) = value.toString(16).padStart(4, '0').uppercase()

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    // ---- small view helpers (same pattern as EcuScanActivity) ----
    private fun rowBack(): View = Button(this).apply {
        text = "‹ Back"; isAllCaps = false
        setOnClickListener { finish() }
    }
    private fun title(text: String) = TextView(this).apply {
        this.text = text; textSize = 22f; setTypeface(null, android.graphics.Typeface.BOLD)
        setTextColor(getColor(R.color.ink)); setPadding(0, dp(10), 0, dp(4))
    }
    private fun body(text: String) = TextView(this).apply {
        this.text = text; textSize = 14f
        setTextColor(getColor(R.color.ink)); setPadding(0, dp(4), 0, dp(4))
    }

    companion object {
        // Conservative starting set (Work Order 3): common monitor IDs used by real scan
        // tools. Not exhaustive - a given vehicle may use other IDs entirely. Skipped IDs
        // simply won't show up in results, same as an unsupported PID.
        private val MONITOR_IDS = (0x01..0x0A).toList()
    }
}
