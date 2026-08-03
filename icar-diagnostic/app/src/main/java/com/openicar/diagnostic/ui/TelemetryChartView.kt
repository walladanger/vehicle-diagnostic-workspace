package com.openicar.diagnostic.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import com.openicar.diagnostic.R
import kotlin.math.max

class TelemetryChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val values = ArrayDeque<Float>()
    private var minimum = 0f
    private var maximum = 100f
    private var lineColor = context.getColor(R.color.brand)

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.line)
        strokeWidth = resources.displayMetrics.density
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.selected)
        style = Paint.Style.FILL
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = lineColor
        strokeWidth = resources.displayMetrics.density * 2.25f
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    fun configure(min: Float, max: Float, color: Int) {
        minimum = min
        maximum = max.coerceAtLeast(min + 1f)
        lineColor = color
        linePaint.color = color
        fillPaint.color = colorWithAlpha(color, 30)
        invalidate()
    }

    /**
     * Replace the whole series at once. Callers that keep their own history (the live-data
     * screen holds one buffer shared by all three view modes) use this instead of [addValue]
     * so redrawing is idempotent — re-rendering the same history twice cannot duplicate points,
     * and switching view mode can seed a fresh chart with the trace so far.
     */
    fun setSeries(newValues: List<Float>) {
        values.clear()
        newValues.forEach { values.addLast(it.coerceIn(minimum, maximum)) }
        while (values.size > MAX_POINTS) values.removeFirst()
        invalidate()
    }

    fun addValue(value: Float) {
        values.addLast(value.coerceIn(minimum, maximum))
        while (values.size > MAX_POINTS) values.removeFirst()
        invalidate()
    }

    fun clear() {
        values.clear()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        drawGrid(canvas)
        if (values.size < 2) return

        val padding = resources.displayMetrics.density * 6f
        val chartWidth = width - padding * 2
        val chartHeight = height - padding * 2
        val denominator = max(1, values.size - 1)
        val line = Path()
        values.forEachIndexed { index, value ->
            val x = padding + chartWidth * index / denominator
            val normalized = (value - minimum) / (maximum - minimum)
            val y = padding + chartHeight * (1f - normalized)
            if (index == 0) line.moveTo(x, y) else line.lineTo(x, y)
        }
        val fill = Path(line).apply {
            lineTo(width - padding, height - padding)
            lineTo(padding, height - padding)
            close()
        }
        canvas.drawPath(fill, fillPaint)
        canvas.drawPath(line, linePaint)
    }

    private fun drawGrid(canvas: Canvas) {
        for (index in 1..3) {
            val y = height * index / 4f
            canvas.drawLine(0f, y, width.toFloat(), y, gridPaint)
        }
        for (index in 1..5) {
            val x = width * index / 6f
            canvas.drawLine(x, 0f, x, height.toFloat(), gridPaint)
        }
    }

    private fun colorWithAlpha(color: Int, alpha: Int): Int =
        (color and 0x00ffffff) or (alpha.coerceIn(0, 255) shl 24)

    companion object {
        private const val MAX_POINTS = 48
    }
}
