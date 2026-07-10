package com.openicar.diagnostic.ui

import android.animation.ValueAnimator
import android.content.Context
import android.os.Build
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.LiveMetric
import com.openicar.diagnostic.obd.LiveObdData
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** How a widget draws its live value. */
enum class GaugeStyle { NUMBER, PERCENT_ARC, TACHOMETER, BAR }

data class DashboardWidget(
    val id: Int,
    var metric: LiveMetric,
    var x: Float,
    var y: Float,
    var width: Float,
    var height: Float,
    var style: GaugeStyle = GaugeStyle.NUMBER
)

class CustomWidgetDashboardView(context: Context) : View(context) {
    var onConfigure: ((DashboardWidget) -> Unit)? = null
    private val density = resources.displayMetrics.density
    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val widgets = mutableListOf<DashboardWidget>()
    private var data = LiveObdData()
    private var live = false
    private var active: DashboardWidget? = null
    private var mode = TouchMode.NONE
    private var downX = 0f
    private var downY = 0f
    private var startX = 0f
    private var startY = 0f
    private var startWidth = 0f
    private var startHeight = 0f

    private val gridSize = GRID_SIZE_DP * density
    private val minWidgetWidth = MIN_WIDTH_DP * density
    private val minWidgetHeight = MIN_HEIGHT_DP * density

    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.dashboard_card)
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x22000000
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.dashboard_border)
        style = Paint.Style.STROKE
        strokeWidth = density
    }
    private val activeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.dashboard_success)
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }
    private val activeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.accent_container)
        alpha = 70
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.dashboard_border)
        strokeWidth = 0.7f * density
        alpha = 65
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.dashboard_muted)
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        textSize = 10f * density
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        textSize = 25f * density
    }
    private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.dashboard_muted)
        textSize = 12f * density
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.dashboard_secondary)
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.dashboard_success)
        strokeWidth = 1.8f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val handleHitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.accent_container)
        alpha = 170
    }
    // ---- gauge paints (percentage arc / tachometer / bar) ----
    private val gaugeStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
    }
    private val gaugeTrackStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
        color = context.getColor(R.color.dashboard_secondary)
    }
    private val gaugeFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gaugeFillTrack = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.dashboard_secondary)
    }
    private val needlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.dashboard_foreground)
        strokeWidth = 3f * density; strokeCap = Paint.Cap.ROUND
    }
    private val hubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.dashboard_foreground)
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.dashboard_muted)
        strokeWidth = 1.6f * density; strokeCap = Paint.Cap.ROUND
    }
    private val bigValuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
        color = context.getColor(R.color.dashboard_foreground)
    }
    private val flashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val flashStart = HashMap<Int, Long>()
    private val wasMax = HashMap<Int, Boolean>()

    init {
        setBackgroundColor(context.getColor(R.color.dashboard_background))
        loadLayout()
    }

    fun setLiveData(value: LiveObdData, isLive: Boolean) {
        data = value
        live = isLive
        invalidate()
    }

    fun addWidget() {
        val id = (widgets.maxOfOrNull(DashboardWidget::id) ?: 0) + 1
        val offset = 18f * density * (widgets.size % 6)
        widgets += DashboardWidget(
            id,
            LiveMetric.entries[widgets.size % LiveMetric.entries.size],
            16f * density + offset,
            16f * density + offset,
            156f * density,
            128f * density
        )
        saveLayout()
        invalidate()
    }

    fun assignMetric(widgetId: Int, metric: LiveMetric) {
        widgets.firstOrNull { it.id == widgetId }?.metric = metric
        saveLayout()
        invalidate()
    }

    fun assignStyle(widgetId: Int, style: GaugeStyle) {
        widgets.firstOrNull { it.id == widgetId }?.style = style
        saveLayout()
        invalidate()
    }

    fun resetLayout() {
        widgets.clear()
        defaultWidgets()
        saveLayout()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        flashActive = false
        drawSnapGrid(canvas)
        widgets.forEach { drawWidget(canvas, it) }
        if (flashActive) postInvalidateOnAnimation()
    }

    private var flashActive = false

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                active = widgets.asReversed().firstOrNull {
                    event.x in it.x..(it.x + it.width) && event.y in it.y..(it.y + it.height)
                } ?: return false
                val widget = active ?: return false
                widgets.remove(widget)
                widgets += widget
                downX = event.x
                downY = event.y
                startX = widget.x
                startY = widget.y
                startWidth = widget.width
                startHeight = widget.height
                mode = if (
                    event.x > widget.x + widget.width - HANDLE_SIZE_DP * density &&
                    event.y > widget.y + widget.height - HANDLE_SIZE_DP * density
                ) TouchMode.RESIZE else TouchMode.MOVE
                parent.requestDisallowInterceptTouchEvent(true)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val widget = active ?: return false
                val dx = event.x - downX
                val dy = event.y - downY
                if (mode == TouchMode.MOVE) {
                    widget.x = snap(startX + dx).coerceIn(0f, max(0f, width - widget.width))
                    widget.y = snap(startY + dy).coerceIn(0f, max(0f, height - widget.height))
                } else {
                    widget.width = snap(startWidth + dx).coerceIn(minWidgetWidth, width - widget.x)
                    widget.height = snap(startHeight + dy).coerceIn(minWidgetHeight, height - widget.y)
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP -> {
                val widget = active ?: return false
                val wasTap = abs(event.x - downX) < 8f * density && abs(event.y - downY) < 8f * density
                snapWidget(widget)
                saveLayout()
                if (wasTap && mode == TouchMode.MOVE) onConfigure?.invoke(widget)
                active = null
                mode = TouchMode.NONE
                parent.requestDisallowInterceptTouchEvent(false)
                invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                active = null
                mode = TouchMode.NONE
                parent.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        widgets.forEach(::snapWidget)
    }

    private fun drawSnapGrid(canvas: Canvas) {
        var x = gridSize
        while (x < width) {
            canvas.drawLine(x, 0f, x, height.toFloat(), gridPaint)
            x += gridSize
        }
        var y = gridSize
        while (y < height) {
            canvas.drawLine(0f, y, width.toFloat(), y, gridPaint)
            y += gridSize
        }
    }

    private fun drawWidget(canvas: Canvas, widget: DashboardWidget) {
        val bounds = RectF(widget.x, widget.y, widget.x + widget.width, widget.y + widget.height)
        val radius = 12f * density
        val shadow = RectF(bounds).apply { offset(0f, 3f * density) }
        canvas.drawRoundRect(shadow, radius, radius, shadowPaint)
        canvas.drawRoundRect(bounds, radius, radius, cardPaint)
        if (widget === active) canvas.drawRoundRect(bounds, radius, radius, activeFillPaint)
        canvas.drawRoundRect(bounds, radius, radius, borderPaint)
        if (widget === active) canvas.drawRoundRect(bounds, radius, radius, activeBorderPaint)

        val inset = 14f * density
        canvas.drawText(widget.metric.label.uppercase(), bounds.left + inset, bounds.top + 26f * density, labelPaint)
        val value = data.value(widget.metric)
        val fraction = GaugeMath.fraction(value, widget.metric.minimum, widget.metric.maximum)

        when (widget.style) {
            GaugeStyle.NUMBER -> drawNumberBody(canvas, widget, bounds, inset, value, fraction)
            GaugeStyle.PERCENT_ARC -> drawArcGauge(canvas, widget, bounds, value, fraction, tach = false)
            GaugeStyle.TACHOMETER -> drawArcGauge(canvas, widget, bounds, value, fraction, tach = true)
            GaugeStyle.BAR -> drawBarGauge(canvas, widget, bounds, inset, value, fraction)
        }

        drawResizeHandle(canvas, bounds, widget === active)
        if (live) {
            val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.dashboard_success) }
            canvas.drawCircle(bounds.right - inset, bounds.top + inset, 3f * density, dot)
        }
        drawFlash(canvas, widget, bounds, radius, fraction)
    }

    /** Original look: big number + unit + a thin fill track. */
    private fun drawNumberBody(
        canvas: Canvas, widget: DashboardWidget, bounds: RectF, inset: Float, value: Double, fraction: Float
    ) {
        valuePaint.color = statusColor(widget, value)
        val valueText = "%.${widget.metric.decimals}f".format(value)
        canvas.drawText(valueText, bounds.left + inset, bounds.top + 65f * density, valuePaint)
        canvas.drawText(
            widget.metric.unit,
            bounds.left + inset + valuePaint.measureText(valueText) + 5f * density,
            bounds.top + 65f * density, unitPaint
        )
        val track = RectF(bounds.left + inset, bounds.bottom - 25f * density, bounds.right - inset, bounds.bottom - 21f * density)
        canvas.drawRoundRect(track, 2f * density, 2f * density, trackPaint)
        gaugeFill.shader = null
        gaugeFill.color = GaugeMath.rampColor(fraction)
        canvas.drawRoundRect(
            RectF(track.left, track.top, track.left + track.width() * fraction, track.bottom),
            2f * density, 2f * density, gaugeFill
        )
    }

    /** Percentage arc (tach = false) or traditional tachometer (tach = true). */
    private fun drawArcGauge(
        canvas: Canvas, widget: DashboardWidget, bounds: RectF, value: Double, fraction: Float, tach: Boolean
    ) {
        val cx = bounds.centerX()
        val top = bounds.top + 30f * density
        val avail = min(bounds.width() - 20f * density, (bounds.bottom - 10f * density) - top)
        val r = avail / 2f - 4f * density
        if (r < 6f * density) return
        val cy = top + avail / 2f
        val stroke = max(6f * density, r * 0.17f)
        val oval = RectF(cx - r, cy - r, cx + r, cy + r)

        gaugeTrackStroke.strokeWidth = stroke
        canvas.drawArc(oval, ARC_START, ARC_SWEEP, false, gaugeTrackStroke)

        val filledSweep = if (tach) ARC_SWEEP else ARC_SWEEP * fraction
        // glow halo (drawn under the coloured band)
        val gi = GaugeMath.glowIntensity(fraction)
        if (gi > 0f && filledSweep > 0f) {
            glowPaint.style = Paint.Style.STROKE; glowPaint.strokeCap = Paint.Cap.ROUND
            glowPaint.color = GaugeMath.rampColor(fraction)
            for (pass in 1..2) {
                glowPaint.strokeWidth = stroke + pass * 5f * density
                glowPaint.alpha = (gi * (55 - pass * 16)).toInt().coerceIn(0, 120)
                canvas.drawArc(oval, ARC_START, filledSweep, false, glowPaint)
            }
        }
        // coloured gradient band, drawn as overlapping round-capped segments
        gaugeStroke.strokeWidth = stroke
        val segs = if (tach) ARC_SEGMENTS else (ARC_SEGMENTS * fraction).roundToInt()
        for (i in 0 until segs) {
            gaugeStroke.color = GaugeMath.rampColor((i + 0.5f) / ARC_SEGMENTS)
            canvas.drawArc(oval, ARC_START + ARC_SWEEP * (i.toFloat() / ARC_SEGMENTS), ARC_SWEEP / ARC_SEGMENTS + 0.8f, false, gaugeStroke)
        }

        if (tach) {
            val inner = r - stroke - 2f * density
            for (k in 0..8) {
                val a = Math.toRadians((ARC_START + ARC_SWEEP * k / 8.0))
                canvas.drawLine(
                    cx + (cos(a) * inner).toFloat(), cy + (sin(a) * inner).toFloat(),
                    cx + (cos(a) * (inner - 6f * density)).toFloat(), cy + (sin(a) * (inner - 6f * density)).toFloat(),
                    tickPaint
                )
            }
            val na = Math.toRadians((ARC_START + ARC_SWEEP * fraction).toDouble())
            val nr = r - stroke - 8f * density
            canvas.drawLine(cx, cy, cx + (cos(na) * nr).toFloat(), cy + (sin(na) * nr).toFloat(), needlePaint)
            canvas.drawCircle(cx, cy, 5f * density, hubPaint)
            bigValuePaint.textSize = r * 0.42f
            canvas.drawText("%.${widget.metric.decimals}f".format(value), cx, bounds.bottom - 14f * density, bigValuePaint)
        } else {
            bigValuePaint.textSize = r * 0.6f
            canvas.drawText("${(fraction * 100).roundToInt()}%", cx, cy + r * 0.22f, bigValuePaint)
        }
    }

    /** Progress bar that grows thicker AND longer, gradient fixed in place. */
    private fun drawBarGauge(
        canvas: Canvas, widget: DashboardWidget, bounds: RectF, inset: Float, value: Double, fraction: Float
    ) {
        valuePaint.color = statusColor(widget, value)
        val valueText = "%.${widget.metric.decimals}f".format(value)
        canvas.drawText(valueText, bounds.left + inset, bounds.top + 60f * density, valuePaint)
        canvas.drawText(
            widget.metric.unit,
            bounds.left + inset + valuePaint.measureText(valueText) + 5f * density,
            bounds.top + 60f * density, unitPaint
        )
        val left = bounds.left + inset
        val right = bounds.right - inset
        val barTop = bounds.top + 74f * density
        val barBottom = bounds.bottom - inset
        if (barBottom <= barTop || right <= left) return
        val rad = min(barBottom - barTop, right - left) / 2f
        val track = RectF(left, barTop, right, barBottom)
        canvas.drawRoundRect(track, rad, rad, gaugeFillTrack)

        val fillRight = left + (right - left) * fraction
        gaugeFill.shader = LinearGradient(
            left, 0f, right, 0f,
            intArrayOf(
                GaugeMath.rampColor(0f), GaugeMath.rampColor(0.32f), GaugeMath.rampColor(0.58f),
                GaugeMath.rampColor(0.80f), GaugeMath.rampColor(1f)
            ),
            floatArrayOf(0f, 0.32f, 0.58f, 0.80f, 1f), Shader.TileMode.CLAMP
        )
        val gi = GaugeMath.glowIntensity(fraction)
        if (gi > 0f && fraction > 0f) {
            glowPaint.style = Paint.Style.FILL
            glowPaint.color = GaugeMath.rampColor(fraction)
            for (pass in 1..2) {
                glowPaint.alpha = (gi * (50 - pass * 16)).toInt().coerceIn(0, 110)
                val grow = pass * 3f * density
                canvas.save()
                canvas.clipRect(left, barTop - grow, fillRight + grow, barBottom + grow)
                canvas.drawRoundRect(RectF(left - grow, barTop - grow, right, barBottom + grow), rad, rad, glowPaint)
                canvas.restore()
            }
        }
        canvas.save()
        canvas.clipRect(left, barTop, fillRight, barBottom)
        canvas.drawRoundRect(track, rad, rad, gaugeFill)
        canvas.restore()
    }

    private fun statusColor(widget: DashboardWidget, value: Double): Int {
        val critical = widget.metric.critical
        val warning = widget.metric.warning
        return when {
            critical != null && value >= critical -> context.getColor(R.color.dashboard_danger)
            warning != null && value >= warning -> context.getColor(R.color.dashboard_warning)
            else -> context.getColor(R.color.dashboard_foreground)
        }
    }

    /** Brief white camera-flash when a widget reaches the top of its range. */
    private fun drawFlash(canvas: Canvas, widget: DashboardWidget, bounds: RectF, radius: Float, fraction: Float) {
        val atMax = fraction >= 0.999f
        val animate = Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled()
        if (atMax && wasMax[widget.id] != true && animate) {
            flashStart[widget.id] = System.currentTimeMillis()
        }
        wasMax[widget.id] = atMax
        val start = flashStart[widget.id] ?: return
        val elapsed = System.currentTimeMillis() - start
        if (elapsed < 0 || elapsed > FLASH_MS) return
        val p = elapsed.toFloat() / FLASH_MS
        val a = if (p < 0.12f) p / 0.12f else 1f - (p - 0.12f) / 0.88f
        flashPaint.alpha = (a.coerceIn(0f, 1f) * 255).toInt()
        canvas.drawRoundRect(bounds, radius, radius, flashPaint)
        flashActive = true
    }

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun drawResizeHandle(canvas: Canvas, bounds: RectF, selected: Boolean) {
        val size = HANDLE_ICON_SIZE_DP * density
        val pad = 9f * density
        val left = bounds.right - size - pad
        val top = bounds.bottom - size - pad
        val iconBounds = RectF(left - 3f * density, top - 3f * density, bounds.right - pad + 3f * density, bounds.bottom - pad + 3f * density)
        if (selected) {
            canvas.drawRoundRect(iconBounds, 7f * density, 7f * density, handleHitPaint)
        }
        canvas.drawLine(bounds.right - pad - 18f * density, bounds.bottom - pad, bounds.right - pad, bounds.bottom - pad - 18f * density, handlePaint)
        canvas.drawLine(bounds.right - pad - 11f * density, bounds.bottom - pad, bounds.right - pad, bounds.bottom - pad - 11f * density, handlePaint)
        canvas.drawLine(bounds.right - pad - 4f * density, bounds.bottom - pad, bounds.right - pad, bounds.bottom - pad - 4f * density, handlePaint)
    }

    private fun snap(value: Float): Float =
        (value / gridSize).roundToInt() * gridSize

    private fun snapWidget(widget: DashboardWidget) {
        if (width <= 0 || height <= 0) return
        widget.width = snap(widget.width).coerceIn(minWidgetWidth, max(minWidgetWidth, width.toFloat()))
        widget.height = snap(widget.height).coerceIn(minWidgetHeight, max(minWidgetHeight, height.toFloat()))
        widget.x = snap(widget.x).coerceIn(0f, max(0f, width - widget.width))
        widget.y = snap(widget.y).coerceIn(0f, max(0f, height - widget.height))
    }

    private fun loadLayout() {
        val encoded = preferences.getString(LAYOUT_KEY, null)
        if (encoded.isNullOrBlank()) {
            defaultWidgets()
            return
        }
        runCatching {
            val array = JSONArray(encoded)
            repeat(array.length()) { index ->
                val item = array.getJSONObject(index)
                widgets += DashboardWidget(
                    item.getInt("id"),
                    LiveMetric.valueOf(item.getString("metric")),
                    item.getDouble("x").toFloat() * density,
                    item.getDouble("y").toFloat() * density,
                    item.getDouble("width").toFloat() * density,
                    item.getDouble("height").toFloat() * density,
                    runCatching { GaugeStyle.valueOf(item.optString("style", "NUMBER")) }
                        .getOrDefault(GaugeStyle.NUMBER)
                )
            }
        }.onFailure {
            widgets.clear()
            defaultWidgets()
        }
    }

    private fun saveLayout() {
        val array = JSONArray()
        widgets.forEach {
            array.put(
                JSONObject()
                    .put("id", it.id)
                    .put("metric", it.metric.name)
                    .put("x", it.x / density)
                    .put("y", it.y / density)
                    .put("width", it.width / density)
                    .put("height", it.height / density)
                    .put("style", it.style.name)
            )
        }
        preferences.edit().putString(LAYOUT_KEY, array.toString()).apply()
    }

    private fun defaultWidgets() {
        val gap = 10f * density
        val margin = 16f * density
        val widgetWidth = 156f * density
        val widgetHeight = 128f * density
        listOf(LiveMetric.RPM, LiveMetric.SPEED, LiveMetric.COOLANT, LiveMetric.ENGINE_LOAD).forEachIndexed { index, metric ->
            widgets += DashboardWidget(
                index + 1,
                metric,
                margin + (index % 2) * (widgetWidth + gap),
                margin + (index / 2) * (widgetHeight + gap),
                widgetWidth,
                widgetHeight
            )
        }
    }

    private enum class TouchMode { NONE, MOVE, RESIZE }

    companion object {
        private const val PREFERENCES = "custom_dashboard"
        private const val LAYOUT_KEY = "widgets"
        private const val HANDLE_SIZE_DP = 32f
        private const val HANDLE_ICON_SIZE_DP = 22f
        private const val GRID_SIZE_DP = 8f
        private const val MIN_WIDTH_DP = 136f
        private const val MIN_HEIGHT_DP = 104f
        private const val ARC_START = 135f
        private const val ARC_SWEEP = 270f
        private const val ARC_SEGMENTS = 56
        private const val FLASH_MS = 170L
    }
}
