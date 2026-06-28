package com.openicar.diagnostic.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import com.openicar.diagnostic.R
import kotlin.math.cos
import kotlin.math.sin

class SolidCcView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private data class Vertex(val x: Float, val y: Float, val z: Float)
    private data class Face(val points: IntArray, val color: Int)

    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.line)
        strokeWidth = 1.6f
        style = Paint.Style.STROKE
        alpha = 190
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66000000
        style = Paint.Style.FILL
    }

    private var angle = 18f
    private val animator = ValueAnimator.ofFloat(18f, 378f).apply {
        duration = 16_000L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            angle = it.animatedValue as Float
            invalidate()
        }
    }

    private val vertices = listOf(
        Vertex(-3.2f, -0.36f, -0.92f), Vertex(3.05f, -0.36f, -0.92f),
        Vertex(3.28f, -0.10f, -0.70f), Vertex(2.74f, 0.34f, -0.76f),
        Vertex(1.55f, 0.52f, -0.84f), Vertex(0.72f, 1.08f, -0.72f),
        Vertex(-0.90f, 1.14f, -0.72f), Vertex(-1.92f, 0.55f, -0.82f),
        Vertex(-2.90f, 0.36f, -0.78f), Vertex(-3.38f, -0.04f, -0.70f),
        Vertex(-3.0f, -0.34f, 0.92f), Vertex(2.82f, -0.34f, 0.92f),
        Vertex(3.04f, -0.08f, 0.70f), Vertex(2.50f, 0.30f, 0.76f),
        Vertex(1.34f, 0.46f, 0.84f), Vertex(0.56f, 0.96f, 0.72f),
        Vertex(-0.76f, 1.02f, 0.72f), Vertex(-1.70f, 0.50f, 0.82f),
        Vertex(-2.64f, 0.32f, 0.78f), Vertex(-3.10f, -0.02f, 0.70f),
        Vertex(-2.36f, -0.34f, -0.96f), Vertex(-1.56f, -0.34f, -0.96f),
        Vertex(1.36f, -0.34f, -0.96f), Vertex(2.16f, -0.34f, -0.96f),
        Vertex(-2.16f, -0.34f, 0.96f), Vertex(-1.36f, -0.34f, 0.96f),
        Vertex(1.12f, -0.34f, 0.96f), Vertex(1.92f, -0.34f, 0.96f)
    )

    private val faces = listOf(
        Face(intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9), 0xFF20252D.toInt()),
        Face(intArrayOf(10, 19, 18, 17, 16, 15, 14, 13, 12, 11), 0xFF323842.toInt()),
        Face(intArrayOf(0, 10, 11, 1), 0xFF171B22.toInt()),
        Face(intArrayOf(9, 19, 10, 0), 0xFF252B34.toInt()),
        Face(intArrayOf(1, 11, 12, 2), 0xFF2B313B.toInt()),
        Face(intArrayOf(3, 13, 14, 4), 0xFF3F4652.toInt()),
        Face(intArrayOf(4, 14, 15, 5), 0xFF111821.toInt()),
        Face(intArrayOf(5, 15, 16, 6), 0xFF101721.toInt()),
        Face(intArrayOf(6, 16, 17, 7), 0xFF151D28.toInt()),
        Face(intArrayOf(7, 17, 18, 8), 0xFF363D47.toInt()),
        Face(intArrayOf(20, 21, 25, 24), 0xFF0B0D10.toInt()),
        Face(intArrayOf(22, 23, 27, 26), 0xFF0B0D10.toInt()),
        Face(intArrayOf(3, 13, 12, 2), 0xFF52679F.toInt()),
        Face(intArrayOf(8, 18, 19, 9), 0xFF118B7D.toInt())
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
        canvas.drawOval(width * 0.20f, height * 0.74f, width * 0.83f, height * 0.92f, shadowPaint)
        val projected = vertices.map(::project)
        faces.sortedBy { face -> face.points.map { depth(vertices[it]) }.average() }.forEach { face ->
            drawFace(canvas, projected, face)
        }
    }

    private fun drawFace(canvas: Canvas, projected: List<PointF>, face: Face) {
        val path = Path()
        face.points.forEachIndexed { index, pointIndex ->
            val point = projected[pointIndex]
            if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
        }
        path.close()
        bodyPaint.color = face.color
        canvas.drawPath(path, bodyPaint)
        canvas.drawPath(path, edgePaint)
    }

    private fun depth(vertex: Vertex): Float {
        val radians = Math.toRadians(angle.toDouble())
        return vertex.x * sin(radians).toFloat() + vertex.z * cos(radians).toFloat()
    }

    private fun project(vertex: Vertex): PointF {
        val radians = Math.toRadians(angle.toDouble())
        val rotatedX = vertex.x * cos(radians).toFloat() - vertex.z * sin(radians).toFloat()
        val rotatedZ = depth(vertex)
        val depth = 7.6f + rotatedZ
        val scale = width.coerceAtMost(height) * 0.105f * (7.6f / depth)
        val centerX = width * 0.52f
        val centerY = height * 0.82f
        return PointF(centerX + rotatedX * scale, centerY - vertex.y * scale)
    }
}
