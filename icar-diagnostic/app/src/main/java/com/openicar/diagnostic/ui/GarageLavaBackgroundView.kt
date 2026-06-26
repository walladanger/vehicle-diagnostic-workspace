package com.openicar.diagnostic.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import com.openicar.diagnostic.R
import kotlin.math.cos
import kotlin.math.sin

class GarageLavaBackgroundView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val base = context.getColor(R.color.canvas)
    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 18_000L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }
    private var phase = 0f

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!animator.isStarted) animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(base)
        drawBlob(canvas, 0.22f, 0.18f, 0.52f, 0.0f, 0x33404953)
        drawBlob(canvas, 0.78f, 0.30f, 0.42f, 1.7f, 0x26343740)
        drawBlob(canvas, 0.35f, 0.72f, 0.56f, 3.2f, 0x22161A21)
        drawBlob(canvas, 0.88f, 0.82f, 0.36f, 4.6f, 0x22DF2828)
    }

    private fun drawBlob(canvas: Canvas, baseX: Float, baseY: Float, radiusScale: Float, offset: Float, color: Int) {
        val t = phase * Math.PI.toFloat() * 2f + offset
        val cx = width * (baseX + sin(t) * 0.08f)
        val cy = height * (baseY + cos(t * 0.8f) * 0.07f)
        val radius = width.coerceAtLeast(height) * radiusScale
        paint.shader = RadialGradient(
            cx,
            cy,
            radius,
            intArrayOf(color, 0x00000000),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius, paint)
        paint.shader = null
    }
}
