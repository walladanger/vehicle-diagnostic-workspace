package com.openicar.diagnostic.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.LiveMetric
import com.openicar.diagnostic.obd.LiveObdData
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

data class DashboardWidget(
    val id: Int,
    var metric: LiveMetric,
    var x: Float,
    var y: Float,
    var width: Float,
    var height: Float
)

class CustomWidgetDashboardView(context: Context) : View(context) {
    var onAssignMetric: ((Int, LiveMetric) -> Unit)? = null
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

    fun resetLayout() {
        widgets.clear()
        defaultWidgets()
        saveLayout()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        drawSnapGrid(canvas)
        widgets.forEach { drawWidget(canvas, it) }
    }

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
                if (wasTap && mode == TouchMode.MOVE) onAssignMetric?.invoke(widget.id, widget.metric)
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
        if (widget === active) {
            canvas.drawRoundRect(bounds, radius, radius, activeFillPaint)
        }
        canvas.drawRoundRect(bounds, radius, radius, borderPaint)
        if (widget === active) {
            canvas.drawRoundRect(bounds, radius, radius, activeBorderPaint)
        }
        val inset = 14f * density
        canvas.drawText(widget.metric.label.uppercase(), bounds.left + inset, bounds.top + 26f * density, labelPaint)
        val value = data.value(widget.metric)
        val critical = widget.metric.critical
        val warning = widget.metric.warning
        valuePaint.color = when {
            critical != null && value >= critical ->
                context.getColor(R.color.dashboard_danger)
            warning != null && value >= warning ->
                context.getColor(R.color.dashboard_warning)
            else -> context.getColor(R.color.dashboard_primary)
        }
        val valueText = "%.${widget.metric.decimals}f".format(value)
        canvas.drawText(valueText, bounds.left + inset, bounds.top + 65f * density, valuePaint)
        canvas.drawText(
            widget.metric.unit,
            bounds.left + inset + valuePaint.measureText(valueText) + 5f * density,
            bounds.top + 65f * density,
            unitPaint
        )
        val track = RectF(
            bounds.left + inset,
            bounds.bottom - 25f * density,
            bounds.right - inset,
            bounds.bottom - 21f * density
        )
        canvas.drawRoundRect(track, 2f * density, 2f * density, trackPaint)
        val fraction = ((value - widget.metric.minimum) /
            (widget.metric.maximum - widget.metric.minimum)).toFloat().coerceIn(0f, 1f)
        canvas.drawRoundRect(
            RectF(track.left, track.top, track.left + track.width() * fraction, track.bottom),
            2f * density,
            2f * density,
            valuePaint
        )
        drawResizeHandle(canvas, bounds, widget === active)
        if (live) {
            val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.dashboard_success) }
            canvas.drawCircle(bounds.right - inset, bounds.top + inset, 3f * density, dot)
        }
    }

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
                    item.getDouble("height").toFloat() * density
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
    }
}
