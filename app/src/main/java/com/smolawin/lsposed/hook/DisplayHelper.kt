package com.smolawin.lsposed.hook

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.DisplayMetrics
import android.view.Display
import android.view.Surface
import android.view.WindowManager

object DisplayHelper {
    private val bypassMetricsHook = object : ThreadLocal<Boolean>() {
        override fun initialValue(): Boolean = false
    }

    @Volatile
    private var cachedOriginalDpi: Int = 0

    @Volatile
    private var cachedPhysicalW: Int = 0

    @Volatile
    private var cachedPhysicalH: Int = 0

    fun isBypassingMetricsHook(): Boolean = bypassMetricsHook.get() == true

    inline fun <T> withBypassMetricsHook(block: () -> T): T {
        val prev = isBypassingMetricsHook()
        setBypass(true)
        return try {
            block()
        } finally {
            setBypass(prev)
        }
    }

    @PublishedApi
    internal fun setBypass(value: Boolean) {
        bypassMetricsHook.set(value)
    }

    /**
     * Captures the true unmodified system densityDpi once so repeated DPI scaling hooks
     * never compound-shrink the density.
     */
    fun getOriginalDensityDpi(fallbackDpi: Int = DisplayMetrics.DENSITY_DEFAULT): Int {
        val cached = cachedOriginalDpi
        if (cached > 0) return cached
        val sysDpi = withBypassMetricsHook {
            runCatching { Resources.getSystem().displayMetrics.densityDpi }.getOrDefault(0)
        }
        val resolved = when {
            sysDpi > 0 -> sysDpi
            fallbackDpi > 0 -> fallbackDpi
            else -> DisplayMetrics.DENSITY_DEFAULT
        }
        cachedOriginalDpi = resolved
        return resolved
    }

    fun getLastKnownPhysicalSize(): Pair<Int, Int>? {
        val w = cachedPhysicalW
        val h = cachedPhysicalH
        return if (w > 0 && h > 0) w to h else null
    }

    /**
     * Resolves the true physical display size in the current orientation without ever being
     * poisoned by Activity window bounds, compat downscaling, or mutated app DisplayMetrics.
     */
    @Suppress("DEPRECATION")
    fun getRealDisplaySize(context: Context): Pair<Int, Int> = withBypassMetricsHook {
        // 1. DisplayManager default display -> getRealSize / hardware Display.Mode (immune to Activity window size)
        try {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
            if (display != null) {
                val pt = Point()
                display.getRealSize(pt)
                if (pt.x > 0 && pt.y > 0) {
                    cachedPhysicalW = pt.x
                    cachedPhysicalH = pt.y
                    return@withBypassMetricsHook pt.x to pt.y
                }
                val mode = display.mode
                if (mode != null && mode.physicalWidth > 0 && mode.physicalHeight > 0) {
                    val rot = display.rotation
                    val rotated = rot == Surface.ROTATION_90 || rot == Surface.ROTATION_270
                    val w = if (rotated) mode.physicalHeight else mode.physicalWidth
                    val h = if (rotated) mode.physicalWidth else mode.physicalHeight
                    cachedPhysicalW = w
                    cachedPhysicalH = h
                    return@withBypassMetricsHook w to h
                }
            }
        } catch (_: Throwable) {
            // Fall through
        }

        // 2. WindowManager maximumWindowMetrics / defaultDisplay
        try {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            if (wm != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val bounds = wm.maximumWindowMetrics.bounds
                    if (bounds.width() > 0 && bounds.height() > 0) {
                        cachedPhysicalW = bounds.width()
                        cachedPhysicalH = bounds.height()
                        return@withBypassMetricsHook bounds.width() to bounds.height()
                    }
                }
                val display = wm.defaultDisplay
                if (display != null) {
                    val point = Point()
                    display.getRealSize(point)
                    if (point.x > 0 && point.y > 0) {
                        cachedPhysicalW = point.x
                        cachedPhysicalH = point.y
                        return@withBypassMetricsHook point.x to point.y
                    }
                }
            }
        } catch (_: Throwable) {
            // Fall through
        }

        // 3. Last known cached physical size or immutable system Resources (NEVER mutated app Resources)
        getLastKnownPhysicalSize()?.let { return@withBypassMetricsHook it }

        val sysDm = Resources.getSystem().displayMetrics
        sysDm.widthPixels to sysDm.heightPixels
    }

    fun findActivity(context: Context?): Activity? {
        var ctx = context
        var depth = 0
        while (ctx != null && depth < 12) {
            if (ctx is Activity) return ctx
            ctx = (ctx as? ContextWrapper)?.baseContext
            depth++
        }
        return null
    }
}
