package org.codeaurora.snapcam

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs

class CameraOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var gridMode: Int = 1 // 0=Off, 1=3x3, 2=Golden, 3=Crosshair
        set(value) {
            field = value
            invalidate()
        }

    var showLeveler: Boolean = true
        set(value) {
            field = value
            invalidate()
        }

    var rollDegrees: Float = 0f
        set(value) {
            field = value
            if (showLeveler) invalidate()
        }

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(85, 255, 255, 255)
        strokeWidth = 1.5f
        style = Paint.Style.STROKE
    }

    private val levelGuidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(120, 255, 255, 255)
        strokeWidth = 2.5f
        style = Paint.Style.STROKE
    }

    private val levelActivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFD700")
        strokeWidth = 3.5f
        style = Paint.Style.STROKE
    }

    private val focusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFD700")
        strokeWidth = 3.5f
        style = Paint.Style.STROKE
    }

    private var focusX = -1f
    private var focusY = -1f
    private var focusBoxRadius = 70f
    private var focusAlpha = 0
    private var focusAnimator: ValueAnimator? = null

    private val hideFocusRunnable = Runnable {
        focusAlpha = 0
        invalidate()
    }

    fun showFocusRing(x: Float, y: Float) {
        focusX = x
        focusY = y
        focusAlpha = 255
        removeCallbacks(hideFocusRunnable)
        focusAnimator?.cancel()

        focusAnimator = ValueAnimator.ofFloat(105f, 64f).apply {
            duration = 240L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                focusBoxRadius = it.animatedValue as Float
                invalidate()
            }
            start()
        }

        postDelayed(hideFocusRunnable, 2200L)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w == 0f || h == 0f) return

        // 1. Draw Grid
        when (gridMode) {
            1 -> { // 3x3 Rule of Thirds
                canvas.drawLine(w / 3f, 0f, w / 3f, h, gridPaint)
                canvas.drawLine(2f * w / 3f, 0f, 2f * w / 3f, h, gridPaint)
                canvas.drawLine(0f, h / 3f, w, h / 3f, gridPaint)
                canvas.drawLine(0f, 2f * h / 3f, w, 2f * h / 3f, gridPaint)
            }
            2 -> { // Golden Ratio (0.382 / 0.618)
                val x1 = w * 0.382f
                val x2 = w * 0.618f
                val y1 = h * 0.382f
                val y2 = h * 0.618f
                canvas.drawLine(x1, 0f, x1, h, gridPaint)
                canvas.drawLine(x2, 0f, x2, h, gridPaint)
                canvas.drawLine(0f, y1, w, y1, gridPaint)
                canvas.drawLine(0f, y2, w, y2, gridPaint)
            }
            3 -> { // Crosshair Center
                val cx = w / 2f
                val cy = h / 2f
                canvas.drawLine(cx - 45f, cy, cx + 45f, cy, gridPaint)
                canvas.drawLine(cx, cy - 45f, cx, cy + 45f, gridPaint)
                canvas.drawCircle(cx, cy, 80f, gridPaint)
            }
        }

        // 2. Virtual Horizon Leveler
        if (showLeveler && abs(rollDegrees) < 35f) {
            val cx = w / 2f
            val cy = h / 2f
            val isLevel = abs(rollDegrees) <= 1.5f
            levelActivePaint.color = if (isLevel) Color.parseColor("#4CD964") else Color.parseColor("#FFD700")

            // Fixed horizon ticks
            canvas.drawLine(cx - 110f, cy, cx - 65f, cy, levelGuidePaint)
            canvas.drawLine(cx + 65f, cy, cx + 110f, cy, levelGuidePaint)

            // Rotating tilt bar
            canvas.save()
            canvas.rotate(-rollDegrees, cx, cy)
            canvas.drawLine(cx - 58f, cy, cx + 58f, cy, levelActivePaint)
            canvas.restore()
        }

        // 3. Tap-to-Focus Reticle
        if (focusAlpha > 0 && focusX >= 0f && focusY >= 0f) {
            focusPaint.alpha = focusAlpha
            val r = focusBoxRadius
            val corner = r * 0.32f

            // Top-Left corner
            canvas.drawLine(focusX - r, focusY - r, focusX - r + corner, focusY - r, focusPaint)
            canvas.drawLine(focusX - r, focusY - r, focusX - r, focusY - r + corner, focusPaint)
            // Top-Right corner
            canvas.drawLine(focusX + r, focusY - r, focusX + r - corner, focusY - r, focusPaint)
            canvas.drawLine(focusX + r, focusY - r, focusX + r, focusY - r + corner, focusPaint)
            // Bottom-Left corner
            canvas.drawLine(focusX - r, focusY + r, focusX - r + corner, focusY + r, focusPaint)
            canvas.drawLine(focusX - r, focusY + r, focusX - r, focusY + r - corner, focusPaint)
            // Bottom-Right corner
            canvas.drawLine(focusX + r, focusY + r, focusX + r - corner, focusY + r, focusPaint)
            canvas.drawLine(focusX + r, focusY + r, focusX + r, focusY + r - corner, focusPaint)
        }
    }
}
