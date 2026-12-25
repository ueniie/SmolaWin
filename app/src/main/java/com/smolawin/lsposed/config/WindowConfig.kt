package com.smolawin.lsposed.config

import org.json.JSONObject

data class WindowConfig(
    val enabled: Boolean = true,
    val sizeMode: SizeSpecMode = SizeSpecMode.EXACT_PX,
    val widthPx: Int = DEFAULT_WIDTH_PX,
    val heightPx: Int = DEFAULT_HEIGHT_PX,
    val widthPercent: Int = DEFAULT_PERCENT,
    val heightPercent: Int = DEFAULT_PERCENT,
    val aspectW: Int = 16,
    val aspectH: Int = 9,
    val aspectScalePercent: Int = 90,
    val autoSwapOrientation: Boolean = true,
    val offsetXPx: Int = 0,
    val offsetYPx: Int = 0,
    val mode: WindowMode = WindowMode.WINDOW_LAYOUT,
    val immersiveMode: Boolean = true,
    val blockBorderTouch: Boolean = true,
    val deadzoneMarginPx: Int = 0,
    val dpiMode: DpiMode = DpiMode.KEEP_ORIGINAL,
    val customDpi: Int = DEFAULT_CUSTOM_DPI,
    val spoofDisplayMetrics: Boolean = false,
    val constrainFullscreenDialogs: Boolean = true,
    val pauseInMultiWindow: Boolean = true,
    val debugLogging: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("enabled", enabled)
        put("sizeMode", sizeMode.id)
        put("widthPx", widthPx)
        put("heightPx", heightPx)
        put("widthPercent", widthPercent)
        put("heightPercent", heightPercent)
        put("aspectW", aspectW)
        put("aspectH", aspectH)
        put("aspectScalePercent", aspectScalePercent)
        put("autoSwapOrientation", autoSwapOrientation)
        put("offsetXPx", offsetXPx)
        put("offsetYPx", offsetYPx)
        put("mode", mode.id)
        put("immersiveMode", immersiveMode)
        put("blockBorderTouch", blockBorderTouch)
        put("deadzoneMarginPx", deadzoneMarginPx)
        put("dpiMode", dpiMode.id)
        put("customDpi", customDpi)
        put("spoofDisplayMetrics", spoofDisplayMetrics)
        put("constrainFullscreenDialogs", constrainFullscreenDialogs)
        put("pauseInMultiWindow", pauseInMultiWindow)
        put("debugLogging", debugLogging)
    }

    fun shortSummary(): String = when (sizeMode) {
        SizeSpecMode.EXACT_PX -> "${widthPx}×${heightPx}"
        SizeSpecMode.PERCENTAGE -> "${widthPercent}%×${heightPercent}%"
        SizeSpecMode.ASPECT_SCALE -> "${aspectW}:${aspectH}@${aspectScalePercent}%"
    }

    companion object {
        const val DEFAULT_WIDTH_PX = 1080
        const val DEFAULT_HEIGHT_PX = 1920
        const val MIN_DIMENSION_PX = 200
        const val DEFAULT_PERCENT = 85
        const val MIN_PERCENT = 20
        const val MAX_PERCENT = 100
        const val DEFAULT_CUSTOM_DPI = 360
        const val MIN_DPI = 120
        const val MAX_DPI = 960

        fun fromJson(json: JSONObject, fallback: WindowConfig = WindowConfig()): WindowConfig {
            return WindowConfig(
                enabled = json.optBoolean("enabled", fallback.enabled),
                sizeMode = SizeSpecMode.fromId(json.optInt("sizeMode", fallback.sizeMode.id)),
                widthPx = json.optInt("widthPx", fallback.widthPx).coerceAtLeast(MIN_DIMENSION_PX),
                heightPx = json.optInt("heightPx", fallback.heightPx).coerceAtLeast(MIN_DIMENSION_PX),
                widthPercent = json.optInt("widthPercent", fallback.widthPercent).coerceIn(MIN_PERCENT, MAX_PERCENT),
                heightPercent = json.optInt("heightPercent", fallback.heightPercent).coerceIn(MIN_PERCENT, MAX_PERCENT),
                aspectW = json.optInt("aspectW", fallback.aspectW).coerceIn(1, 100),
                aspectH = json.optInt("aspectH", fallback.aspectH).coerceIn(1, 100),
                aspectScalePercent = json.optInt("aspectScalePercent", fallback.aspectScalePercent)
                    .coerceIn(MIN_PERCENT, MAX_PERCENT),
                autoSwapOrientation = json.optBoolean("autoSwapOrientation", fallback.autoSwapOrientation),
                offsetXPx = json.optInt("offsetXPx", fallback.offsetXPx),
                offsetYPx = json.optInt("offsetYPx", fallback.offsetYPx),
                mode = WindowMode.fromId(json.optInt("mode", fallback.mode.id)),
                immersiveMode = json.optBoolean("immersiveMode", fallback.immersiveMode),
                blockBorderTouch = json.optBoolean("blockBorderTouch", fallback.blockBorderTouch),
                deadzoneMarginPx = json.optInt("deadzoneMarginPx", fallback.deadzoneMarginPx).coerceAtLeast(0),
                dpiMode = DpiMode.fromId(json.optInt("dpiMode", fallback.dpiMode.id)),
                customDpi = json.optInt("customDpi", fallback.customDpi).coerceIn(MIN_DPI, MAX_DPI),
                spoofDisplayMetrics = json.optBoolean("spoofDisplayMetrics", fallback.spoofDisplayMetrics),
                constrainFullscreenDialogs = json.optBoolean(
                    "constrainFullscreenDialogs",
                    fallback.constrainFullscreenDialogs
                ),
                pauseInMultiWindow = json.optBoolean("pauseInMultiWindow", fallback.pauseInMultiWindow),
                debugLogging = json.optBoolean("debugLogging", fallback.debugLogging)
            )
        }
    }
}
