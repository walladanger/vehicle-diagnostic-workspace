package com.openicar.diagnostic.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.LiveMetric
import com.openicar.diagnostic.obd.LiveObdData
import kotlin.math.max

class ReplitGaugeDashboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val density = resources.displayMetrics.density
    private var data = LiveObdData()
    private var animatedData = LiveObdData()
    private var live = false
    private var blinkAlpha = 1f
    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 420
        interpolator = DecelerateInterpolator(1.4f)
        addUpdateListener {
            animatedData = interpolate(dataBeforeAnimation, data, it.animatedFraction)
            invalidate()
        }
    }
    private var dataBeforeAnimation = LiveObdData()
    private val blink = ValueAnimator.ofFloat(1f, 0.2f).apply {
        duration = 700
        repeatMode = ValueAnimator.REVERSE
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener {
            blinkAlpha = it.animatedValue as Float
            invalidate()
        }
    }

    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.dashboard_card)
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.dashboard_border)
        style = Paint.Style.STROKE
        strokeWidth = density
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.dashboard_muted)
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        letterSpacing = 0.08f
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.dashboard_muted)
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.dashboard_secondary)
    }
    private val rangePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.dashboard_muted)
        textSize = 9f * density
    }

    fun setData(value: LiveObdData, isLive: Boolean) {
        dataBeforeAnimation = animatedData
        data = value
        live = isLive
        animator.cancel()
        animator.start()
        if (live && !blink.isStarted) blink.start()
        if (!live) {
            blink.cancel()
            blinkAlpha = 1f
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val gap = 10f * density
        val hero = 142f * density
        val small = 128f * density
        val desired = (paddingTop + paddingBottom + hero + small * 5 + gap * 5).toInt()
        setMeasuredDimension(width, resolveSize(desired, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val gap = 10f * density
        val left = paddingLeft.toFloat()
        val right = width - paddingRight.toFloat()
        var top = paddingTop.toFloat()
        val heroHeight = 142f * density
        drawGauge(canvas, RectF(left, top, right, top + heroHeight), LiveMetric.RPM, true)
        top += heroHeight + gap

        val columnWidth = (right - left - gap) / 2f
        // Short fuel trim, manifold pressure, and engine load were dropped from
        // the Full view at the owner's request — 10 gauges remain.
        val rows = listOf(
            LiveMetric.SPEED to LiveMetric.COOLANT,
            LiveMetric.THROTTLE to LiveMetric.BATTERY,
            LiveMetric.TIMING_ADVANCE to LiveMetric.OXYGEN_SENSOR,
            LiveMetric.AIRFLOW to LiveMetric.INTAKE_AIR_TEMP,
            LiveMetric.OIL_TEMP to null
        )
        rows.forEach { (first, second) ->
            val bottom = top + 128f * density
            if (second == null) {
                // Odd gauge out spans the full row.
                drawGauge(canvas, RectF(left, top, right, bottom), first, false)
            } else {
                drawGauge(canvas, RectF(left, top, left + columnWidth, bottom), first, false)
                drawGauge(canvas, RectF(left + columnWidth + gap, top, right, bottom), second, false)
            }
            top = bottom + gap
        }
    }

    private fun drawGauge(
        canvas: Canvas,
        bounds: RectF,
        metric: LiveMetric,
        large: Boolean
    ) {
        val radius = 12f * density
        canvas.drawRoundRect(bounds, radius, radius, cardPaint)
        canvas.drawRoundRect(bounds, radius, radius, borderPaint)
        val inset = if (large) 20f * density else 14f * density
        val value = animatedData.value(metric)
        labelPaint.textSize = (if (large) 12f else 10f) * density
        canvas.drawText(metric.label.uppercase(), bounds.left + inset, bounds.top + inset + labelPaint.textSize, labelPaint)

        if (live) {
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = context.getColor(R.color.dashboard_success)
                alpha = (255 * blinkAlpha).toInt()
            }
            canvas.drawCircle(bounds.right - inset, bounds.top + inset, 3f * density, dotPaint)
        }

        val valueColor = when {
            metric.critical != null && value >= metric.critical -> context.getColor(R.color.dashboard_danger)
            metric.warning != null && value >= metric.warning -> context.getColor(R.color.dashboard_warning)
            else -> context.getColor(R.color.dashboard_primary)
        }
        valuePaint.color = valueColor
        valuePaint.textSize = (if (large) 36f else 24f) * density
        val valueText = "%.${metric.decimals}f".format(value)
        val valueY = bounds.top + (if (large) 82f else 64f) * density
        canvas.drawText(valueText, bounds.left + inset, valueY, valuePaint)
        unitPaint.textSize = 12f * density
        canvas.drawText(
            metric.unit,
            bounds.left + inset + valuePaint.measureText(valueText) + 4f * density,
            valueY,
            unitPaint
        )

        val track = RectF(
            bounds.left + inset,
            bounds.bottom - 25f * density,
            bounds.right - inset,
            bounds.bottom - 21f * density
        )
        canvas.drawRoundRect(track, 2f * density, 2f * density, trackPaint)
        val fraction = ((value - metric.minimum) / (metric.maximum - metric.minimum))
            .toFloat().coerceIn(0f, 1f)
        val fill = RectF(track.left, track.top, track.left + track.width() * fraction, track.bottom)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = valueColor }
        canvas.drawRoundRect(fill, 2f * density, 2f * density, fillPaint)
        canvas.drawText(formatRange(metric.minimum), track.left, bounds.bottom - 7f * density, rangePaint)
        rangePaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(formatRange(metric.maximum), track.right, bounds.bottom - 7f * density, rangePaint)
        rangePaint.textAlign = Paint.Align.LEFT
    }

    private fun formatRange(value: Double): String =
        if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()

    private fun interpolate(from: LiveObdData, to: LiveObdData, fraction: Float) = LiveObdData(
        rpm = lerp(from.rpm, to.rpm, fraction),
        speed = lerp(from.speed, to.speed, fraction),
        coolantTemp = lerp(from.coolantTemp, to.coolantTemp, fraction),
        throttlePosition = lerp(from.throttlePosition, to.throttlePosition, fraction),
        fuelTrimShortTerm = lerp(from.fuelTrimShortTerm, to.fuelTrimShortTerm, fraction),
        fuelTrimLongTerm = lerp(from.fuelTrimLongTerm, to.fuelTrimLongTerm, fraction),
        intakeManifoldPressure = lerp(from.intakeManifoldPressure, to.intakeManifoldPressure, fraction),
        airflowRate = lerp(from.airflowRate, to.airflowRate, fraction),
        engineLoad = lerp(from.engineLoad, to.engineLoad, fraction),
        batteryVoltage = lerp(from.batteryVoltage, to.batteryVoltage, fraction),
        oxygenSensor = lerp(from.oxygenSensor, to.oxygenSensor, fraction),
        timingAdvance = lerp(from.timingAdvance, to.timingAdvance, fraction),
        intakeAirTemp = lerp(from.intakeAirTemp, to.intakeAirTemp, fraction),
        oilTemp = lerp(from.oilTemp, to.oilTemp, fraction)
    )

    private fun lerp(a: Double, b: Double, fraction: Float) = a + (b - a) * fraction
}
