package com.smolawin.lsposed.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.smolawin.lsposed.config.ResolvedWindowGeometry
import com.smolawin.lsposed.config.WindowConfig
import com.smolawin.lsposed.config.WindowSizeCalculator
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Interactive proportional preview of the physical screen, black border deadzone,
 * and target application window.
 *
 * Dragging the blue window box adjusts X/Y offset in real time; double-tapping re-centers to (0, 0).
 */
class ScreenPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var onOffsetChanged: ((offsetX: Int, offsetY: Int) -> Unit)? = null

    private var physicalW: Int = 1080
    private var physicalH: Int = 2400
    private var config: WindowConfig = WindowConfig()
    private var geometry: ResolvedWindowGeometry? = null

    private val screenRect = RectF()
    private val windowRect = RectF()
    private var currentScale: Float = 1f

    private var dragging = false
    private var dragStartX = 0f
    private var dragStartY = 0f
    private var dragInitialOffsetX = 0
    private var dragInitialOffsetY = 0
    private var lastTapTimeMs = 0L

    private val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#08090C")
        style = Paint.Style.FILL
    }

    private val outerStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#334155")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    private val hatchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1A2230")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }

    private val crosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#475569")
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
        pathEffect = DashPathEffect(floatArrayOf(6f, 6f), 0f)
    }

    private val windowFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2563EB")
        style = Paint.Style.FILL
    }

    private val windowStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#93C5FD")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    private val deadzonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FDE047")
        style = Paint.Style.STROKE
        strokeWidth = 2f
        pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 32f
        isFakeBoldText = true
    }

    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD5E1")
        textAlign = Paint.Align.CENTER
        textSize = 22f
    }

    fun updatePreview(physicalWidth: Int, physicalHeight: Int, windowConfig: WindowConfig) {
        physicalW = physicalWidth.coerceAtLeast(1)
        physicalH = physicalHeight.coerceAtLeast(1)
        config = windowConfig
        geometry = WindowSizeCalculator.calculate(physicalW, physicalH, windowConfig)
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val geo = geometry ?: return false
        if (currentScale <= 0f) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val now = event.eventTime
                if (now - lastTapTimeMs < 300L && screenRect.contains(event.x, event.y)) {
                    // Double-tap resets offset to dead center
                    lastTapTimeMs = 0L
                    dragging = false
                    if (config.offsetXPx != 0 || config.offsetYPx != 0) {
                        config = config.copy(offsetXPx = 0, offsetYPx = 0)
                        geometry = WindowSizeCalculator.calculate(physicalW, physicalH, config)
                        onOffsetChanged?.invoke(0, 0)
                        invalidate()
                    }
                    return true
                }
                lastTapTimeMs = now

                if (windowRect.contains(event.x, event.y)) {
                    dragging = true
                    dragStartX = event.x
                    dragStartY = event.y
                    dragInitialOffsetX = geo.offsetX
                    dragInitialOffsetY = geo.offsetY
                    parent?.requestDisallowInterceptTouchEvent(true)
                    invalidate()
                    return true
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (dragging) {
                    val dxPx = ((event.x - dragStartX) / currentScale).roundToInt()
                    val dyPx = ((event.y - dragStartY) / currentScale).roundToInt()
                    val maxX = (physicalW - geo.targetWidth) / 2
                    val maxY = (physicalH - geo.targetHeight) / 2

                    var nextX = (dragInitialOffsetX + dxPx).coerceIn(-maxX, maxX)
                    var nextY = (dragInitialOffsetY + dyPx).coerceIn(-maxY, maxY)
                    // Magnetic snap to center within 16px
                    if (abs(nextX) <= 16) nextX = 0
                    if (abs(nextY) <= 16) nextY = 0

                    if (nextX != config.offsetXPx || nextY != config.offsetYPx) {
                        config = config.copy(offsetXPx = nextX, offsetYPx = nextY)
                        geometry = WindowSizeCalculator.calculate(physicalW, physicalH, config)
                        onOffsetChanged?.invoke(nextX, nextY)
                        invalidate()
                    }
                    return true
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    dragging = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    invalidate()
                    return true
                }
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val availW = (width - paddingLeft - paddingRight).toFloat()
        val availH = (height - paddingTop - paddingBottom).toFloat()
        if (availW <= 0f || availH <= 0f) return

        val margin = 10f
        val maxW = (availW - margin * 2).coerceAtLeast(1f)
        val maxH = (availH - margin * 2).coerceAtLeast(1f)

        val scale = minOf(maxW / physicalW.toFloat(), maxH / physicalH.toFloat())
        currentScale = scale
        val drawScreenW = physicalW * scale
        val drawScreenH = physicalH * scale

        val sLeft = paddingLeft + (availW - drawScreenW) / 2f
        val sTop = paddingTop + (availH - drawScreenH) / 2f
        screenRect.set(sLeft, sTop, sLeft + drawScreenW, sTop + drawScreenH)

        // Black bezel + diagonal deadzone hatch
        val cornerR = 14f
        canvas.drawRoundRect(screenRect, cornerR, cornerR, outerPaint)

        canvas.save()
        canvas.clipRect(screenRect)
        val step = 18f
        var x = screenRect.left - drawScreenH
        while (x < screenRect.right) {
            canvas.drawLine(x, screenRect.bottom, x + drawScreenH, screenRect.top, hatchPaint)
            x += step
        }
        // Center alignment guides while dragging
        if (dragging) {
            canvas.drawLine(screenRect.centerX(), screenRect.top, screenRect.centerX(), screenRect.bottom, crosshairPaint)
            canvas.drawLine(screenRect.left, screenRect.centerY(), screenRect.right, screenRect.centerY(), crosshairPaint)
        }
        canvas.restore()

        canvas.drawRoundRect(screenRect, cornerR, cornerR, outerStrokePaint)

        val geo = geometry ?: return
        val wLeft = sLeft + geo.left * scale
        val wTop = sTop + geo.top * scale
        val wRight = sLeft + geo.right * scale
        val wBottom = sTop + geo.bottom * scale
        windowRect.set(wLeft, wTop, wRight, wBottom)

        windowFillPaint.color = if (dragging) Color.parseColor("#3B82F6") else Color.parseColor("#2563EB")
        canvas.drawRect(windowRect, windowFillPaint)
        canvas.drawRect(windowRect, windowStrokePaint)

        // Inner deadzone guide if configured
        if (config.deadzoneMarginPx > 0) {
            val dm = (config.deadzoneMarginPx * scale).coerceAtMost(minOf(windowRect.width(), windowRect.height()) / 4f)
            if (dm >= 1f) {
                canvas.drawRect(
                    windowRect.left + dm,
                    windowRect.top + dm,
                    windowRect.right - dm,
                    windowRect.bottom - dm,
                    deadzonePaint
                )
            }
        }

        val cx = windowRect.centerX()
        val cy = windowRect.centerY()
        val label = "${geo.targetWidth} × ${geo.targetHeight}"
        textPaint.textSize = (minOf(windowRect.width() / 7f, 34f)).coerceIn(16f, 34f)
        canvas.drawText(label, cx, cy, textPaint)

        if (windowRect.height() > 64f) {
            subTextPaint.textSize = (textPaint.textSize * 0.68f).coerceIn(13f, 20f)
            val sub = when {
                dragging -> "偏移 (${geo.offsetX}, ${geo.offsetY})"
                config.blockBorderTouch -> "可拖动调节位置 · 双击居中"
                else -> "未开启黑边防误触"
            }
            canvas.drawText(sub, cx, cy + textPaint.textSize * 1.15f, subTextPaint)
        }
    }
}
