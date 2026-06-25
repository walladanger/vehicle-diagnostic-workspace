package com.openicar.diagnostic.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.openicar.diagnostic.R
import com.openicar.diagnostic.telemetry.TelemetrySample
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class PlaybackVisualization {
    LINE,
    DIAL,
    PERCENTAGE,
    HEAT_MAP,
    SCATTER
}

class TelemetryPlaybackView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private var samples: List<TelemetrySample> = emptyList()
    private var selectedIndex = 0
    private var visualization = PlaybackVisualization.LINE
    private val density = resources.displayMetrics.density

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.line)
        strokeWidth = density
    }
    private val primaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.brand)
        strokeWidth = 3f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.accent)
        strokeWidth = 2f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.ink)
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    private val mutedTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.muted)
        textAlign = Paint.Align.CENTER
        textSize = 12f * density
    }

    fun show(
        sessionSamples: List<TelemetrySample>,
        index: Int,
        mode: PlaybackVisualization
    ) {
        samples = sessionSamples
        selectedIndex = index.coerceIn(0, (samples.size - 1).coerceAtLeast(0))
        visualization = mode
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (samples.isEmpty()) {
            mutedTextPaint.textSize = 14f * density
            canvas.drawText("Record or upload data to begin playback", width / 2f, height / 2f, mutedTextPaint)
            return
        }
        when (visualization) {
            PlaybackVisualization.LINE -> drawLineGraph(canvas)
            PlaybackVisualization.DIAL -> drawDial(canvas)
            PlaybackVisualization.PERCENTAGE -> drawPercentage(canvas)
            PlaybackVisualization.HEAT_MAP -> drawHeatMap(canvas)
            PlaybackVisualization.SCATTER -> drawScatter(canvas)
        }
    }

    private fun drawLineGraph(canvas: Canvas) {
        val bounds = chartBounds()
        drawGrid(canvas, bounds)
        val sessionWindow = samples.takeLast(MAX_LINE_POINTS)
        val firstSessionIndex = (samples.size - sessionWindow.size).coerceAtLeast(0)
        val progressCount = (selectedIndex - firstSessionIndex + 1).coerceIn(0, sessionWindow.size)

        primaryPaint.style = Paint.Style.STROKE
        primaryPaint.color = context.getColor(R.color.line)
        primaryPaint.strokeWidth = 2f * density
        canvas.drawPath(linePath(sessionWindow, bounds), primaryPaint)

        val played = sessionWindow.take(progressCount)
        if (played.size >= 2) {
            primaryPaint.color = context.getColor(R.color.brand)
            primaryPaint.strokeWidth = 3f * density
            canvas.drawPath(linePath(played, bounds, sessionWindow.lastIndex), primaryPaint)
        } else if (played.size == 1) {
            primaryPaint.style = Paint.Style.FILL
            primaryPaint.color = context.getColor(R.color.brand)
            val y = bounds.bottom -
                bounds.height() * (played.first().rpm / 7_000.0).toFloat().coerceIn(0f, 1f)
            canvas.drawCircle(bounds.left, y, 4f * density, primaryPaint)
        }
        drawLabel(canvas, "ENGINE SPEED", "${samples[selectedIndex].rpm.toInt()} rpm")
    }

    private fun linePath(
        values: List<TelemetrySample>,
        bounds: RectF,
        denominator: Int = values.lastIndex
    ): Path {
        val path = Path()
        values.forEachIndexed { index, sample ->
            val x = bounds.left + bounds.width() * index / max(1, denominator)
            val y = bounds.bottom -
                bounds.height() * (sample.rpm / 7_000.0).toFloat().coerceIn(0f, 1f)
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        return path
    }

    private fun drawDial(canvas: Canvas) {
        val sample = samples[selectedIndex]
        val centerX = width / 2f
        val centerY = height * 0.58f
        val radius = min(width * 0.33f, height * 0.36f)
        val arc = RectF(centerX - radius, centerY - radius, centerX + radius, centerY + radius)
        primaryPaint.style = Paint.Style.STROKE
        primaryPaint.strokeWidth = 14f * density
        primaryPaint.color = context.getColor(R.color.line)
        canvas.drawArc(arc, 140f, 260f, false, primaryPaint)
        primaryPaint.color = context.getColor(R.color.brand)
        val fraction = (sample.rpm / 7_000.0).toFloat().coerceIn(0f, 1f)
        canvas.drawArc(arc, 140f, 260f * fraction, false, primaryPaint)

        val angle = Math.toRadians((140.0 + 260.0 * fraction))
        accentPaint.strokeWidth = 4f * density
        canvas.drawLine(
            centerX,
            centerY,
            centerX + cos(angle).toFloat() * radius * 0.72f,
            centerY + sin(angle).toFloat() * radius * 0.72f,
            accentPaint
        )
        textPaint.textSize = 34f * density
        canvas.drawText(sample.rpm.toInt().toString(), centerX, centerY + 12f * density, textPaint)
        mutedTextPaint.textSize = 13f * density
        canvas.drawText("rpm", centerX, centerY + 34f * density, mutedTextPaint)
        drawTopTitle(canvas, "ENGINE SPEED DIAL")
    }

    private fun drawPercentage(canvas: Canvas) {
        val value = samples[selectedIndex].engineLoad.coerceIn(0.0, 100.0)
        val centerX = width / 2f
        val centerY = height / 2f + 8f * density
        val radius = min(width, height) * 0.27f
        primaryPaint.style = Paint.Style.STROKE
        primaryPaint.strokeWidth = 16f * density
        primaryPaint.color = context.getColor(R.color.line)
        canvas.drawCircle(centerX, centerY, radius, primaryPaint)
        primaryPaint.color = context.getColor(R.color.accent)
        canvas.drawArc(
            RectF(centerX - radius, centerY - radius, centerX + radius, centerY + radius),
            -90f,
            (360f * value / 100f).toFloat(),
            false,
            primaryPaint
        )
        textPaint.textSize = 40f * density
        canvas.drawText("${value.toInt()}%", centerX, centerY + 14f * density, textPaint)
        drawTopTitle(canvas, "CALCULATED ENGINE LOAD")
    }

    private fun drawHeatMap(canvas: Canvas) {
        val visible = samples.take(selectedIndex + 1).takeLast(HEAT_COLUMNS)
        val labels = listOf("RPM", "SPD", "TEMP", "VOLT", "LOAD", "TRIM")
        val top = 36f * density
        val left = 48f * density
        val cellWidth = (width - left - 10f * density) / HEAT_COLUMNS
        val cellHeight = (height - top - 12f * density) / labels.size
        labels.forEachIndexed { row, label ->
            mutedTextPaint.textAlign = Paint.Align.RIGHT
            mutedTextPaint.textSize = 10f * density
            canvas.drawText(label, left - 7f * density, top + cellHeight * (row + 0.65f), mutedTextPaint)
            visible.forEachIndexed { column, sample ->
                val intensity = heatValues(sample)[row].coerceIn(0f, 1f)
                primaryPaint.style = Paint.Style.FILL
                primaryPaint.color = blendColors(
                    context.getColor(R.color.selected),
                    if (intensity > 0.72f) context.getColor(R.color.accent) else context.getColor(R.color.brand),
                    intensity
                )
                val x = left + (HEAT_COLUMNS - visible.size + column) * cellWidth
                canvas.drawRect(
                    x + density,
                    top + row * cellHeight + density,
                    x + cellWidth - density,
                    top + (row + 1) * cellHeight - density,
                    primaryPaint
                )
            }
        }
        mutedTextPaint.textAlign = Paint.Align.CENTER
        drawTopTitle(canvas, "SIGNAL INTENSITY OVER TIME")
    }

    private fun drawScatter(canvas: Canvas) {
        val bounds = chartBounds()
        drawGrid(canvas, bounds)
        val visible = samples.take(selectedIndex + 1).takeLast(MAX_SCATTER_POINTS)
        primaryPaint.style = Paint.Style.FILL
        visible.forEachIndexed { index, sample ->
            val x = bounds.left + bounds.width() * (sample.speed / 180.0).toFloat().coerceIn(0f, 1f)
            val y = bounds.bottom - bounds.height() * (sample.rpm / 7_000.0).toFloat().coerceIn(0f, 1f)
            primaryPaint.alpha = 70 + (185 * (index + 1) / visible.size)
            canvas.drawCircle(x, y, 3.5f * density, primaryPaint)
        }
        primaryPaint.alpha = 255
        drawLabel(canvas, "RPM vs VEHICLE SPEED", "${samples[selectedIndex].speed.toInt()} km/h")
    }

    private fun drawGrid(canvas: Canvas, bounds: RectF) {
        for (index in 0..4) {
            val y = bounds.top + bounds.height() * index / 4f
            canvas.drawLine(bounds.left, y, bounds.right, y, gridPaint)
        }
        for (index in 0..5) {
            val x = bounds.left + bounds.width() * index / 5f
            canvas.drawLine(x, bounds.top, x, bounds.bottom, gridPaint)
        }
    }

    private fun drawTopTitle(canvas: Canvas, title: String) {
        mutedTextPaint.textAlign = Paint.Align.CENTER
        mutedTextPaint.textSize = 11f * density
        canvas.drawText(title, width / 2f, 20f * density, mutedTextPaint)
    }

    private fun drawLabel(canvas: Canvas, title: String, value: String) {
        mutedTextPaint.textAlign = Paint.Align.LEFT
        mutedTextPaint.textSize = 10f * density
        canvas.drawText(title, 12f * density, 18f * density, mutedTextPaint)
        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.textSize = 15f * density
        canvas.drawText(value, width - 12f * density, 19f * density, textPaint)
        textPaint.textAlign = Paint.Align.CENTER
        mutedTextPaint.textAlign = Paint.Align.CENTER
    }

    private fun chartBounds() = RectF(
        12f * density,
        30f * density,
        width - 12f * density,
        height - 12f * density
    )

    private fun heatValues(sample: TelemetrySample) = listOf(
        (sample.rpm / 7_000.0).toFloat(),
        (sample.speed / 180.0).toFloat(),
        ((sample.coolant - 40.0) / 80.0).toFloat(),
        ((sample.voltage - 10.0) / 6.0).toFloat(),
        (sample.engineLoad / 100.0).toFloat(),
        (kotlin.math.abs(sample.fuelTrim) / 25.0).toFloat()
    )

    private fun blendColors(start: Int, end: Int, fraction: Float): Int {
        val f = fraction.coerceIn(0f, 1f)
        fun channel(shift: Int): Int {
            val a = start shr shift and 0xff
            val b = end shr shift and 0xff
            return (a + (b - a) * f).toInt()
        }
        return (0xff shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    companion object {
        private const val MAX_LINE_POINTS = 100
        private const val MAX_SCATTER_POINTS = 160
        private const val HEAT_COLUMNS = 22
    }
}
