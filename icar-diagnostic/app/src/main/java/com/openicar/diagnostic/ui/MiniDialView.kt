package com.openicar.diagnostic.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.LiveMetric
import com.openicar.diagnostic.obd.LiveTraceBuffer
import java.util.Locale

/**
 * One compact dial for Dials mode: an arc for the channel's position within its range, the
 * current value, and the channel name.
 *
 * The arc colour follows the thresholds already declared on [LiveMetric] — amber past
 * `warning`, red past `critical` — so a grid of these reads at a glance without the owner
 * having to remember what a healthy number looks like for each channel.
 */
class MiniDialView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = context.getColor(R.color.health_track)
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        color = context.getColor(R.color.dashboard_foreground)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = context.getColor(R.color.dashboard_muted)
    }

    private val oval = RectF()
    private var metric: LiveMetric? = null
    private var value: Double? = null

    fun show(metric: LiveMetric, value: Double?) {
        this.metric = metric
        this.value = value
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = resolveSize((120 * density).toInt(), widthMeasureSpec)
        setMeasuredDimension(width, resolveSize((width * 0.92f).toInt(), heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val current = metric ?: return
        val stroke = width * 0.09f
        trackPaint.strokeWidth = stroke
        arcPaint.strokeWidth = stroke
        valuePaint.textSize = width * 0.21f
        labelPaint.textSize = width * 0.10f

        val inset = stroke / 2f + width * 0.03f
        val size = width - inset * 2f
        oval.set(inset, inset, inset + size, inset + size)

        canvas.drawArc(oval, START_ANGLE, SWEEP, false, trackPaint)

        val reading = value
        if (reading != null) {
            arcPaint.color = context.getColor(colorFor(current, reading))
            val fraction = LiveTraceBuffer.normalize(current, reading)
            if (fraction > 0f) {
                canvas.drawArc(oval, START_ANGLE, SWEEP * fraction, false, arcPaint)
            }
        }

        val centreY = oval.centerY() + valuePaint.textSize * 0.34f
        val text = if (reading == null) {
            "--"
        } else {
            String.format(Locale.US, "%.${current.decimals}f", reading)
        }
        canvas.drawText(text, oval.centerX(), centreY, valuePaint)
        canvas.drawText(
            current.unit,
            oval.centerX(),
            centreY + labelPaint.textSize * 1.4f,
            labelPaint
        )
        // Channel name sits below the dial itself, ellipsised by hand since this is raw canvas.
        canvas.drawText(
            shorten(current.label),
            width / 2f,
            height - labelPaint.textSize * 0.4f,
            labelPaint
        )
    }

    private fun shorten(label: String): String =
        if (label.length <= MAX_LABEL) label else label.take(MAX_LABEL - 1) + "…"

    private fun colorFor(metric: LiveMetric, value: Double): Int {
        // Thresholds are magnitudes: fuel trim is bad at -20 as well as +20.
        val magnitude = if (metric.minimum < 0) kotlin.math.abs(value) else value
        metric.critical?.let { if (magnitude >= it) return R.color.health_critical }
        metric.warning?.let { if (magnitude >= it) return R.color.health_fair }
        return R.color.health_excellent
    }

    private companion object {
        const val START_ANGLE = 135f
        const val SWEEP = 270f
        const val MAX_LABEL = 16
    }
}
