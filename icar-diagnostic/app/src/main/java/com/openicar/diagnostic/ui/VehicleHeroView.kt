package com.openicar.diagnostic.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import com.openicar.diagnostic.R
import com.openicar.diagnostic.obd.VinDecoder

/**
 * A static "hero banner" of the project car. Replaces the old spinning 3D car views.
 *
 * If a purchased model pack supplies a real photo for the decoded VIN (see
 * [CarImageLibrary]) it is shown; otherwise the view draws a clean, theme-coloured
 * side-profile illustration so the banner always looks intentional. When a VIN is set it
 * is stamped on a small number plate along the bottom - "a panel showing the VIN".
 */
class VehicleHeroView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val lowerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = shade(context.getColor(R.color.accent), 0.62f)
    }
    private val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC1D2A3A.toInt() }
    private val tirePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF12181F.toInt() }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.selected_lift) }
    private val hubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.accent) }
    private val trimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.selected_edge) }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x22000000 }
    private val platePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.chrome) }
    private val plateText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.chrome_text)
        typeface = android.graphics.Typeface.MONOSPACE
        textAlign = Paint.Align.CENTER
    }
    private val photoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private var vin: String? = null
    private var photo: Bitmap? = null

    private val bodyPath = Path()
    private val glassPath = Path()

    /**
     * Point the banner at a vehicle. [vin] drives both the number plate and the model-pack
     * photo lookup. Passing null clears the plate and shows only the illustration.
     */
    fun setVehicle(vin: String?) {
        val cleaned = vin?.filter { it.isLetterOrDigit() }?.uppercase()?.takeIf { it.isNotBlank() }
        this.vin = cleaned
        val imageKey = cleaned?.let { VinDecoder.decode(it)?.imageKey }
        photo = CarImageLibrary.photoFor(context, imageKey)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val plateHeight = if (vin != null) h * 0.16f else 0f
        val stage = RectF(0f, 0f, w, h - plateHeight)

        val supplied = photo
        if (supplied != null) {
            drawPhoto(canvas, supplied, stage)
        } else {
            drawIllustration(canvas, stage)
        }
        vin?.let { drawPlate(canvas, it, RectF(0f, h - plateHeight, w, h)) }
    }

    private fun drawPhoto(canvas: Canvas, bitmap: Bitmap, stage: RectF) {
        // Fit the photo inside the stage, preserving aspect ratio (letterboxed).
        val scale = minOf(stage.width() / bitmap.width, stage.height() / bitmap.height)
        val dw = bitmap.width * scale
        val dh = bitmap.height * scale
        val left = stage.centerX() - dw / 2f
        val top = stage.centerY() - dh / 2f
        canvas.drawBitmap(
            bitmap,
            Rect(0, 0, bitmap.width, bitmap.height),
            RectF(left, top, left + dw, top + dh),
            photoPaint
        )
    }

    private fun drawIllustration(canvas: Canvas, stage: RectF) {
        // Work in a padded box so the car never touches the edges.
        val pad = stage.width() * 0.06f
        val left = stage.left + pad
        val top = stage.top + pad
        val cw = stage.width() - pad * 2f
        val ch = stage.height() - pad * 2f
        fun px(nx: Float) = left + nx * cw
        fun py(ny: Float) = top + ny * ch

        // Ground shadow.
        canvas.drawOval(px(0.12f), py(0.86f), px(0.90f), py(0.98f), shadowPaint)

        // Body: a smooth fastback side profile in normalized coords.
        bodyPath.reset()
        bodyPath.moveTo(px(0.04f), py(0.66f))
        bodyPath.cubicTo(px(0.05f), py(0.60f), px(0.14f), py(0.58f), px(0.22f), py(0.57f))
        bodyPath.cubicTo(px(0.30f), py(0.56f), px(0.34f), py(0.46f), px(0.44f), py(0.40f))
        bodyPath.cubicTo(px(0.54f), py(0.34f), px(0.66f), py(0.34f), px(0.74f), py(0.42f))
        bodyPath.cubicTo(px(0.80f), py(0.47f), px(0.90f), py(0.50f), px(0.95f), py(0.56f))
        bodyPath.cubicTo(px(0.98f), py(0.60f), px(0.97f), py(0.66f), px(0.94f), py(0.70f))
        bodyPath.lineTo(px(0.06f), py(0.70f))
        bodyPath.cubicTo(px(0.04f), py(0.69f), px(0.03f), py(0.68f), px(0.04f), py(0.66f))
        bodyPath.close()

        bodyPaint.shader = LinearGradient(
            0f, py(0.34f), 0f, py(0.70f),
            tint(context.getColor(R.color.accent), 1.18f),
            shade(context.getColor(R.color.accent), 0.82f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(bodyPath, bodyPaint)
        bodyPaint.shader = null

        // Lower sill accent.
        canvas.drawRect(px(0.10f), py(0.70f), px(0.90f), py(0.735f), lowerPaint)

        // Greenhouse / windows.
        glassPath.reset()
        glassPath.moveTo(px(0.34f), py(0.46f))
        glassPath.cubicTo(px(0.40f), py(0.40f), px(0.52f), py(0.375f), px(0.60f), py(0.40f))
        glassPath.cubicTo(px(0.66f), py(0.42f), px(0.70f), py(0.46f), px(0.72f), py(0.50f))
        glassPath.lineTo(px(0.38f), py(0.50f))
        glassPath.close()
        canvas.drawPath(glassPath, glassPaint)
        // B-pillar hint.
        canvas.drawRect(px(0.515f), py(0.40f), px(0.535f), py(0.50f), glassPaint)

        // Belt-line trim.
        val trim = Paint(trimPaint).apply { style = Paint.Style.STROKE; strokeWidth = ch * 0.012f }
        canvas.drawLine(px(0.30f), py(0.505f), px(0.74f), py(0.505f), trim)

        // Wheels.
        val wheelY = py(0.73f)
        val wheelR = ch * 0.16f
        drawWheel(canvas, px(0.26f), wheelY, wheelR)
        drawWheel(canvas, px(0.74f), wheelY, wheelR)
    }

    private fun drawWheel(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        canvas.drawCircle(cx, cy, r, tirePaint)
        canvas.drawCircle(cx, cy, r * 0.60f, rimPaint)
        canvas.drawCircle(cx, cy, r * 0.24f, hubPaint)
    }

    private fun drawPlate(canvas: Canvas, text: String, area: RectF) {
        val inset = area.height() * 0.14f
        val plate = RectF(
            area.centerX() - area.width() * 0.42f,
            area.top + inset,
            area.centerX() + area.width() * 0.42f,
            area.bottom - inset
        )
        val radius = plate.height() * 0.28f
        canvas.drawRoundRect(plate, radius, radius, platePaint)
        // Size the VIN text to fit the plate width.
        var size = plate.height() * 0.52f
        plateText.textSize = size
        val maxWidth = plate.width() * 0.9f
        val measured = plateText.measureText(text)
        if (measured > maxWidth) {
            size *= maxWidth / measured
            plateText.textSize = size
        }
        val baseline = plate.centerY() - (plateText.descent() + plateText.ascent()) / 2f
        canvas.drawText(text, plate.centerX(), baseline, plateText)
    }

    /** Multiply an ARGB colour toward white (factor > 1) — a quick highlight. */
    private fun tint(color: Int, factor: Float): Int {
        val r = ((color shr 16 and 0xff) * factor).coerceAtMost(255f).toInt()
        val g = ((color shr 8 and 0xff) * factor).coerceAtMost(255f).toInt()
        val b = ((color and 0xff) * factor).coerceAtMost(255f).toInt()
        return (0xff shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** Multiply an ARGB colour toward black (factor < 1) — a quick shade. */
    private fun shade(color: Int, factor: Float): Int {
        val r = ((color shr 16 and 0xff) * factor).toInt()
        val g = ((color shr 8 and 0xff) * factor).toInt()
        val b = ((color and 0xff) * factor).toInt()
        return (0xff shl 24) or (r shl 16) or (g shl 8) or b
    }
}
