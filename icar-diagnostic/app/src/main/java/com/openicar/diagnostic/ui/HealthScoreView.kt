package com.openicar.diagnostic.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.HealthBand
import com.openicar.diagnostic.obd.HealthScore

/**
 * The 0-100 health gauge: a 240-degree arc that fills to the score, coloured by band, with the
 * number and the band label in the middle.
 *
 * Flat like the rest of the theme (no elevation, no gradients) and, like the other custom dials
 * in this app, it owns its colours — the colour is the headline, so it must not follow the
 * red/zinc tokens.
 */
class HealthScoreView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = context.getColor(R.color.health_track)
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val scorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        color = context.getColor(R.color.dashboard_foreground)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = context.getColor(R.color.dashboard_muted)
    }

    private val oval = RectF()
    private var animator: ValueAnimator? = null

    /** The score actually drawn — animates up to the target so the gauge sweeps into place. */
    private var shownScore = 0f
    private var band: HealthBand = HealthBand.EXCELLENT
    private var hasScore = false

    /** Show [score], sweeping the arc up from where it currently sits. */
    fun setScore(score: HealthScore, animate: Boolean = true) {
        band = score.band
        hasScore = true
        arcPaint.color = context.getColor(colorFor(score.band))
        animator?.cancel()
        val target = score.score.toFloat()
        if (!animate) {
            shownScore = target
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(shownScore, target).apply {
            duration = 650L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                shownScore = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    /** Back to the empty state — used while a scan is still running. */
    fun clear() {
        animator?.cancel()
        hasScore = false
        shownScore = 0f
        invalidate()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = resolveSize((220 * resources.displayMetrics.density).toInt(), widthMeasureSpec)
        // A 240-degree arc is wider than it is tall, so ask for less height than width — but
        // enough to clear the band label, whose baseline sits at about 0.73 * width.
        setMeasuredDimension(width, resolveSize((width * HEIGHT_RATIO).toInt(), heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val stroke = width * 0.085f
        trackPaint.strokeWidth = stroke
        arcPaint.strokeWidth = stroke
        scorePaint.textSize = width * 0.30f
        labelPaint.textSize = width * 0.082f

        val inset = stroke / 2f + width * 0.02f
        val size = width - inset * 2f
        oval.set(inset, inset, inset + size, inset + size)

        canvas.drawArc(oval, START_ANGLE, SWEEP, false, trackPaint)
        if (hasScore && shownScore > 0f) {
            canvas.drawArc(oval, START_ANGLE, SWEEP * (shownScore / 100f), false, arcPaint)
        }

        val centreY = oval.centerY() + scorePaint.textSize * 0.30f
        if (hasScore) {
            canvas.drawText(shownScore.toInt().toString(), oval.centerX(), centreY, scorePaint)
            canvas.drawText(
                band.label,
                oval.centerX(),
                centreY + labelPaint.textSize * 1.7f,
                labelPaint
            )
        } else {
            canvas.drawText("--", oval.centerX(), centreY, scorePaint)
            canvas.drawText(
                "Not scanned yet",
                oval.centerX(),
                centreY + labelPaint.textSize * 1.7f,
                labelPaint
            )
        }
    }

    private fun colorFor(band: HealthBand): Int = when (band) {
        HealthBand.EXCELLENT -> R.color.health_excellent
        HealthBand.GOOD -> R.color.health_good
        HealthBand.FAIR -> R.color.health_fair
        HealthBand.POOR -> R.color.health_poor
        HealthBand.CRITICAL -> R.color.health_critical
    }

    private companion object {
        /** 240-degree arc with the gap at the bottom, so it reads like a dial. */
        const val START_ANGLE = 150f
        const val SWEEP = 240f
        /** Tall enough for the arc, the score, and the band label underneath it. */
        const val HEIGHT_RATIO = 0.82f
    }
}
