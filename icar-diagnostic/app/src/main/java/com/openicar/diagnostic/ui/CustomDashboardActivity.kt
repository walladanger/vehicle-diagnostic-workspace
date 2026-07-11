package com.openicar.diagnostic.ui

import android.app.AlertDialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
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
        setContentView(buildContent())
    }

    override fun onResume() {
        super.onResume()
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    private fun buildContent(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.dashboard_background))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setBackgroundColor(getColor(R.color.dashboard_card))
        }
        header.addView(Button(this).apply {
            text = "Back"
            setTextColor(getColor(R.color.dashboard_foreground))
            setBackgroundColor(getColor(R.color.dashboard_secondary))
            setOnClickListener { finish() }
        })
        header.addView(TextView(this).apply {
            text = "Custom Dashboard"
            textSize = 20f
            setTextColor(getColor(R.color.dashboard_foreground))
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(dp(14), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(Button(this).apply {
            text = "Add"
            setTextColor(getColor(R.color.dashboard_primary_foreground))
            setBackgroundColor(getColor(R.color.dashboard_primary))
            setOnClickListener { canvas.addWidget() }
        })
        header.addView(Button(this).apply {
            text = "Reset"
            setTextColor(getColor(R.color.dashboard_foreground))
            setBackgroundColor(getColor(R.color.dashboard_secondary))
            setOnClickListener { canvas.resetLayout() }
        })
        root.addView(header, LinearLayout.LayoutParams.MATCH_PARENT, dp(64))
        root.addView(TextView(this).apply {
            text = "Drag widgets to move. Drag the corner handle to resize. Tap a widget to assign a value."
            textSize = 12f
            setTextColor(getColor(R.color.dashboard_muted))
            setPadding(dp(16), dp(10), dp(16), dp(10))
        })
        canvas = CustomWidgetDashboardView(this).apply {
            onConfigure = { widget -> showConfigure(widget) }
        }
        root.addView(
            canvas,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )
        return root
    }

    private fun showConfigure(widget: DashboardWidget) {
        AlertDialog.Builder(this)
            .setTitle("Configure widget")
            .setItems(
                arrayOf(
                    "Value  (${widget.metric.label})",
                    "Gauge type  (${styleLabel(widget.style)})",
                    "Style family  (${familyLabel(widget.family)})"
                )
            ) { _, which ->
                when (which) {
                    0 -> chooseMetric(widget)
                    1 -> chooseStyle(widget)
                    else -> chooseFamily(widget)
                }
            }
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

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
