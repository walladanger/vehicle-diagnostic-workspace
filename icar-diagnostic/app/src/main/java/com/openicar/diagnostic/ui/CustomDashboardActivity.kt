package com.openicar.diagnostic.ui

import android.app.AlertDialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.FrameLayout
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.LiveMetric
import com.openicar.diagnostic.obd.LiveObdData
import com.openicar.diagnostic.obd.ObdConnectionManager
import kotlin.math.sin

class CustomDashboardActivity : InsetAwareActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var canvas: CustomWidgetDashboardView
    private var demoIndex = 0
    private var currentData = LiveObdData()

    private val ticker = object : Runnable {
        override fun run() {
            if (ObdConnectionManager.isConnected) {
                Thread {
                    val next = ObdConnectionManager.poll(currentData)
                    runOnUiThread {
                        currentData = next
                        canvas.setLiveData(next, true)
                    }
                }.start()
            } else {
                currentData = demoData()
                canvas.setLiveData(currentData, false)
            }
            handler.postDelayed(this, 650L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_custom_dashboard)
        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }
        findViewById<Button>(R.id.addWidgetButton).setOnClickListener { canvas.addWidget() }
        findViewById<Button>(R.id.resetLayoutButton).setOnClickListener { confirmReset() }
        canvas = CustomWidgetDashboardView(this).apply {
            onConfigure = { widget -> showConfigure(widget) }
        }
        findViewById<FrameLayout>(R.id.widgetCanvasContainer).addView(canvas)
    }

    override fun onResume() {
        super.onResume()
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    private fun confirmReset() {
        AlertDialog.Builder(this)
            .setTitle("Reset layout?")
            .setMessage("This replaces all your dials with the default layout.")
            .setPositiveButton("Reset") { _, _ -> canvas.resetLayout() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showConfigure(widget: DashboardWidget) {
        AlertDialog.Builder(this)
            .setTitle("Configure dial")
            .setItems(
                arrayOf(
                    "Value  (${widget.metric.label})",
                    "Gauge type  (${styleLabel(widget.style)})",
                    "Style family  (${familyLabel(widget.family)})",
                    "Delete this dial"
                )
            ) { _, which ->
                when (which) {
                    0 -> chooseMetric(widget)
                    1 -> chooseStyle(widget)
                    2 -> chooseFamily(widget)
                    else -> confirmDelete(widget)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmDelete(widget: DashboardWidget) {
        AlertDialog.Builder(this)
            .setTitle("Delete dial?")
            .setMessage("Remove the ${widget.metric.label} dial from the dashboard? You can add it back any time with Add.")
            .setPositiveButton("Delete") { _, _ -> canvas.removeWidget(widget.id) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun chooseFamily(widget: DashboardWidget) {
        val families = GaugeFamily.entries
        AlertDialog.Builder(this)
            .setTitle("Style family")
            .setSingleChoiceItems(
                families.map(::familyLabel).toTypedArray(), families.indexOf(widget.family)
            ) { dialog, which -> canvas.assignFamily(widget.id, families[which]); dialog.dismiss() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun familyLabel(family: GaugeFamily): String = when (family) {
        GaugeFamily.CLASSIC -> "Classic"
        GaugeFamily.NEON -> "Neon HUD"
        GaugeFamily.ANALOG -> "Analog cluster"
    }

    private fun chooseMetric(widget: DashboardWidget) {
        val metrics = LiveMetric.entries
        AlertDialog.Builder(this)
            .setTitle("Assign live value")
            .setSingleChoiceItems(
                metrics.map { "${it.label} (${it.unit})" }.toTypedArray(),
                metrics.indexOf(widget.metric)
            ) { dialog, which -> canvas.assignMetric(widget.id, metrics[which]); dialog.dismiss() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun chooseStyle(widget: DashboardWidget) {
        val styles = GaugeStyle.entries
        AlertDialog.Builder(this)
            .setTitle("Gauge style")
            .setSingleChoiceItems(
                styles.map(::styleLabel).toTypedArray(),
                styles.indexOf(widget.style)
            ) { dialog, which -> canvas.assignStyle(widget.id, styles[which]); dialog.dismiss() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun styleLabel(style: GaugeStyle): String = when (style) {
        GaugeStyle.NUMBER -> "Number"
        GaugeStyle.PERCENT_ARC -> "Percentage dial"
        GaugeStyle.TACHOMETER -> "Tachometer"
        GaugeStyle.BAR -> "Progress bar"
        GaugeStyle.LINE -> "Line graph"
    }

    private fun demoData(): LiveObdData {
        val phase = demoIndex++ / 5.5
        return LiveObdData(
            rpm = 1850 + sin(phase) * 900,
            speed = 48 + sin(phase * 0.42) * 31,
            coolantTemp = 88 + sin(phase * 0.08) * 4,
            throttlePosition = 22 + sin(phase * 0.9) * 14,
            fuelTrimShortTerm = sin(phase * 0.27) * 4.5,
            fuelTrimLongTerm = sin(phase * 0.13) * 3.0,
            intakeManifoldPressure = 82 + sin(phase * 0.5) * 25,
            airflowRate = 10 + sin(phase * 0.4) * 5,
            engineLoad = 36 + sin(phase * 0.72) * 21,
            batteryVoltage = 13.8 + sin(phase * 0.35) * 0.25,
            oxygenSensor = 0.45 + sin(phase) * 0.25,
            timingAdvance = 12 + sin(phase * 0.3) * 8,
            intakeAirTemp = 28 + sin(phase * 0.1) * 3,
            oilTemp = 95 + sin(phase * 0.07) * 4
        )
    }
}
