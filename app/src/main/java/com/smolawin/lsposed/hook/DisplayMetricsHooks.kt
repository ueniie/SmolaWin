package com.smolawin.lsposed.hook

import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.util.DisplayMetrics
import android.view.Display
import android.view.View
import android.view.WindowManager
import android.view.WindowMetrics
import com.smolawin.lsposed.config.ConfigStore
import com.smolawin.lsposed.config.DpiMode
import com.smolawin.lsposed.config.WindowConfig
import com.smolawin.lsposed.config.WindowSizeCalculator
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import kotlin.math.roundToInt

/**
 * Handles both optional DisplayMetrics / WindowMetrics spoofing and DPI scaling policies
 * ([DpiMode.AUTO_SCALE] / [DpiMode.CUSTOM_DPI]).
 *
 * Always calculates target bounds from true physical screen dimensions (never from already-resized
 * window bounds or mutated DisplayMetrics) to prevent recursive compound shrinking.
 */
class DisplayMetricsHooks(
    private val classLoader: ClassLoader,
    private val configReader: ConfigStore.HookConfigReader
) {
    fun install() {
        hookDisplayMetricsMethod("getMetrics")
        hookDisplayMetricsMethod("getRealMetrics")
        hookDisplayPointMethod("getSize")
        hookDisplayPointMethod("getRealSize")
        hookResourcesDisplayMetrics()
        hookResourcesUpdateConfiguration()
        hookWindowVisibleDisplayFrame()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            hookCurrentWindowMetrics()
        }
    }

    private fun needsMetricsHook(config: WindowConfig): Boolean {
        return config.enabled && (config.spoofDisplayMetrics || config.dpiMode != DpiMode.KEEP_ORIGINAL)
    }

    private fun resolveOrientationMatchedPhysicalSize(hintW: Int, hintH: Int): Pair<Int, Int>? {
        val base = DisplayHelper.getLastKnownPhysicalSize()
            ?: DisplayHelper.withBypassMetricsHook {
                runCatching {
                    val sysDm = Resources.getSystem().displayMetrics
                    if (sysDm.widthPixels >= 100 && sysDm.heightPixels >= 100) {
                        sysDm.widthPixels to sysDm.heightPixels
                    } else {
                        null
                    }
                }.getOrNull()
            }
            ?: if (hintW >= 100 && hintH >= 100) hintW to hintH else return null

        val hintLand = hintW > hintH
        val baseLand = base.first > base.second
        return if (hintW > 0 && hintH > 0 && hintW != hintH && hintLand != baseLand) {
            base.second to base.first
        } else {
            base
        }
    }

    private fun applyToDisplayMetrics(
        dm: DisplayMetrics,
        config: WindowConfig,
        useLiveDmAsPhysical: Boolean
    ) {
        val (physW, physH) = if (useLiveDmAsPhysical && dm.widthPixels > 0 && dm.heightPixels > 0) {
            dm.widthPixels to dm.heightPixels
        } else {
            resolveOrientationMatchedPhysicalSize(dm.widthPixels, dm.heightPixels) ?: return
        }
        if (physW <= 0 || physH <= 0) return

        val geo = WindowSizeCalculator.calculate(physW, physH, config) ?: return

        if (config.spoofDisplayMetrics) {
            dm.widthPixels = geo.targetWidth
            dm.heightPixels = geo.targetHeight
        }

        val origDpi = DisplayHelper.getOriginalDensityDpi(dm.densityDpi)
        val targetDpi = WindowSizeCalculator.computeTargetDpi(origDpi, geo, config)
        if (targetDpi != null && targetDpi != dm.densityDpi) {
            val prevDensity = dm.density.takeIf { it > 0f } ?: (origDpi / 160f)
            val fontScale = (dm.scaledDensity / prevDensity).takeIf { it in 0.5f..3.0f } ?: 1f
            val newDensity = targetDpi / 160f
            dm.densityDpi = targetDpi
            dm.density = newDensity
            @Suppress("DEPRECATION")
            dm.scaledDensity = newDensity * fontScale
        }
    }

    private fun hookDisplayMetricsMethod(methodName: String) {
        runCatching {
            XposedHelpers.findAndHookMethod(
                Display::class.java,
                methodName,
                DisplayMetrics::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (DisplayHelper.isBypassingMetricsHook()) return
                        val config = configReader.getConfig()
                        if (!needsMetricsHook(config)) return

                        val dm = param.args[0] as? DisplayMetrics ?: return
                        applyToDisplayMetrics(dm, config, useLiveDmAsPhysical = true)
                    }
                }
            )
        }
    }

    private fun hookDisplayPointMethod(methodName: String) {
        runCatching {
            XposedHelpers.findAndHookMethod(
                Display::class.java,
                methodName,
                Point::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (DisplayHelper.isBypassingMetricsHook()) return
                        val config = configReader.getConfig()
                        if (!config.enabled || !config.spoofDisplayMetrics) return

                        val pt = param.args[0] as? Point ?: return
                        val (physW, physH) = resolveOrientationMatchedPhysicalSize(pt.x, pt.y) ?: return
                        val geo = WindowSizeCalculator.calculate(physW, physH, config) ?: return
                        pt.x = geo.targetWidth
                        pt.y = geo.targetHeight
                    }
                }
            )
        }
    }

    private fun hookResourcesDisplayMetrics() {
        runCatching {
            XposedHelpers.findAndHookMethod(
                Resources::class.java,
                "getDisplayMetrics",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (DisplayHelper.isBypassingMetricsHook()) return
                        val config = configReader.getConfig()
                        if (!needsMetricsHook(config)) return

                        val dm = param.result as? DisplayMetrics ?: return
                        applyToDisplayMetrics(dm, config, useLiveDmAsPhysical = false)
                    }
                }
            )
        }
    }

    private fun hookResourcesUpdateConfiguration() {
        runCatching {
            XposedBridge.hookAllMethods(
                Resources::class.java,
                "updateConfiguration",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (DisplayHelper.isBypassingMetricsHook()) return
                        val config = configReader.getConfig()
                        if (!needsMetricsHook(config)) return
                        if (param.args.isEmpty()) return

                        val resConfig = param.args[0] as? Configuration ?: return
                        val dmArg = if (param.args.size >= 2) param.args[1] as? DisplayMetrics else null

                        val hintW = dmArg?.widthPixels ?: when (resConfig.orientation) {
                            Configuration.ORIENTATION_LANDSCAPE -> 2
                            Configuration.ORIENTATION_PORTRAIT -> 1
                            else -> 0
                        }
                        val hintH = dmArg?.heightPixels ?: when (resConfig.orientation) {
                            Configuration.ORIENTATION_LANDSCAPE -> 1
                            Configuration.ORIENTATION_PORTRAIT -> 2
                            else -> 0
                        }
                        val (physW, physH) = resolveOrientationMatchedPhysicalSize(hintW, hintH) ?: return
                        val geo = WindowSizeCalculator.calculate(physW, physH, config) ?: return

                        val origDpi = DisplayHelper.getOriginalDensityDpi(
                            resConfig.densityDpi.takeIf { it > 0 } ?: DisplayMetrics.DENSITY_DEFAULT
                        )
                        val targetDpi = WindowSizeCalculator.computeTargetDpi(origDpi, geo, config)
                        val effectiveDpi = targetDpi ?: origDpi

                        if (targetDpi != null) {
                            resConfig.densityDpi = targetDpi
                        }
                        if (config.spoofDisplayMetrics || targetDpi != null) {
                            val density = effectiveDpi / 160f
                            if (density > 0f) {
                                val wDp = (geo.targetWidth / density).roundToInt().coerceAtLeast(100)
                                val hDp = (geo.targetHeight / density).roundToInt().coerceAtLeast(100)
                                resConfig.screenWidthDp = wDp
                                resConfig.screenHeightDp = hDp
                                resConfig.smallestScreenWidthDp = minOf(wDp, hDp)
                            }
                        }
                        if (dmArg != null) {
                            applyToDisplayMetrics(dmArg, config, useLiveDmAsPhysical = false)
                        }
                    }
                }
            )
        }
    }

    private fun hookWindowVisibleDisplayFrame() {
        runCatching {
            XposedHelpers.findAndHookMethod(
                View::class.java,
                "getWindowVisibleDisplayFrame",
                Rect::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (DisplayHelper.isBypassingMetricsHook()) return
                        val config = configReader.getConfig()
                        if (!config.enabled || !config.spoofDisplayMetrics) return

                        val view = param.thisObject as? View ?: return
                        val rect = param.args[0] as? Rect ?: return
                        if (rect.width() <= 0 || rect.height() <= 0) return

                        // Always compute from true physical screen size, NEVER from already-shrunk rect,
                        // and preserve any smaller height (e.g., when IME soft keyboard is open).
                        val (physW, physH) = DisplayHelper.getRealDisplaySize(view.context)
                        val geo = WindowSizeCalculator.calculate(physW, physH, config) ?: return
                        val clampedW = rect.width().coerceAtMost(geo.targetWidth)
                        val clampedH = rect.height().coerceAtMost(geo.targetHeight)
                        rect.set(0, 0, clampedW, clampedH)
                    }
                }
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun hookCurrentWindowMetrics() {
        runCatching {
            val wmImplClass = XposedHelpers.findClassIfExists("android.view.WindowManagerImpl", classLoader)
                ?: return
            XposedHelpers.findAndHookMethod(
                wmImplClass,
                "getCurrentWindowMetrics",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (DisplayHelper.isBypassingMetricsHook()) return
                        val config = configReader.getConfig()
                        if (!needsMetricsHook(config)) return

                        val orig = param.result as? WindowMetrics ?: return
                        val origBounds = orig.bounds

                        // Query true maximumWindowMetrics bounds instead of origBounds to avoid double-shrinking
                        val maxBounds = DisplayHelper.withBypassMetricsHook {
                            runCatching {
                                (param.thisObject as? WindowManager)?.maximumWindowMetrics?.bounds
                            }.getOrNull()
                        }
                        val (physW, physH) = if (maxBounds != null && maxBounds.width() > 0 && maxBounds.height() > 0) {
                            maxBounds.width() to maxBounds.height()
                        } else {
                            resolveOrientationMatchedPhysicalSize(origBounds.width(), origBounds.height()) ?: return
                        }

                        val geo = WindowSizeCalculator.calculate(physW, physH, config) ?: return

                        val newRect = if (config.spoofDisplayMetrics) {
                            Rect(0, 0, geo.targetWidth, geo.targetHeight)
                        } else {
                            origBounds
                        }

                        val origDpi = DisplayHelper.getOriginalDensityDpi()
                        val targetDpi = WindowSizeCalculator.computeTargetDpi(origDpi, geo, config)

                        val replacement = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            val newDensity = targetDpi?.let { it / 160f } ?: orig.density
                            WindowMetrics(newRect, orig.windowInsets, newDensity)
                        } else {
                            WindowMetrics(newRect, orig.windowInsets)
                        }
                        param.result = replacement
                    }
                }
            )
        }
    }
}
