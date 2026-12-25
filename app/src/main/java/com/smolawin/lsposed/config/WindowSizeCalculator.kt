package com.smolawin.lsposed.config

import kotlin.math.roundToInt

data class ResolvedWindowGeometry(
    val physicalWidth: Int,
    val physicalHeight: Int,
    val targetWidth: Int,
    val targetHeight: Int,
    val offsetX: Int,
    val offsetY: Int,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val padLeft: Int get() = left
    val padTop: Int get() = top
    val padRight: Int get() = (physicalWidth - right).coerceAtLeast(0)
    val padBottom: Int get() = (physicalHeight - bottom).coerceAtLeast(0)

    val hasBorders: Boolean
        get() = targetWidth < physicalWidth || targetHeight < physicalHeight

    /** Proportional scale factor relative to physical display (in (0, 1]). */
    val scaleFactor: Float
        get() {
            if (physicalWidth <= 0 || physicalHeight <= 0) return 1f
            return minOf(
                targetWidth.toFloat() / physicalWidth.toFloat(),
                targetHeight.toFloat() / physicalHeight.toFloat()
            ).coerceIn(0.1f, 1f)
        }
}

object WindowSizeCalculator {

    fun calculate(
        physicalWidth: Int,
        physicalHeight: Int,
        config: WindowConfig
    ): ResolvedWindowGeometry? {
        if (physicalWidth <= 0 || physicalHeight <= 0) return null

        val screenLandscape = physicalWidth > physicalHeight

        val (rawW, rawH) = when (config.sizeMode) {
            SizeSpecMode.EXACT_PX -> {
                var w = config.widthPx
                var h = config.heightPx
                if (config.autoSwapOrientation && w != h) {
                    val cfgLandscape = w > h
                    if (screenLandscape != cfgLandscape) {
                        val tmp = w
                        w = h
                        h = tmp
                    }
                }
                w to h
            }

            SizeSpecMode.PERCENTAGE -> {
                var wp = config.widthPercent.coerceIn(WindowConfig.MIN_PERCENT, WindowConfig.MAX_PERCENT)
                var hp = config.heightPercent.coerceIn(WindowConfig.MIN_PERCENT, WindowConfig.MAX_PERCENT)
                if (config.autoSwapOrientation && wp != hp) {
                    val cfgLandscape = wp > hp
                    if (screenLandscape != cfgLandscape) {
                        val tmp = wp
                        wp = hp
                        hp = tmp
                    }
                }
                val w = (physicalWidth * (wp / 100.0)).roundToInt()
                val h = (physicalHeight * (hp / 100.0)).roundToInt()
                w to h
            }

            SizeSpecMode.ASPECT_SCALE -> {
                var aw = config.aspectW.coerceAtLeast(1)
                var ah = config.aspectH.coerceAtLeast(1)
                if (config.autoSwapOrientation && aw != ah) {
                    val cfgLandscape = aw > ah
                    if (screenLandscape != cfgLandscape) {
                        val tmp = aw
                        aw = ah
                        ah = tmp
                    }
                }
                val ratio = aw.toDouble() / ah.toDouble()
                val scale = config.aspectScalePercent.coerceIn(WindowConfig.MIN_PERCENT, WindowConfig.MAX_PERCENT) / 100.0
                val fitW: Double
                val fitH: Double
                if (physicalWidth.toDouble() / physicalHeight.toDouble() >= ratio) {
                    fitH = physicalHeight.toDouble()
                    fitW = fitH * ratio
                } else {
                    fitW = physicalWidth.toDouble()
                    fitH = fitW / ratio
                }
                (fitW * scale).roundToInt() to (fitH * scale).roundToInt()
            }
        }

        val minW = WindowConfig.MIN_DIMENSION_PX.coerceAtMost(physicalWidth)
        val minH = WindowConfig.MIN_DIMENSION_PX.coerceAtMost(physicalHeight)

        val targetW = rawW.coerceIn(minW, physicalWidth)
        val targetH = rawH.coerceIn(minH, physicalHeight)

        val centerLeft = (physicalWidth - targetW) / 2
        val centerTop = (physicalHeight - targetH) / 2

        val clampedOffsetX = config.offsetXPx.coerceIn(-centerLeft, centerLeft)
        val clampedOffsetY = config.offsetYPx.coerceIn(-centerTop, centerTop)

        val left = (centerLeft + clampedOffsetX).coerceIn(0, physicalWidth - targetW)
        val top = (centerTop + clampedOffsetY).coerceIn(0, physicalHeight - targetH)

        return ResolvedWindowGeometry(
            physicalWidth = physicalWidth,
            physicalHeight = physicalHeight,
            targetWidth = targetW,
            targetHeight = targetH,
            offsetX = clampedOffsetX,
            offsetY = clampedOffsetY,
            left = left,
            top = top,
            right = left + targetW,
            bottom = top + targetH
        )
    }

    /**
     * Computes the effective densityDpi for the target window based on [DpiMode].
     * Returns null when [DpiMode.KEEP_ORIGINAL] is selected.
     */
    fun computeTargetDpi(
        originalDpi: Int,
        geometry: ResolvedWindowGeometry,
        config: WindowConfig
    ): Int? {
        if (originalDpi <= 0) return null
        return when (config.dpiMode) {
            DpiMode.KEEP_ORIGINAL -> null
            DpiMode.AUTO_SCALE -> {
                val scaled = (originalDpi * geometry.scaleFactor).roundToInt()
                scaled.coerceIn(WindowConfig.MIN_DPI, WindowConfig.MAX_DPI)
            }
            DpiMode.CUSTOM_DPI -> config.customDpi.coerceIn(WindowConfig.MIN_DPI, WindowConfig.MAX_DPI)
        }
    }

    /**
     * Fits a long:short aspect ratio (e.g. 16:9, 4:3, 1:1) cleanly inside the given physical
     * display dimensions, automatically matching the display's portrait/landscape orientation.
     */
    fun fitAspect(physW: Int, physH: Int, longRatio: Double, shortRatio: Double): Pair<Int, Int> {
        if (physW <= 0 || physH <= 0 || longRatio <= 0.0 || shortRatio <= 0.0) {
            return WindowConfig.MIN_DIMENSION_PX to WindowConfig.MIN_DIMENSION_PX
        }
        val minW = WindowConfig.MIN_DIMENSION_PX.coerceAtMost(physW)
        val minH = WindowConfig.MIN_DIMENSION_PX.coerceAtMost(physH)
        val isLandscape = physW >= physH
        val (w, h) = if (isLandscape) {
            val ratio = longRatio / shortRatio
            val fitW = (physH * ratio).roundToInt()
            if (fitW <= physW) fitW to physH else physW to (physW / ratio).roundToInt()
        } else {
            val ratio = shortRatio / longRatio
            val fitH = (physW / ratio).roundToInt()
            if (fitH <= physH) physW to fitH else (physH * ratio).roundToInt() to physH
        }
        return w.coerceIn(minW, physW) to h.coerceIn(minH, physH)
    }
}
