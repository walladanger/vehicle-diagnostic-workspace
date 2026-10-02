package com.openicar.diagnostic.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import com.openicar.diagnostic.performance.GForcePeaks
import com.openicar.diagnostic.performance.GForceReading
import java.util.Locale

/**
 * The traction circle: cornering force left/right across the screen, acceleration and braking
 * up and down, with the current force drawn as a ball that chases the car's behaviour.
 *
 * A circle rather than two bar gauges because grip is a shared budget — a tyre that will take
 * 0.9 g of braking will not also take 0.9 g of cornering at the same time. Plotting both axes
 * on one chart shows the combined force directly as the ball's distance from the centre, so
 * trail-braking into a corner traces a recognisable arc towards the rim. Two separate bars
 * would hide exactly the thing worth seeing.
 *
 * The fading trail is the recent history, so a glance after a corner still shows what the car
 * just did — useful since the driver is, one hopes, looking at the road at the time.
 *
 * Like the other custom dials in this app this view owns its colours rather than taking app
 * theme tokens, so retheming the app does not quietly wreck the readability of the plot.
 */
class GForceMeterView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = Color.parseColor("#27272A")
    }
    private val outerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = Color.parseColor("#3F3F46")
    }
    private val crosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = Color.parseColor("#27272A")
    }
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ballPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#DC2626")
    }
    private val ballGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#4CDC2626")
    }
    private val peakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = Color.parseColor("#F59E0B")
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 10f * density
        color = Color.parseColor("#71717A")
    }
    private val readoutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 26f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        color = Color.parseColor("#FAFAFA")
    }
    private val readoutLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 11f * density
        color = Color.parseColor("#A1A1AA")
    }

    /** The full-scale force at the rim. 1.2 g covers a road car on road tyres with headroom. */
    var scaleG: Double = DEFAULT_SCALE_G
        set(value) {
            field = value.coerceAtLeast(0.2)
            invalidate()
        }

    private var reading: GForceReading = GForceReading.ZERO
    private var peaks: GForcePeaks = GForcePeaks()
    private val trail = ArrayDeque<GForceReading>()
    private var calibrated = false

    /** Push the latest reading; the previous one rolls into the trail. */
    fun show(reading: GForceReading, peaks: GForcePeaks, calibrated: Boolean = true) {
        this.reading = reading
        this.peaks = peaks
        this.calibrated = calibrated
        trail.addLast(reading)
        while (trail.size > TRAIL_LENGTH) trail.removeFirst()
        invalidate()
    }

    fun clearTrail() {
        trail.clear()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = resolveSize((260 * density).toInt(), widthMeasureSpec)
        // Square: the plot is only honest if both axes share a scale.
        setMeasuredDimension(width, resolveSize(width, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val centerX = width / 2f
        val centerY = height / 2f
        val radius = minOf(width, height) / 2f - 18f * density

        // Grid rings, labelled in g so the scale is readable without a legend.
        for (step in 1..RING_COUNT) {
            val fraction = step.toFloat() / RING_COUNT
            val paint = if (step == RING_COUNT) outerRingPaint else ringPaint
            canvas.drawCircle(centerX, centerY, radius * fraction, paint)
            if (step < RING_COUNT) {
                canvas.drawText(
                    String.format(Locale.US, "%.1f", scaleG * fraction),
                    centerX + radius * fraction,
                    centerY - 3f * density,
                    labelPaint
                )
            }
        }
        canvas.drawLine(centerX - radius, centerY, centerX + radius, centerY, crosshairPaint)
        canvas.drawLine(centerX, centerY - radius, centerX, centerY + radius, crosshairPaint)

        canvas.drawText("ACCEL", centerX, centerY - radius - 5f * density, labelPaint)
        canvas.drawText("BRAKE", centerX, centerY + radius + 13f * density, labelPaint)
        canvas.drawText("L", centerX - radius - 8f * density, centerY + 4f * density, labelPaint)
        canvas.drawText("R", centerX + radius + 8f * density, centerY + 4f * density, labelPaint)

        if (!calibrated) {
            canvas.drawText("Not calibrated", centerX, centerY, readoutLabelPaint)
            return
        }

        // Peak hold: a ring at the furthest combined force seen, so the best effort stays
        // visible after the ball has fallen back to the middle.
        if (peaks.combined > 0.01) {
            val peakRadius = (peaks.combined / scaleG).coerceAtMost(1.0).toFloat() * radius
            canvas.drawCircle(centerX, centerY, peakRadius, peakPaint)
        }

        // Trail, oldest faintest.
        trail.forEachIndexed { index, past ->
            val age = (index + 1).toFloat() / trail.size
            trailPaint.color = Color.argb((110 * age * age).toInt(), 220, 38, 38)
            val (x, y) = plot(past, centerX, centerY, radius)
            canvas.drawCircle(x, y, 2.5f * density + 1.5f * density * age, trailPaint)
        }

        val (ballX, ballY) = plot(reading, centerX, centerY, radius)
        canvas.drawCircle(ballX, ballY, 13f * density, ballGlowPaint)
        canvas.drawCircle(ballX, ballY, 7f * density, ballPaint)

        canvas.drawText(
            String.format(Locale.US, "%.2f g", reading.combined),
            centerX,
            centerY - 4f * density,
            readoutPaint
        )
        canvas.drawText("combined", centerX, centerY + 12f * density, readoutLabelPaint)
    }

    /**
     * Map a reading to screen coordinates. Lateral runs right-positive across the screen;
     * longitudinal is negated because acceleration (positive) belongs at the top, and screen
     * y grows downward.
     */
    private fun plot(
        value: GForceReading,
        centerX: Float,
        centerY: Float,
        radius: Float
    ): Pair<Float, Float> {
        val clampedX = (value.lateral / scaleG).coerceIn(-1.0, 1.0)
        val clampedY = (value.longitudinal / scaleG).coerceIn(-1.0, 1.0)
        return (centerX + radius * clampedX.toFloat()) to (centerY - radius * clampedY.toFloat())
    }

    companion object {
        const val DEFAULT_SCALE_G = 1.2
        private const val RING_COUNT = 4
        /** ~3 s of history at the screen's refresh cadence. */
        private const val TRAIL_LENGTH = 48
    }
}
