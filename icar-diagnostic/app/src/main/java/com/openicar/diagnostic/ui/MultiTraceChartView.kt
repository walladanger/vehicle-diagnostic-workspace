package com.openicar.diagnostic.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.LiveMetric
import com.openicar.diagnostic.obd.LiveTraceBuffer
import kotlin.math.max

/**
 * Merge mode: several live channels overlaid on one set of axes.
 *
 * Everything is drawn from the buffer's 0..1 normalised samples, so RPM and battery voltage
 * can share a chart without one flattening the other. That means the vertical axis is
 * "proportion of each channel's own range" rather than any single unit — which is why the
 * legend carries the current value with its unit, and the axis itself is left unlabelled.
 */
class MultiTraceChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 0.5f
        color = context.getColor(R.color.dashboard_border)
    }
    private val tracePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = resources.displayMetrics.density * 2f
    }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = context.getColor(R.color.dashboard_muted)
        textSize = resources.displayMetrics.density * 13f
    }

    private var buffer: LiveTraceBuffer? = null
    private var metrics: List<LiveMetric> = emptyList()
    private val path = Path()

    /** Point the chart at [buffer], drawing [metrics] in order. Colours follow [colorFor]. */
    fun show(buffer: LiveTraceBuffer, metrics: List<LiveMetric>) {
        this.buffer = buffer
        this.metrics = metrics
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val padding = resources.displayMetrics.density * 8f
        val chartWidth = width - padding * 2
        val chartHeight = height - padding * 2
        if (chartWidth <= 0f || chartHeight <= 0f) return

        // Four horizontal guides at 0 / 25 / 50 / 75 / 100 % of each channel's range.
        for (i in 0..4) {
            val y = padding + chartHeight * i / 4f
            canvas.drawLine(padding, y, padding + chartWidth, y, gridPaint)
        }

        val source = buffer
        val drawn = if (source == null) emptyList() else metrics.filter {
            source.history(it).size >= 2
        }
        if (drawn.isEmpty()) {
            canvas.drawText(
                "Waiting for live data…",
                width / 2f,
                height / 2f,
                emptyPaint
            )
            return
        }

        drawn.forEachIndexed { index, metric ->
            val samples = source!!.normalized(metric)
            tracePaint.color = context.getColor(colorFor(index))
            path.reset()
            val denominator = max(1, samples.size - 1)
            samples.forEachIndexed { i, value ->
                val x = padding + chartWidth * i / denominator
                val y = padding + chartHeight * (1f - value)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            canvas.drawPath(path, tracePaint)
        }
    }

    companion object {
        private val TRACE_COLORS = listOf(
            R.color.trace_1,
            R.color.trace_2,
            R.color.trace_3,
            R.color.trace_4,
            R.color.trace_5,
            R.color.trace_6
        )

        /** Trace colour for the channel at [index]; wraps round if there are more than six. */
        fun colorFor(index: Int): Int = TRACE_COLORS[index % TRACE_COLORS.size]
    }
}
