package com.openicar.diagnostic.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import com.openicar.diagnostic.R
import kotlin.math.abs
import kotlin.math.cos

class ShowroomCarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = 0x99FFFFFF.toInt()
    }
    private val tirePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF111820.toInt() }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE6EDF1.toInt() }
    private val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC223045.toInt() }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.accent) }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 }
    private var phase = 0f
    private val animator = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 13_000L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!animator.isStarted) animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val turn = cos(Math.toRadians(phase.toDouble())).toFloat()
        val bodyScale = 0.72f + 0.28f * abs(turn)
        val direction = if (turn >= 0f) 1f else -1f
        val cx = w * 0.5f
        val cy = h * 0.59f
        val carW = w * 0.82f * bodyScale
        val carH = h * 0.42f
        val left = cx - carW / 2f
        val right = cx + carW / 2f
        val roofY = cy - carH * 0.66f
        val beltY = cy - carH * 0.18f
        val baseY = cy + carH * 0.28f

        canvas.drawOval(w * 0.14f, h * 0.72f, w * 0.86f, h * 0.88f, shadowPaint)

        paint.shader = LinearGradient(
            left, roofY, right, baseY,
            intArrayOf(Color.WHITE, 0xFFE8EEF2.toInt(), 0xFFAEB9C2.toInt()),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        paint.style = Paint.Style.FILL
        val body = Path().apply {
            moveTo(left + carW * 0.06f, baseY)
            cubicTo(left + carW * 0.08f, beltY, left + carW * 0.20f, beltY, left + carW * 0.28f, beltY)
            cubicTo(left + carW * 0.36f, roofY, left + carW * 0.62f, roofY, left + carW * 0.72f, beltY)
            cubicTo(left + carW * 0.87f, beltY, right - carW * 0.05f, beltY + carH * 0.05f, right - carW * 0.02f, baseY)
            lineTo(right - carW * 0.09f, baseY + carH * 0.08f)
            lineTo(left + carW * 0.09f, baseY + carH * 0.08f)
            close()
        }
        canvas.drawPath(body, paint)
        canvas.drawPath(body, stroke)
        paint.shader = null

        val cabin = Path().apply {
            moveTo(left + carW * 0.35f, beltY - carH * 0.03f)
            lineTo(left + carW * 0.44f, roofY + carH * 0.08f)
            lineTo(left + carW * 0.62f, roofY + carH * 0.08f)
            lineTo(left + carW * 0.70f, beltY - carH * 0.02f)
            close()
        }
        canvas.drawPath(cabin, glassPaint)
        canvas.drawLine(left + carW * 0.53f, roofY + carH * 0.1f, left + carW * 0.53f, beltY - carH * 0.03f, stroke)

        val wheelY = baseY + carH * 0.04f
        val wheelR = carH * 0.18f
        drawWheel(canvas, left + carW * 0.27f, wheelY, wheelR, direction)
        drawWheel(canvas, left + carW * 0.76f, wheelY, wheelR, direction)
        canvas.drawRect(left + carW * 0.08f, beltY + carH * 0.13f, right - carW * 0.08f, beltY + carH * 0.16f, accentPaint)
        canvas.drawOval(RectF(right - carW * 0.10f, beltY + carH * 0.02f, right - carW * 0.03f, beltY + carH * 0.10f), accentPaint)
    }

    private fun drawWheel(canvas: Canvas, x: Float, y: Float, radius: Float, direction: Float) {
        canvas.drawCircle(x, y, radius, tirePaint)
        canvas.drawCircle(x, y, radius * 0.63f, rimPaint)
        canvas.drawCircle(x, y, radius * 0.25f, tirePaint)
        repeat(6) { index ->
            val angle = Math.toRadians((phase * direction + index * 60f).toDouble())
            canvas.drawLine(
                x,
                y,
                x + kotlin.math.cos(angle).toFloat() * radius * 0.55f,
                y + kotlin.math.sin(angle).toFloat() * radius * 0.55f,
                tirePaint
            )
        }
    }
}
