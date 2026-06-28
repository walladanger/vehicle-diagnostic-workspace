package com.openicar.diagnostic.ui.widget

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import androidx.core.content.ContextCompat
import com.openicar.diagnostic.R

/**
 * A nightingale-rose / polar-area progress indicator. The full circle is divided into N
 * equal wedges; each wedge represents one phase. Wedges are drawn at three sizes —
 * pending (short, muted), active (pulsing), complete (full radius). The combined shape
 * doubles as a logo motif, and the three colors are read from theme color resources so
 * they recolor automatically when the app theme changes.
 */
class NightingaleProgressView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class State { PENDING, ACTIVE, COMPLETE }

    data class Phase(val label: String, var state: State = State.PENDING)

    private val phases = mutableListOf<Phase>()
    private val arcRect = RectF()

    private var pendingColor = ContextCompat.getColor(context, R.color.rose_pending)
    private var activeColor = ContextCompat.getColor(context, R.color.rose_active)
    private var completeColor = ContextCompat.getColor(context, R.color.rose_complete)
    private var hubColor = ContextCompat.getColor(context, R.color.rose_hub)

    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val hubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }

    private var pulseFraction = 0f
    private val pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 900L
        repeatCount = ValueAnimator.INFINITE
        repeatMode = ValueAnimator.REVERSE
        interpolator = AccelerateDecelerateInterpolator()
        addUpdateListener {
            pulseFraction = it.animatedValue as Float
            invalidate()
        }
    }

    fun setPhases(labels: List<String>) {
        phases.clear()
        labels.forEach { phases += Phase(it) }
        invalidate()
    }

    /**
     * Mark phases [0, activeIndex) as complete and `activeIndex` as active. Anything after
     * is left pending. Triggers the pulse animation while an active phase exists.
     */
    fun setActive(activeIndex: Int) {
        if (phases.isEmpty()) return
        val bounded = activeIndex.coerceIn(0, phases.size)
        phases.forEachIndexed { i, phase ->
            phase.state = when {
                i < bounded -> State.COMPLETE
                i == bounded -> State.ACTIVE
                else -> State.PENDING
            }
        }
        if (bounded < phases.size && !pulseAnimator.isStarted) pulseAnimator.start()
        invalidate()
    }

    fun setAllComplete() {
        phases.forEach { it.state = State.COMPLETE }
        pulseAnimator.cancel()
        pulseFraction = 0f
        invalidate()
    }

    fun reset() {
        phases.forEach { it.state = State.PENDING }
        pulseAnimator.cancel()
        pulseFraction = 0f
        invalidate()
    }

    /** Allows overriding the three rose colors at runtime (e.g. when the theme switches). */
    fun setRoseColors(pending: Int, active: Int, complete: Int, hub: Int = hubColor) {
        pendingColor = pending
        activeColor = active
        completeColor = complete
        hubColor = hub
        invalidate()
    }

    override fun onDetachedFromWindow() {
        pulseAnimator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        if (phases.isEmpty()) return
        val size = minOf(width, height).toFloat()
        val cx = width / 2f
        val cy = height / 2f
        val maxRadius = size / 2f * 0.92f
        val pendingRadius = maxRadius * 0.34f
        val activePulse = pendingRadius + (maxRadius - pendingRadius) * (0.55f + 0.45f * pulseFraction)

        val anglePer = 360f / phases.size
        val gapDeg = if (phases.size >= 6) 6f else 4f

        phases.forEachIndexed { i, phase ->
            val r = when (phase.state) {
                State.PENDING -> pendingRadius
                State.ACTIVE -> activePulse
                State.COMPLETE -> maxRadius
            }
            arcRect.set(cx - r, cy - r, cx + r, cy + r)
            arcPaint.color = when (phase.state) {
                State.PENDING -> pendingColor
                State.ACTIVE -> activeColor
                State.COMPLETE -> completeColor
            }
            edgePaint.color = (arcPaint.color and 0x00FFFFFF) or (0x55 shl 24)
            val startAngle = -90f + i * anglePer + gapDeg / 2f
            val sweepAngle = anglePer - gapDeg
            canvas.drawArc(arcRect, startAngle, sweepAngle, true, arcPaint)
            canvas.drawArc(arcRect, startAngle, sweepAngle, true, edgePaint)
        }

        // Centre hub keeps the rose readable when every segment is at maximum radius.
        val hubRadius = pendingRadius * 0.55f
        hubPaint.color = hubColor
        canvas.drawCircle(cx, cy, hubRadius, hubPaint)
    }

    companion object {
        val DEFAULT_BLUETOOTH_PHASES = listOf(
            "Pair", "Wake", "Reset", "Configure", "Probe", "Identify"
        )
    }
}
