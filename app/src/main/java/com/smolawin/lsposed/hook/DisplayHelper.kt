package com.smolawin.lsposed.hook

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.graphics.Point
import android.os.Build
import android.util.DisplayMetrics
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

    @Suppress("DEPRECATION")
    fun getRealDisplaySize(context: Context): Pair<Int, Int> = withBypassMetricsHook {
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
            // Fall through to resources DisplayMetrics
        }
        val dm = context.resources.displayMetrics
        if (dm.widthPixels > 0 && dm.heightPixels > 0) {
            cachedPhysicalW = dm.widthPixels
            cachedPhysicalH = dm.heightPixels
        }
        dm.widthPixels to dm.heightPixels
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
