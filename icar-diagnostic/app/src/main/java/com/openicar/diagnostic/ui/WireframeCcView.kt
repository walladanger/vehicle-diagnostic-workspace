package com.openicar.diagnostic.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import com.openicar.diagnostic.R
import kotlin.math.cos
import kotlin.math.sin

class WireframeCcView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private data class Vertex(val x: Float, val y: Float, val z: Float)
    private data class Edge(val a: Int, val b: Int)

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.brand)
        strokeWidth = 2.2f
        style = Paint.Style.STROKE
        alpha = 185
    }
    private val softPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.accent)
        strokeWidth = 1.2f
        style = Paint.Style.STROKE
        alpha = 82
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        strokeWidth = 3.8f
        style = Paint.Style.STROKE
        alpha = 90
    }

    private var angle = 0f
    private val animator = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 14_000L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            angle = it.animatedValue as Float
            invalidate()
        }
    }

    private val vertices = listOf(
        Vertex(-2.9f, 0.30f, -0.95f), Vertex(2.8f, 0.30f, -0.95f),
        Vertex(3.15f, 0.00f, -0.72f), Vertex(2.95f, -0.24f, -0.45f),
        Vertex(-2.95f, -0.24f, -0.45f), Vertex(-3.15f, 0.00f, -0.72f),
        Vertex(-2.35f, 0.78f, -0.72f), Vertex(-1.15f, 1.30f, -0.58f),
        Vertex(1.05f, 1.28f, -0.58f), Vertex(2.18f, 0.72f, -0.72f),
        Vertex(-2.65f, 0.20f, 0.95f), Vertex(2.55f, 0.20f, 0.95f),
        Vertex(2.95f, -0.08f, 0.72f), Vertex(2.62f, -0.34f, 0.45f),
        Vertex(-2.62f, -0.34f, 0.45f), Vertex(-2.95f, -0.08f, 0.72f),
        Vertex(-2.05f, 0.70f, 0.72f), Vertex(-0.98f, 1.16f, 0.58f),
        Vertex(0.82f, 1.13f, 0.58f), Vertex(1.92f, 0.63f, 0.72f),
        Vertex(-2.35f, -0.34f, -1.02f), Vertex(-1.68f, -0.34f, -1.02f),
        Vertex(1.42f, -0.34f, -1.02f), Vertex(2.10f, -0.34f, -1.02f),
        Vertex(-2.20f, -0.34f, 1.02f), Vertex(-1.52f, -0.34f, 1.02f),
        Vertex(1.22f, -0.34f, 1.02f), Vertex(1.92f, -0.34f, 1.02f)
    )

    private val edges = listOf(
        Edge(0, 1), Edge(1, 2), Edge(2, 3), Edge(3, 4), Edge(4, 5), Edge(5, 0),
        Edge(6, 7), Edge(7, 8), Edge(8, 9), Edge(9, 1), Edge(6, 0),
        Edge(10, 11), Edge(11, 12), Edge(12, 13), Edge(13, 14), Edge(14, 15), Edge(15, 10),
        Edge(16, 17), Edge(17, 18), Edge(18, 19), Edge(19, 11), Edge(16, 10),
        Edge(0, 10), Edge(1, 11), Edge(2, 12), Edge(3, 13), Edge(4, 14), Edge(5, 15),
        Edge(6, 16), Edge(7, 17), Edge(8, 18), Edge(9, 19),
        Edge(7, 10), Edge(8, 11), Edge(16, 1), Edge(19, 0),
        Edge(20, 21), Edge(22, 23), Edge(24, 25), Edge(26, 27),
        Edge(20, 24), Edge(21, 25), Edge(22, 26), Edge(23, 27),
        Edge(20, 6), Edge(23, 9), Edge(24, 16), Edge(27, 19)
    )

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
        val projected = vertices.map(::project)
        edges.forEach { edge ->
            val a = projected[edge.a]
            val b = projected[edge.b]
            canvas.drawLine(a.x + 2f, a.y + 3f, b.x + 2f, b.y + 3f, shadowPaint)
            canvas.drawLine(a.x, a.y, b.x, b.y, if (edge.a % 3 == 0) softPaint else linePaint)
        }
    }

    private fun project(vertex: Vertex): PointF {
        val radians = Math.toRadians(angle.toDouble())
        val rotatedX = vertex.x * cos(radians).toFloat() - vertex.z * sin(radians).toFloat()
        val rotatedZ = vertex.x * sin(radians).toFloat() + vertex.z * cos(radians).toFloat()
        val depth = 7.2f + rotatedZ
        val scale = width.coerceAtMost(height) * 0.09f * (7.2f / depth)
        val centerX = width * 0.53f
        val centerY = height * 0.88f
        return PointF(centerX + rotatedX * scale, centerY - vertex.y * scale)
    }
}
