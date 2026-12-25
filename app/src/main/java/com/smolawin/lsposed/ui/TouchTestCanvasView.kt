package com.smolawin.lsposed.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.smolawin.lsposed.config.ResolvedWindowGeometry
import com.smolawin.lsposed.config.WindowConfig
import com.smolawin.lsposed.config.WindowSizeCalculator
import com.smolawin.lsposed.hook.TouchBorderFilter

/**
 * Fullscreen interactive sandbox that runs the exact same [TouchBorderFilter] engine used
 * by the LSPosed hook, allowing users to verify palm rejection and multi-touch isolation live.
 */
class TouchTestCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var onStatsChanged: ((blockedEvents: Int, activeFingers: Int, downPairs: Int, geo: ResolvedWindowGeometry?) -> Unit)? = null

    private var config: WindowConfig = WindowConfig()
    private var geometry: ResolvedWindowGeometry? = null
    private val activeRect = RectF()
    private val filterBounds = RectF()
    private val touchFilter = TouchBorderFilter()

    private data class ActiveFinger(
        val id: Int,
        var x: Float,
        var y: Float,
        val path: Path = Path()
    )

    private data class BlockedPulse(
        val x: Float,
        val y: Float,
        val createdAtMs: Long
    )

    private val activeFingers = LinkedHashMap<Int, ActiveFinger>()
    private val blockedPulses = ArrayDeque<BlockedPulse>(16)

    private var blockedEventCount: Int = 0
    private var completedTapPairs: Int = 0
    private var showBorderPulse: Boolean = true

    private val fingerColors = intArrayOf(
        Color.parseColor("#34D399"),
        Color.parseColor("#60A5FA"),
        Color.parseColor("#F472B6"),
        Color.parseColor("#FBBF24"),
        Color.parseColor("#A78BFA"),
        Color.parseColor("#2DD4BF")
    )

    private val activeBgPaint = Paint().apply {
        color = Color.parseColor("#0F172A")
        style = Paint.Style.FILL
    }

    private val gridPaint = Paint().apply {
        color = Color.parseColor("#1E293B")
        strokeWidth = 2f
    }

    private val activeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3B82F6")
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }

    private val deadzonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FDE047")
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
    }

    private val fingerCirclePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val fingerStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val fingerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        textAlign = Paint.Align.CENTER
        textSize = 30f
        isFakeBoldText = true
    }

    private val blockedPulsePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EF4444")
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }

    private val hintTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        textAlign = Paint.Align.CENTER
        textSize = 32f
    }

    fun configure(windowConfig: WindowConfig) {
        config = windowConfig
        recalculateGeometry(width, height)
        resetStats()
    }

    fun setShowBorderPulse(show: Boolean) {
        showBorderPulse = show
        invalidate()
    }

    fun resetStats() {
        touchFilter.reset()
        activeFingers.clear()
        blockedPulses.clear()
        blockedEventCount = 0
        completedTapPairs = 0
        notifyStats()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        recalculateGeometry(w, h)
    }

    private fun recalculateGeometry(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val geo = WindowSizeCalculator.calculate(w, h, config)
        geometry = geo
        if (geo != null) {
            activeRect.set(geo.left.toFloat(), geo.top.toFloat(), geo.right.toFloat(), geo.bottom.toFloat())
            val maxMargin = minOf(activeRect.width(), activeRect.height()) / 4f
            val m = config.deadzoneMarginPx.toFloat().coerceIn(0f, maxMargin)
            filterBounds.set(activeRect.left + m, activeRect.top + m, activeRect.right - m, activeRect.bottom - m)
        }
        notifyStats()
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (geometry == null) return false

        // Record visual diagnostic pulses for touches that land on the black border
        if (config.blockBorderTouch &&
            (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN)
        ) {
            val idx = event.actionIndex
            val px = event.getX(idx)
            val py = event.getY(idx)
            if (!filterBounds.contains(px, py)) {
                blockedEventCount++
                if (showBorderPulse) {
                    if (blockedPulses.size >= 16) blockedPulses.removeFirst()
                    blockedPulses.addLast(BlockedPulse(px, py, System.currentTimeMillis()))
                }
            }
        }

        if (!config.blockBorderTouch) {
            processSanitizedEvent(event)
            notifyStats()
            invalidate()
            return true
        }

        when (val result = touchFilter.filter(event, filterBounds)) {
            TouchBorderFilter.Result.PassThrough -> {
                processSanitizedEvent(event)
            }

            TouchBorderFilter.Result.Drop -> {
                if (event.actionMasked == MotionEvent.ACTION_MOVE) {
                    blockedEventCount++
                }
            }

            is TouchBorderFilter.Result.Replace -> {
                try {
                    processSanitizedEvent(result.newEvent)
                } finally {
                    result.newEvent.recycle()
                }
            }
        }

        notifyStats()
        invalidate()
        return true
    }

    /**
     * Simulates the target app/game receiving ONLY sanitized events from [TouchBorderFilter].
     */
    private fun processSanitizedEvent(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activeFingers.clear()
                val pid = ev.getPointerId(0)
                val x = ev.getX(0)
                val y = ev.getY(0)
                val finger = ActiveFinger(pid, x, y)
                finger.path.moveTo(x, y)
                activeFingers[pid] = finger
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = ev.actionIndex
                val pid = ev.getPointerId(idx)
                val x = ev.getX(idx)
                val y = ev.getY(idx)
                val finger = ActiveFinger(pid, x, y)
                finger.path.moveTo(x, y)
                activeFingers[pid] = finger
            }

            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until ev.pointerCount) {
                    val pid = ev.getPointerId(i)
                    val x = ev.getX(i)
                    val y = ev.getY(i)
                    val finger = activeFingers[pid]
                    if (finger != null) {
                        finger.x = x
                        finger.y = y
                        finger.path.lineTo(x, y)
                    }
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val idx = ev.actionIndex
                val pid = ev.getPointerId(idx)
                activeFingers.remove(pid)
            }

            MotionEvent.ACTION_UP -> {
                completedTapPairs++
                activeFingers.clear()
            }

            MotionEvent.ACTION_CANCEL -> {
                activeFingers.clear()
            }
        }
    }

    private fun notifyStats() {
        onStatsChanged?.invoke(blockedEventCount, activeFingers.size, completedTapPairs, geometry)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        // Pure OLED black border background
        canvas.drawColor(Color.BLACK)

        val geo = geometry ?: return

        // Draw active window viewport
        canvas.drawRect(activeRect, activeBgPaint)

        // Subtle grid inside active window
        canvas.save()
        canvas.clipRect(activeRect)
        val step = 100f
        var gx = activeRect.left + step
        while (gx < activeRect.right) {
            canvas.drawLine(gx, activeRect.top, gx, activeRect.bottom, gridPaint)
            gx += step
        }
        var gy = activeRect.top + step
        while (gy < activeRect.bottom) {
            canvas.drawLine(activeRect.left, gy, activeRect.right, gy, gridPaint)
            gy += step
        }
        canvas.restore()

        canvas.drawRect(activeRect, activeBorderPaint)

        if (config.deadzoneMarginPx > 0) {
            canvas.drawRect(filterBounds, deadzonePaint)
        }

        if (activeFingers.isEmpty()) {
            val line1 = "手掌按住黑边，蓝框内多指点击或划线"
            val line2 = "窗口区域：${geo.targetWidth} × ${geo.targetHeight} px"
            val maxTextWidth = (activeRect.width() * 0.9f).coerceAtLeast(100f)
            hintTextPaint.textSize = 32f
            val measured = hintTextPaint.measureText(line1)
            if (measured > maxTextWidth) {
                hintTextPaint.textSize = (32f * (maxTextWidth / measured)).coerceAtLeast(14f)
            }
            canvas.save()
            canvas.clipRect(activeRect)
            canvas.drawText(line1, activeRect.centerX(), activeRect.centerY() - hintTextPaint.textSize * 0.4f, hintTextPaint)
            canvas.drawText(line2, activeRect.centerX(), activeRect.centerY() + hintTextPaint.textSize * 1.1f, hintTextPaint)
            canvas.restore()
        }

        // Draw active finger trails and badges
        for (finger in activeFingers.values) {
            val color = fingerColors[Math.floorMod(finger.id, fingerColors.size)]
            fingerStrokePaint.color = color
            fingerCirclePaint.color = color
            canvas.drawPath(finger.path, fingerStrokePaint)
            canvas.drawCircle(finger.x, finger.y, 44f, fingerCirclePaint)
            canvas.drawText("#${finger.id}", finger.x, finger.y + 10f, fingerTextPaint)
        }

        // Draw fading red rings on black border where touches were blocked
        if (showBorderPulse && blockedPulses.isNotEmpty()) {
            val now = System.currentTimeMillis()
            var hasLivePulse = false
            while (blockedPulses.isNotEmpty() && now - blockedPulses.first().createdAtMs > 550L) {
                blockedPulses.removeFirst()
            }
            for (pulse in blockedPulses) {
                val age = (now - pulse.createdAtMs).coerceIn(0L, 550L)
                val progress = age / 550f
                val alpha = ((1f - progress) * 210f).toInt().coerceIn(0, 255)
                blockedPulsePaint.alpha = alpha
                canvas.drawCircle(pulse.x, pulse.y, 26f + progress * 46f, blockedPulsePaint)
                hasLivePulse = true
            }
            if (hasLivePulse) {
                postInvalidateOnAnimation()
            }
        }
    }
}
