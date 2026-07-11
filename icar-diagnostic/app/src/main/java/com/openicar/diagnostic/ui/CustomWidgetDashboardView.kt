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
enum class GaugeStyle { NUMBER, PERCENT_ARC, TACHOMETER, BAR, LINE }

data class DashboardWidget(
    val id: Int,
    var metric: LiveMetric,
    var x: Float,
    var y: Float,
    var width: Float,
    var height: Float,
    var style: GaugeStyle = GaugeStyle.NUMBER,
    var family: GaugeFamily = GaugeFamily.CLASSIC,
    /** Rolling 0..1 history for the LINE style (not persisted). */
    val history: ArrayDeque<Float> = ArrayDeque()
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
        widgets.forEach { w ->
            w.history.addLast(GaugeMath.fraction(value.value(w.metric), w.metric.minimum, w.metric.maximum))
            while (w.history.size > LINE_POINTS) w.history.removeFirst()
        }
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

    fun assignFamily(widgetId: Int, family: GaugeFamily) {
        widgets.firstOrNull { it.id == widgetId }?.family = family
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
                // Tapping the ⋯ menu button (top-right) opens the widget's config menu.
                if (event.x >= widget.x + widget.width - MENU_HIT_DP * density &&
                    event.y <= widget.y + MENU_HIT_DP * density
                ) {
                    active = null
                    onConfigure?.invoke(widget)
                    return true
                }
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

    private data class Tone(
        val card: Int, val label: Int, val ink: Int, val track: Int,
        val tick: Int, val needle: Int, val metal: Boolean
    )

    private fun tone(family: GaugeFamily): Tone = when (family) {
        GaugeFamily.NEON -> Tone(
            0xFF0B1226.toInt(), 0xFF5FD8FF.toInt(), 0xFFDFF3FF.toInt(), 0xFF16233F.toInt(),
            0xFF3A6DA0.toInt(), 0xFFEAFFFF.toInt(), false
        )
        GaugeFamily.ANALOG -> Tone(
            0xFF262A31.toInt(), 0xFFB9BEC7.toInt(), 0xFFF0F0F0.toInt(), 0xFF0E1013.toInt(),
            0xFFC8C8C8.toInt(), 0xFFE23B3B.toInt(), true
        )
        GaugeFamily.CLASSIC -> Tone(
            context.getColor(R.color.dashboard_card), context.getColor(R.color.dashboard_muted),
            context.getColor(R.color.dashboard_foreground), context.getColor(R.color.dashboard_secondary),
            context.getColor(R.color.dashboard_muted), context.getColor(R.color.dashboard_foreground), false
        )
    }

    private fun drawWidget(canvas: Canvas, widget: DashboardWidget) {
        val bounds = RectF(widget.x, widget.y, widget.x + widget.width, widget.y + widget.height)
        val radius = 12f * density
        val t = tone(widget.family)
        val shadow = RectF(bounds).apply { offset(0f, 3f * density) }
        canvas.drawRoundRect(shadow, radius, radius, shadowPaint)
        if (t.metal) {
            metalPaint.shader = LinearGradient(
                bounds.left, bounds.top, bounds.left, bounds.bottom,
                intArrayOf(0xFF2B3038.toInt(), 0xFF1B1E24.toInt()), null, Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(bounds, radius, radius, metalPaint)
            metalPaint.shader = null
        } else {
            cardPaint.color = t.card
            canvas.drawRoundRect(bounds, radius, radius, cardPaint)
        }
        if (widget === active) canvas.drawRoundRect(bounds, radius, radius, activeFillPaint)
        canvas.drawRoundRect(bounds, radius, radius, borderPaint)
        if (widget === active) canvas.drawRoundRect(bounds, radius, radius, activeBorderPaint)

        val inset = 14f * density
        labelPaint.color = t.label
        canvas.drawText(widget.metric.label.uppercase(), bounds.left + inset, bounds.top + 26f * density, labelPaint)
        val value = data.value(widget.metric)
        val fraction = GaugeMath.fraction(value, widget.metric.minimum, widget.metric.maximum)
        valuePaint.typeface = monoBold; bigValuePaint.typeface = monoBold

        when (widget.style) {
            GaugeStyle.NUMBER -> drawNumberBody(canvas, widget, bounds, inset, value, fraction, t)
            GaugeStyle.PERCENT_ARC -> drawArcGauge(canvas, widget, bounds, value, fraction, false, t)
            GaugeStyle.TACHOMETER -> drawArcGauge(canvas, widget, bounds, value, fraction, true, t)
            GaugeStyle.BAR -> drawBarGauge(canvas, widget, bounds, inset, value, fraction, t)
            GaugeStyle.LINE -> drawLineGauge(canvas, widget, bounds, inset, value, fraction, t)
        }

        // live dot + ⋯ menu button (top-right)
        if (live) {
            liveDotPaint.color = context.getColor(R.color.dashboard_success)
            canvas.drawCircle(bounds.right - 40f * density, bounds.top + 16f * density, 3f * density, liveDotPaint)
        }
        menuDotPaint.color = t.label
        val mdx = bounds.right - 20f * density
        for (d in -1..1) canvas.drawCircle(mdx + d * 5f * density, bounds.top + 16f * density, 1.8f * density, menuDotPaint)

        drawResizeHandle(canvas, bounds, widget === active)
        drawFlash(canvas, widget, bounds, radius, fraction)
    }

    /** Big number + unit + a thin fill track. */
    private fun drawNumberBody(
        canvas: Canvas, widget: DashboardWidget, bounds: RectF, inset: Float, value: Double, fraction: Float, t: Tone
    ) {
        valuePaint.color = t.ink
        val valueText = "%.${widget.metric.decimals}f".format(value)
        canvas.drawText(valueText, bounds.left + inset, bounds.top + 65f * density, valuePaint)
        unitPaint.color = t.tick
        canvas.drawText(
            widget.metric.unit,
            bounds.left + inset + valuePaint.measureText(valueText) + 5f * density,
            bounds.top + 65f * density, unitPaint
        )
        val track = RectF(bounds.left + inset, bounds.bottom - 25f * density, bounds.right - inset, bounds.bottom - 21f * density)
        gaugeFillTrack.color = t.track
        canvas.drawRoundRect(track, 2f * density, 2f * density, gaugeFillTrack)
        gaugeFill.shader = null
        gaugeFill.color = GaugeMath.rampColor(widget.family, fraction)
        canvas.drawRoundRect(
            RectF(track.left, track.top, track.left + track.width() * fraction, track.bottom),
            2f * density, 2f * density, gaugeFill
        )
    }

    /** Percentage dial (tach=false) or tachometer (tach=true), styled per family. */
    private fun drawArcGauge(
        canvas: Canvas, widget: DashboardWidget, bounds: RectF, value: Double, fraction: Float, tach: Boolean, t: Tone
    ) {
        val fam = widget.family
        val cx = bounds.centerX()
        val top = bounds.top + 30f * density
        val avail = min(bounds.width() - 20f * density, (bounds.bottom - 10f * density) - top)
        val r = avail / 2f - 4f * density
        if (r < 6f * density) return
        val cy = top + avail / 2f
        val stroke = max(6f * density, r * (if (fam == GaugeFamily.ANALOG) 0.10f else 0.17f))
        val oval = RectF(cx - r, cy - r, cx + r, cy + r)

        if (fam == GaugeFamily.ANALOG) {
            metalPaint.shader = LinearGradient(cx - r, cy - r, cx + r, cy + r,
                intArrayOf(0xFF6C7079.toInt(), 0xFF2C2F36.toInt(), 0xFF7D828C.toInt()),
                floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
            canvas.drawCircle(cx, cy, r + stroke + 6f * density, metalPaint)
            metalPaint.shader = LinearGradient(cx - r, cy - r - stroke, cx + r, cy + r + stroke,
                intArrayOf(0xFF41454D.toInt(), 0xFF22262D.toInt(), 0xFF3A3E46.toInt()),
                floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
            canvas.drawCircle(cx, cy, r + stroke, metalPaint)
            metalPaint.shader = null
        }

        gaugeTrackStroke.color = t.track; gaugeTrackStroke.strokeWidth = stroke
        canvas.drawArc(oval, ARC_START, ARC_SWEEP, false, gaugeTrackStroke)

        val filled = if (tach) ARC_SWEEP else ARC_SWEEP * fraction
        val gi = GaugeMath.glowIntensity(fam, fraction)
        if (gi > 0f && filled > 0f) {
            glowPaint.style = Paint.Style.STROKE; glowPaint.strokeCap = Paint.Cap.ROUND
            glowPaint.color = GaugeMath.rampColor(fam, fraction)
            for (pass in 1..2) {
                glowPaint.strokeWidth = stroke + pass * 5f * density
                glowPaint.alpha = (gi * (55 - pass * 16)).toInt().coerceIn(0, 130)
                canvas.drawArc(oval, ARC_START, filled, false, glowPaint)
            }
        }
        // coloured band — neon = segmented, others = smooth
        gaugeStroke.strokeWidth = stroke
        gaugeStroke.strokeCap = if (fam == GaugeFamily.NEON) Paint.Cap.BUTT else Paint.Cap.ROUND
        val gapDeg = if (fam == GaugeFamily.NEON) (ARC_SWEEP / ARC_SEGMENTS) * 0.42f else -0.8f
        val segs = if (tach) ARC_SEGMENTS else (ARC_SEGMENTS * fraction).roundToInt()
        for (i in 0 until segs) {
            gaugeStroke.color = GaugeMath.rampColor(fam, (i + 0.5f) / ARC_SEGMENTS)
            canvas.drawArc(oval, ARC_START + ARC_SWEEP * (i.toFloat() / ARC_SEGMENTS), ARC_SWEEP / ARC_SEGMENTS - gapDeg, false, gaugeStroke)
        }
        gaugeStroke.strokeCap = Paint.Cap.ROUND

        if (fam != GaugeFamily.NEON) {
            tickPaint.color = t.tick
            for (k in 0..8) {
                val a = Math.toRadians((ARC_START + ARC_SWEEP * k / 8.0)); tickPaint.strokeWidth = 2f * density
                canvas.drawLine(cx + (cos(a) * (r - stroke - 3f * density)).toFloat(), cy + (sin(a) * (r - stroke - 3f * density)).toFloat(),
                    cx + (cos(a) * (r - stroke - 11f * density)).toFloat(), cy + (sin(a) * (r - stroke - 11f * density)).toFloat(), tickPaint)
            }
            for (k in 0 until 8) {
                val a = Math.toRadians((ARC_START + ARC_SWEEP * (k + 0.5) / 8.0)); tickPaint.strokeWidth = 1f * density
                canvas.drawLine(cx + (cos(a) * (r - stroke - 3f * density)).toFloat(), cy + (sin(a) * (r - stroke - 3f * density)).toFloat(),
                    cx + (cos(a) * (r - stroke - 7f * density)).toFloat(), cy + (sin(a) * (r - stroke - 7f * density)).toFloat(), tickPaint)
            }
        } else {
            gaugeTrackStroke.color = 0x405FD8FF.toInt(); gaugeTrackStroke.strokeWidth = 1.5f * density
            val g = r + stroke * 0.7f
            canvas.drawArc(RectF(cx - g, cy - g, cx + g, cy + g), ARC_START, ARC_SWEEP, false, gaugeTrackStroke)
        }

        if (tach) {
            val na = Math.toRadians((ARC_START + ARC_SWEEP * fraction).toDouble())
            val nr = r - stroke - 8f * density
            needlePaint.color = t.needle; needlePaint.strokeWidth = (if (fam == GaugeFamily.ANALOG) 4f else 3f) * density
            canvas.drawLine(cx, cy, cx + (cos(na) * nr).toFloat(), cy + (sin(na) * nr).toFloat(), needlePaint)
            hubPaint.color = t.needle; canvas.drawCircle(cx, cy, (if (fam == GaugeFamily.ANALOG) 7f else 5f) * density, hubPaint)
            bigValuePaint.color = t.ink; bigValuePaint.textSize = r * 0.42f
            canvas.drawText("%.${widget.metric.decimals}f".format(value), cx, bounds.bottom - 14f * density, bigValuePaint)
        } else {
            bigValuePaint.color = t.ink; bigValuePaint.textSize = r * 0.6f
            canvas.drawText("${(fraction * 100).roundToInt()}%", cx, cy + r * 0.22f, bigValuePaint)
        }
    }

    /** Progress bar that grows thicker AND longer, gradient fixed in place. */
    private fun drawBarGauge(
        canvas: Canvas, widget: DashboardWidget, bounds: RectF, inset: Float, value: Double, fraction: Float, t: Tone
    ) {
        val fam = widget.family
        valuePaint.color = t.ink
        val valueText = "%.${widget.metric.decimals}f".format(value)
        canvas.drawText(valueText, bounds.left + inset, bounds.top + 60f * density, valuePaint)
        unitPaint.color = t.tick
        canvas.drawText(widget.metric.unit,
            bounds.left + inset + valuePaint.measureText(valueText) + 5f * density, bounds.top + 60f * density, unitPaint)
        val left = bounds.left + inset
        val right = bounds.right - inset
        val barTop = bounds.top + 74f * density
        val barBottom = bounds.bottom - inset
        if (barBottom <= barTop || right <= left) return
        val rad = min(barBottom - barTop, right - left) / 2f
        val track = RectF(left, barTop, right, barBottom)
        gaugeFillTrack.color = t.track
        canvas.drawRoundRect(track, rad, rad, gaugeFillTrack)

        val fillRight = left + (right - left) * fraction
        gaugeFill.shader = LinearGradient(left, 0f, right, 0f,
            intArrayOf(GaugeMath.rampColor(fam, 0f), GaugeMath.rampColor(fam, .32f), GaugeMath.rampColor(fam, .58f),
                GaugeMath.rampColor(fam, .80f), GaugeMath.rampColor(fam, 1f)),
            floatArrayOf(0f, .32f, .58f, .80f, 1f), Shader.TileMode.CLAMP)
        val gi = GaugeMath.glowIntensity(fam, fraction)
        if (gi > 0f && fraction > 0f) {
            glowPaint.style = Paint.Style.FILL; glowPaint.color = GaugeMath.rampColor(fam, fraction)
            for (pass in 1..2) {
                glowPaint.alpha = (gi * (50 - pass * 16)).toInt().coerceIn(0, 120)
                val grow = pass * 3f * density
                canvas.save(); canvas.clipRect(left, barTop - grow, fillRight + grow, barBottom + grow)
                canvas.drawRoundRect(RectF(left - grow, barTop - grow, right, barBottom + grow), rad, rad, glowPaint); canvas.restore()
            }
        }
        canvas.save(); canvas.clipRect(left, barTop, fillRight, barBottom)
        canvas.drawRoundRect(track, rad, rad, gaugeFill); canvas.restore()
        gaugeFill.shader = null
    }

    /** Scrolling line graph fed by the widget's value history. */
    private fun drawLineGauge(
        canvas: Canvas, widget: DashboardWidget, bounds: RectF, inset: Float, value: Double, fraction: Float, t: Tone
    ) {
        val fam = widget.family
        valuePaint.color = t.ink
        val valueText = "%.${widget.metric.decimals}f".format(value)
        canvas.drawText(valueText, bounds.left + inset, bounds.top + 58f * density, valuePaint)
        unitPaint.color = t.tick
        canvas.drawText(widget.metric.unit,
            bounds.left + inset + valuePaint.measureText(valueText) + 5f * density, bounds.top + 58f * density, unitPaint)
        val left = bounds.left + inset
        val right = bounds.right - inset
        val top = bounds.top + 68f * density
        val bot = bounds.bottom - inset
        val pw = right - left; val ph = bot - top
        if (ph < 12f * density || pw < 12f * density) return
        // grid
        tickPaint.color = t.tick; tickPaint.alpha = 40; tickPaint.strokeWidth = 1f * density
        for (i in 0..4) { val y = top + ph * i / 4; canvas.drawLine(left, y, right, y, tickPaint) }
        if (fam != GaugeFamily.CLASSIC) for (i in 1 until 6) { val x = left + pw * i / 6; canvas.drawLine(x, top, x, bot, tickPaint) }
        tickPaint.alpha = 255
        val hist = widget.history
        if (hist.size < 2) return
        val n = hist.size
        fun px(i: Int) = left + pw * (i.toFloat() / (n - 1))
        fun py(i: Int) = bot - ph * hist[i].coerceIn(0f, 1f)
        val lineColor = if (fam == GaugeFamily.ANALOG) t.needle else GaugeMath.rampColor(fam, fraction)
        // area fill (classic + neon)
        if (fam != GaugeFamily.ANALOG) {
            linePath.reset(); linePath.moveTo(left, bot)
            for (i in 0 until n) linePath.lineTo(px(i), py(i))
            linePath.lineTo(right, bot); linePath.close()
            gaugeFill.shader = LinearGradient(0f, top, 0f, bot,
                intArrayOf((lineColor and 0xFFFFFF) or 0x4D000000, (lineColor and 0xFFFFFF)),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
            canvas.drawPath(linePath, gaugeFill); gaugeFill.shader = null
        }
        // glow underlay
        val gi = GaugeMath.glowIntensity(fam, fraction)
        if (gi > 0f) {
            glowPaint.style = Paint.Style.STROKE; glowPaint.strokeCap = Paint.Cap.ROUND; glowPaint.strokeJoin = Paint.Join.ROUND
            glowPaint.color = lineColor; glowPaint.strokeWidth = 6f * density; glowPaint.alpha = (gi * 90).toInt().coerceIn(0, 120)
            strokeHistory(canvas, n, ::px, ::py, glowPaint)
        }
        linePaint.color = lineColor; linePaint.strokeWidth = (if (fam == GaugeFamily.ANALOG) 1.6f else 2.4f) * density
        strokeHistory(canvas, n, ::px, ::py, linePaint)
        // head dot
        hubPaint.color = lineColor
        canvas.drawCircle(px(n - 1), py(n - 1), (if (fam == GaugeFamily.ANALOG) 3f else 4f) * density, hubPaint)
    }

    private fun strokeHistory(canvas: Canvas, n: Int, px: (Int) -> Float, py: (Int) -> Float, paint: Paint) {
        linePath.reset()
        for (i in 0 until n) { if (i == 0) linePath.moveTo(px(i), py(i)) else linePath.lineTo(px(i), py(i)) }
        canvas.drawPath(linePath, paint)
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
    private val metalPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val menuDotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val liveDotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val linePath = android.graphics.Path()
    private val monoBold = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)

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
                        .getOrDefault(GaugeStyle.NUMBER),
                    runCatching { GaugeFamily.valueOf(item.optString("family", "CLASSIC")) }
                        .getOrDefault(GaugeFamily.CLASSIC)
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
                    .put("family", it.family.name)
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
        private const val MENU_HIT_DP = 34f
        private const val LINE_POINTS = 64
    }
}
