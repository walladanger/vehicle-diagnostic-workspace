package com.openicar.diagnostic.ui

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.openicar.diagnostic.AppLogger
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.LiveObdData
import com.openicar.diagnostic.obd.ObdConnectionManager
import kotlin.math.sin

/**
 * Showcase for the HTML/JS gauge component ([ApexGaugeView]). Hosts a themed
 * ApexCharts radialBar dial and feeds it three live values — engine load,
 * throttle, and coolant (as a % of its normal range) — polled off the main
 * thread. When no adapter is connected it animates with demo values, so the
 * gauge is visible in an emulator or offline.
 *
 * Deliberately standalone: it does not touch the native VehicleDashboardActivity
 * dials. Once the pattern is approved on a real car, gauges can be placed anywhere.
 */
class WebGaugeActivity : InsetAwareActivity() {

    private lateinit var gauge: ApexGaugeView
    private lateinit var statusView: TextView

    @Volatile private var running = false
    private var demoPhase = 0.0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLogger.info("screen", "Web gauges opened")

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.canvas))
            setPadding(dp(18), dp(16), dp(18), dp(24))
        }

        root.addView(Button(this).apply {
            text = "‹ Back"; isAllCaps = false
            setOnClickListener { finish() }
        })
        root.addView(title("Web gauges"))
        root.addView(body(
            "A live gauge drawn with HTML/JavaScript (ApexCharts) inside the app, " +
                "themed to match. It reads live engine load, throttle and coolant — " +
                "or animated demo values when no adapter is connected."
        ))

        gauge = ApexGaugeView(this)
        root.addView(gauge, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(320)
        ).apply { topMargin = dp(8) })

        statusView = body("")
        root.addView(statusView)

        setContentView(ScrollView(this).apply { addView(root) })

        gauge.configure(listOf("Load", "Throttle", "Coolant"))
    }

    override fun onResume() {
        super.onResume()
        running = true
        Thread(::feedLoop, "web-gauge-feed").start()
    }

    override fun onPause() {
        super.onPause()
        running = false
    }

    /** Poll live data (or synthesize demo values) and push it into the gauge. */
    private fun feedLoop() {
        var live = LiveObdData()
        while (running) {
            val connected = ObdConnectionManager.isConnected
            val values: List<Double> = if (connected) {
                live = runCatching { ObdConnectionManager.poll(live) }.getOrDefault(live)
                listOf(
                    live.engineLoad,                          // already 0..100 %
                    live.throttlePosition,                    // already 0..100 %
                    (live.coolantTemp / 120.0 * 100.0)        // coolant as % of ~120°C
                )
            } else {
                demoPhase += 0.15
                listOf(
                    50 + 40 * sin(demoPhase),
                    50 + 40 * sin(demoPhase + 1.0),
                    50 + 40 * sin(demoPhase + 2.0)
                )
            }
            runOnUiThread {
                if (!running) return@runOnUiThread
                gauge.update(values.map { it.coerceIn(0.0, 100.0) })
                statusView.text = if (connected) {
                    "Connected · live data"
                } else {
                    "Offline · demo animation (connect an adapter for live values)"
                }
            }
            Thread.sleep(500)
        }
    }

    // ---- small view helpers (match EcuScanActivity's style) ----
    private fun title(text: String) = TextView(this).apply {
        this.text = text; textSize = 22f
        setTypeface(null, android.graphics.Typeface.BOLD)
        setTextColor(getColor(R.color.ink)); setPadding(0, dp(10), 0, dp(4))
    }

    private fun body(text: String) = TextView(this).apply {
        this.text = text; textSize = 14f
        setTextColor(getColor(R.color.muted)); setPadding(0, dp(6), 0, dp(6))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
