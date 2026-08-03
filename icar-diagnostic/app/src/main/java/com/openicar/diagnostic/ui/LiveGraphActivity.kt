package com.openicar.diagnostic.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.LiveMetric
import com.openicar.diagnostic.obd.LiveObdData
import com.openicar.diagnostic.obd.LiveTraceBuffer
import com.openicar.diagnostic.obd.ObdConnectionManager
import java.util.Locale

/** How the live channels are laid out. */
enum class LiveViewMode(val label: String) {
    GRAPHS("Graphs"),
    DIALS("Dials"),
    MERGE("Merge")
}

/**
 * The live-data screen: the same channels drawn three ways.
 *
 * Graphs gives each channel its own strip against its own scale — best for watching one thing
 * misbehave. Dials is the at-a-glance grid. Merge overlays everything on shared axes, which is
 * the one that answers "did the revs rise *before* the temperature did?" — questions about how
 * channels relate that separate strips make you eyeball across the screen.
 *
 * History lives in a single [LiveTraceBuffer], so switching mode never loses the trace.
 */
class LiveGraphActivity : InsetAwareActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private val buffer = LiveTraceBuffer()

    private var mode = LiveViewMode.GRAPHS
    private var selected = DEFAULT_CHANNELS.toMutableList()
    private var currentData = LiveObdData()

    private lateinit var statusView: TextView
    private lateinit var content: LinearLayout
    private val modeButtons = mutableMapOf<LiveViewMode, Button>()

    // Views are rebuilt when the mode or the channel list changes, then updated in place on
    // every tick — rebuilding 14 charts at 650 ms would make the whole screen flicker.
    private val strips = mutableMapOf<LiveMetric, TelemetryChartView>()
    private val stripValues = mutableMapOf<LiveMetric, TextView>()
    private val dials = mutableMapOf<LiveMetric, MiniDialView>()
    private var mergeChart: MultiTraceChartView? = null
    private var mergeLegend: LinearLayout? = null

    private val ticker = object : Runnable {
        override fun run() {
            if (ObdConnectionManager.isConnected) {
                Thread {
                    val next = ObdConnectionManager.poll(currentData)
                    runOnUiThread {
                        currentData = next
                        buffer.record(next, selected)
                        refresh()
                    }
                }.start()
            } else {
                // Demo data never auto-starts, so an unconnected screen just says so.
                statusView.text = "Not connected — connect an adapter to see live data."
                statusView.visibility = View.VISIBLE
            }
            handler.postDelayed(this, POLL_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
            setBackgroundColor(getColor(R.color.chrome))
        }

        root.addView(Button(this).apply {
            text = "Back"
            isAllCaps = false
            setOnClickListener { finish() }
        })

        root.addView(TextView(this).apply {
            text = "Live data"
            textSize = 22f
            setTextColor(getColor(R.color.chrome_text))
            setPadding(0, dp(12), 0, dp(4))
        })

        // Mode toggle.
        val toggle = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        LiveViewMode.entries.forEach { candidate ->
            val button = Button(this).apply {
                text = candidate.label
                isAllCaps = false
                setOnClickListener { setMode(candidate) }
            }
            modeButtons[candidate] = button
            toggle.addView(
                button,
                LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(6) }
            )
        }
        root.addView(toggle, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) })

        root.addView(Button(this).apply {
            text = "Choose channels"
            isAllCaps = false
            setOnClickListener { chooseChannels() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(46)).apply {
            topMargin = dp(8)
        })

        statusView = TextView(this).apply {
            textSize = 13f
            setTextColor(getColor(R.color.dashboard_muted))
            setPadding(0, dp(10), 0, 0)
            visibility = View.GONE
        }
        root.addView(statusView)

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, 0)
        }
        root.addView(content)

        setContentView(ScrollView(this).apply { addView(root) })
        rebuild()
    }

    override fun onResume() {
        super.onResume()
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    private fun setMode(next: LiveViewMode) {
        if (mode == next) return
        mode = next
        rebuild()
    }

    private fun chooseChannels() {
        val all = LiveMetric.entries.toList()
        val checked = BooleanArray(all.size) { all[it] in selected }
        android.app.AlertDialog.Builder(this)
            .setTitle("Channels to watch")
            .setMultiChoiceItems(all.map { it.label }.toTypedArray(), checked) { _, which, isOn ->
                checked[which] = isOn
            }
            .setPositiveButton("Show") { _, _ ->
                val picked = all.filterIndexed { index, _ -> checked[index] }
                if (picked.isEmpty()) {
                    toast("Pick at least one channel.")
                } else {
                    selected = picked.toMutableList()
                    rebuild()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Tear down and re-create the channel views for the current mode. */
    private fun rebuild() {
        modeButtons.forEach { (candidate, button) ->
            button.alpha = if (candidate == mode) 1f else 0.55f
        }
        content.removeAllViews()
        strips.clear()
        stripValues.clear()
        dials.clear()
        mergeChart = null
        mergeLegend = null

        when (mode) {
            LiveViewMode.GRAPHS -> buildStrips()
            LiveViewMode.DIALS -> buildDials()
            LiveViewMode.MERGE -> buildMerge()
        }
        refresh()
    }

    private fun buildStrips() {
        selected.forEach { metric ->
            val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            header.addView(TextView(this).apply {
                text = metric.label
                textSize = 14f
                setTextColor(getColor(R.color.chrome_text))
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val value = TextView(this).apply {
                textSize = 14f
                setTextColor(getColor(R.color.dashboard_muted))
            }
            header.addView(value)
            stripValues[metric] = value
            content.addView(header, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) })

            val chart = TelemetryChartView(this).apply {
                configure(
                    metric.minimum.toFloat(),
                    metric.maximum.toFloat(),
                    getColor(MultiTraceChartView.colorFor(selected.indexOf(metric)))
                )
            }
            strips[metric] = chart
            content.addView(chart, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(84)
            ).apply { topMargin = dp(4) })
        }
    }

    private fun buildDials() {
        val grid = GridLayout(this).apply {
            columnCount = 3
            alignmentMode = GridLayout.ALIGN_BOUNDS
        }
        selected.forEach { metric ->
            val dial = MiniDialView(this)
            dials[metric] = dial
            grid.addView(dial, GridLayout.LayoutParams().apply {
                width = 0
                height = GridLayout.LayoutParams.WRAP_CONTENT
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(4), dp(8), dp(4), dp(8))
            })
        }
        content.addView(grid)
    }

    private fun buildMerge() {
        val chart = MultiTraceChartView(this)
        mergeChart = chart
        content.addView(chart, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(240)
        ))

        val legend = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, 0)
        }
        mergeLegend = legend
        content.addView(legend)

        content.addView(TextView(this).apply {
            text = "All channels are scaled to their own range, so traces can be compared " +
                "for shape and timing rather than absolute value."
            textSize = 12f
            setTextColor(getColor(R.color.dashboard_muted))
            setPadding(0, dp(10), 0, 0)
        })
    }

    /** Push the latest samples into whichever views are currently on screen. */
    private fun refresh() {
        if (ObdConnectionManager.isConnected) statusView.visibility = View.GONE

        when (mode) {
            // Re-seed from the shared buffer rather than appending, so a rebuild (mode switch,
            // channel change) shows the history already collected instead of starting blank.
            LiveViewMode.GRAPHS -> selected.forEach { metric ->
                strips[metric]?.setSeries(buffer.history(metric).map { it.toFloat() })
                buffer.latest(metric)?.let { stripValues[metric]?.text = format(metric, it) }
            }
            LiveViewMode.DIALS -> selected.forEach { metric ->
                dials[metric]?.show(metric, buffer.latest(metric))
            }
            LiveViewMode.MERGE -> {
                mergeChart?.show(buffer, selected)
                renderLegend()
            }
        }
    }

    private fun renderLegend() {
        val legend = mergeLegend ?: return
        legend.removeAllViews()
        selected.forEachIndexed { index, metric ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(View(this).apply {
                setBackgroundColor(getColor(MultiTraceChartView.colorFor(index)))
            }, LinearLayout.LayoutParams(dp(14), dp(3)).apply { marginEnd = dp(8) })
            row.addView(TextView(this).apply {
                text = metric.label
                textSize = 13f
                setTextColor(getColor(R.color.chrome_text))
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(this).apply {
                text = buffer.latest(metric)?.let { format(metric, it) } ?: "--"
                textSize = 13f
                setTextColor(getColor(R.color.dashboard_muted))
            })
            legend.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) })
        }
    }

    private fun format(metric: LiveMetric, value: Double): String =
        String.format(Locale.US, "%.${metric.decimals}f %s", value, metric.unit)

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun toast(message: String) =
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show()

    private companion object {
        const val POLL_MS = 650L
        val DEFAULT_CHANNELS = listOf(
            LiveMetric.RPM,
            LiveMetric.SPEED,
            LiveMetric.COOLANT,
            LiveMetric.THROTTLE
        )
    }
}
