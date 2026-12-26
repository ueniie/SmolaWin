package com.smolawin.lsposed.hook

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Insets
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import com.smolawin.lsposed.config.ConfigStore
import com.smolawin.lsposed.config.ResolvedWindowGeometry
import com.smolawin.lsposed.config.WindowConfig
import com.smolawin.lsposed.config.WindowMode
import com.smolawin.lsposed.config.WindowSizeCalculator
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers

class WindowResizeHooks(
    private val classLoader: ClassLoader,
    private val configReader: ConfigStore.HookConfigReader
) {
    private val internalPaddingUpdate = object : ThreadLocal<Boolean>() {
        override fun initialValue(): Boolean = false
    }

    private val internalWindowAttrUpdate = object : ThreadLocal<Boolean>() {
        override fun initialValue(): Boolean = false
    }

    fun install() {
        hookViewRootImpl()
        hookWindowOverrides()
        hookActivityLifecycle()
        hookDecorPaddingGuard()
    }

    private fun hookViewRootImpl() {
        val viewRootClass = XposedHelpers.findClassIfExists("android.view.ViewRootImpl", classLoader)
            ?: return

        // Hook all overloads of ViewRootImpl#setView(View, WindowManager.LayoutParams, ...)
        XposedBridge.hookAllMethods(viewRootClass, "setView", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (param.args.size < 2) return
                val view = param.args[0] as? View ?: return
                val attrs = param.args[1] as? WindowManager.LayoutParams ?: return

                val config = configReader.getConfig()
                val targetKind = classifyWindow(attrs, config, isAlreadyManaged = false)
                if (targetKind == WindowKind.UNMANAGED) return

                if (!config.enabled || shouldPauseForActivity(view, config)) {
                    ManagedWindowRegistry.unregister(param.thisObject, view)
                    return
                }

                val (physW, physH) = DisplayHelper.getRealDisplaySize(view.context)
                val geometry = WindowSizeCalculator.calculate(physW, physH, config) ?: return

                applyLayoutParams(attrs, config, geometry)
                applyDecorViewStyle(view, config, geometry)
                ManagedWindowRegistry.register(
                    viewRootImpl = param.thisObject,
                    decorView = view,
                    config = config,
                    geometry = geometry,
                    isDialogWindow = (targetKind == WindowKind.FULLSCREEN_DIALOG)
                )
                HookLogger.d(config) {
                    "setView[${targetKind.name}] phys=${physW}x${physH} -> ${geometry.targetWidth}x${geometry.targetHeight} " +
                        "offset=(${geometry.offsetX},${geometry.offsetY}) mode=${config.mode}"
                }
            }
        })

        // Hook all overloads of ViewRootImpl#setLayoutParams(WindowManager.LayoutParams, boolean)
        XposedBridge.hookAllMethods(viewRootClass, "setLayoutParams", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (param.args.isEmpty()) return
                val attrs = param.args[0] as? WindowManager.LayoutParams ?: return

                val existingState = ManagedWindowRegistry.getByViewRoot(param.thisObject)
                val config = configReader.getConfig()
                val targetKind = classifyWindow(attrs, config, isAlreadyManaged = existingState != null)
                if (targetKind == WindowKind.UNMANAGED) return

                val view = runCatching {
                    XposedHelpers.getObjectField(param.thisObject, "mView") as? View
                }.getOrNull() ?: return

                if (!config.enabled || shouldPauseForActivity(view, config)) {
                    ManagedWindowRegistry.unregister(param.thisObject, view)
                    return
                }

                val (physW, physH) = DisplayHelper.getRealDisplaySize(view.context)
                val geometry = WindowSizeCalculator.calculate(physW, physH, config) ?: return

                applyLayoutParams(attrs, config, geometry)
                applyDecorViewStyle(view, config, geometry)
                HookLogger.d(config) {
                    "setLayoutParams[${targetKind.name}] phys=${physW}x${physH} -> ${geometry.targetWidth}x${geometry.targetHeight} " +
                        "offset=(${geometry.offsetX},${geometry.offsetY}) mode=${config.mode}"
                }
                ManagedWindowRegistry.register(
                    viewRootImpl = param.thisObject,
                    decorView = view,
                    config = config,
                    geometry = geometry,
                    isDialogWindow = (targetKind == WindowKind.FULLSCREEN_DIALOG)
                )
            }
        })
    }

    /**
     * Prevents apps and game engines (e.g., Unity) from resetting a managed Activity window
     * back to MATCH_PARENT or enabling FLAG_NOT_TOUCH_MODAL after creation, eliminating flicker.
     */
    private fun hookWindowOverrides() {
        runCatching {
            XposedHelpers.findAndHookMethod(
                Window::class.java,
                "setLayout",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (internalWindowAttrUpdate.get() == true) return
                        val window = param.thisObject as? Window ?: return
                        val attrs = window.attributes ?: return
                        val config = configReader.getConfig()
                        if (!config.enabled) return
                        if (attrs.type != WindowManager.LayoutParams.TYPE_BASE_APPLICATION) return

                        val activity = DisplayHelper.findActivity(window.context)
                        if (activity != null && isMultiWindowPaused(activity, config)) return

                        val (physW, physH) = DisplayHelper.getRealDisplaySize(window.context)
                        val geo = WindowSizeCalculator.calculate(physW, physH, config) ?: return
                        when (config.mode) {
                            WindowMode.WINDOW_LAYOUT -> {
                                param.args[0] = geo.targetWidth
                                param.args[1] = geo.targetHeight
                            }
                            WindowMode.DECOR_PADDING -> {
                                param.args[0] = WindowManager.LayoutParams.MATCH_PARENT
                                param.args[1] = WindowManager.LayoutParams.MATCH_PARENT
                            }
                        }
                    }
                }
            )
        }

        runCatching {
            XposedHelpers.findAndHookMethod(
                Window::class.java,
                "setAttributes",
                WindowManager.LayoutParams::class.java,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (internalWindowAttrUpdate.get() == true) return
                        val window = param.thisObject as? Window ?: return
                        val attrs = param.args[0] as? WindowManager.LayoutParams ?: return
                        val config = configReader.getConfig()
                        if (!config.enabled) return
                        if (attrs.type != WindowManager.LayoutParams.TYPE_BASE_APPLICATION) return

                        val activity = DisplayHelper.findActivity(window.context)
                        if (activity != null && isMultiWindowPaused(activity, config)) return

                        val (physW, physH) = DisplayHelper.getRealDisplaySize(window.context)
                        val geo = WindowSizeCalculator.calculate(physW, physH, config) ?: return
                        applyLayoutParams(attrs, config, geo)
                    }
                }
            )
        }

        runCatching {
            XposedHelpers.findAndHookMethod(
                Window::class.java,
                "setFlags",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (internalWindowAttrUpdate.get() == true) return
                        val window = param.thisObject as? Window ?: return
                        val attrs = window.attributes ?: return
                        if (attrs.type != WindowManager.LayoutParams.TYPE_BASE_APPLICATION) return
                        val config = configReader.getConfig()
                        if (!config.enabled) return

                        val flags = param.args[0] as? Int ?: return
                        val mask = param.args[1] as? Int ?: return
                        val forbidden = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                            WindowManager.LayoutParams.FLAG_SCALED
                        if ((mask and forbidden) != 0 && (flags and forbidden) != 0) {
                            param.args[0] = flags and forbidden.inv()
                        }
                    }
                }
            )
        }
    }

    private fun hookActivityLifecycle() {
        XposedHelpers.findAndHookMethod(
            Activity::class.java,
            "onResume",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    // Force fresh XSharedPreferences check on Activity resume so changes apply immediately
                    val config = configReader.forceRefresh()
                    refreshActivityWindow(activity, config)
                }
            }
        )

        XposedHelpers.findAndHookMethod(
            Activity::class.java,
            "onPause",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    ManagedWindowRegistry.resetTouchFilterForDecorView(activity.window?.decorView)
                }
            }
        )

        XposedHelpers.findAndHookMethod(
            Activity::class.java,
            "onWindowFocusChanged",
            Boolean::class.javaPrimitiveType,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    val hasFocus = param.args[0] as? Boolean ?: false
                    if (!hasFocus) return
                    refreshActivityWindow(activity, configReader.getConfig())
                }
            }
        )

        XposedHelpers.findAndHookMethod(
            Activity::class.java,
            "onConfigurationChanged",
            Configuration::class.java,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    activity.window?.decorView?.post {
                        refreshActivityWindow(activity, configReader.getConfig())
                    }
                }
            }
        )

        // React cleanly when user enters/exits split-screen or freeform multi-window
        runCatching {
            XposedBridge.hookAllMethods(
                Activity::class.java,
                "onMultiWindowModeChanged",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val activity = param.thisObject as? Activity ?: return
                        activity.window?.decorView?.post {
                            refreshActivityWindow(activity, configReader.getConfig())
                        }
                    }
                }
            )
        }
    }

    private fun hookDecorPaddingGuard() {
        val paddingGuard = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!ManagedWindowRegistry.hasAnyPaddingLockedViews()) return
                if (internalPaddingUpdate.get() == true) return
                val view = param.thisObject as? View ?: return
                val state = ManagedWindowRegistry.getPaddingLockedState(view) ?: return
                if (!state.config.enabled || state.config.mode != WindowMode.DECOR_PADDING) return

                val geo = state.geometry
                param.args[0] = geo.padLeft
                param.args[1] = geo.padTop
                param.args[2] = geo.padRight
                param.args[3] = geo.padBottom
            }
        }

        XposedHelpers.findAndHookMethod(
            View::class.java,
            "setPadding",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            paddingGuard
        )

        // Many modern layout/inset paths call setPaddingRelative(start, top, end, bottom).
        // On RTL layouts, start maps to right and end maps to left.
        XposedHelpers.findAndHookMethod(
            View::class.java,
            "setPaddingRelative",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!ManagedWindowRegistry.hasAnyPaddingLockedViews()) return
                    if (internalPaddingUpdate.get() == true) return
                    val view = param.thisObject as? View ?: return
                    val state = ManagedWindowRegistry.getPaddingLockedState(view) ?: return
                    if (!state.config.enabled || state.config.mode != WindowMode.DECOR_PADDING) return

                    val geo = state.geometry
                    val isRtl = view.layoutDirection == View.LAYOUT_DIRECTION_RTL
                    param.args[0] = if (isRtl) geo.padRight else geo.padLeft
                    param.args[1] = geo.padTop
                    param.args[2] = if (isRtl) geo.padLeft else geo.padRight
                    param.args[3] = geo.padBottom
                }
            }
        )
    }

    private fun refreshActivityWindow(activity: Activity, config: WindowConfig) {
        if (activity.isFinishing || activity.isDestroyed) return
        val window = activity.window ?: return
        val decorView = window.decorView

        val viewRootImpl = runCatching {
            XposedHelpers.callMethod(decorView, "getViewRootImpl")
        }.getOrNull()

        if (!config.enabled || isMultiWindowPaused(activity, config)) {
            val wasManaged = viewRootImpl != null && ManagedWindowRegistry.getByViewRoot(viewRootImpl) != null
            if (viewRootImpl != null) {
                ManagedWindowRegistry.unregister(viewRootImpl, decorView)
            }
            if (wasManaged || isMultiWindowPaused(activity, config)) {
                restoreNormalWindow(window, decorView)
            }
            return
        }

        // Prevent Dialog-styled Activities from closing on accidental black-border touches
        runCatching { activity.setFinishOnTouchOutside(false) }

        val (physW, physH) = DisplayHelper.getRealDisplaySize(activity)
        val geometry = WindowSizeCalculator.calculate(physW, physH, config) ?: return

        applyImmersiveAndBarColors(window, config)

        val currentAttrs = window.attributes ?: return
        if (currentAttrs.type != WindowManager.LayoutParams.TYPE_BASE_APPLICATION) return

        val updated = WindowManager.LayoutParams().apply { copyFrom(currentAttrs) }
        applyLayoutParams(updated, config, geometry)
        if (needsLayoutUpdate(currentAttrs, updated)) {
            val prev = internalWindowAttrUpdate.get() == true
            internalWindowAttrUpdate.set(true)
            try {
                window.attributes = updated
            } finally {
                internalWindowAttrUpdate.set(prev)
            }
        }

        applyDecorViewStyle(decorView, config, geometry)

        if (viewRootImpl != null) {
            ManagedWindowRegistry.register(viewRootImpl, decorView, config, geometry, isDialogWindow = false)
        }
    }

    private fun restoreNormalWindow(window: Window, decorView: View) {
        val currentAttrs = window.attributes ?: return
        if (currentAttrs.type != WindowManager.LayoutParams.TYPE_BASE_APPLICATION) return
        val updated = WindowManager.LayoutParams().apply {
            copyFrom(currentAttrs)
            width = WindowManager.LayoutParams.MATCH_PARENT
            height = WindowManager.LayoutParams.MATCH_PARENT
            x = 0
            y = 0
            flags = flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND.inv()
            dimAmount = 0f
        }
        val prev = internalWindowAttrUpdate.get() == true
        internalWindowAttrUpdate.set(true)
        try {
            window.attributes = updated
        } finally {
            internalWindowAttrUpdate.set(prev)
        }
        setPaddingInternal(decorView, 0, 0, 0, 0)
        decorView.setOnApplyWindowInsetsListener(null)
        decorView.requestApplyInsets()
    }

    private enum class WindowKind {
        UNMANAGED,
        MAIN_ACTIVITY,
        FULLSCREEN_DIALOG
    }

    private fun classifyWindow(
        attrs: WindowManager.LayoutParams,
        config: WindowConfig,
        isAlreadyManaged: Boolean
    ): WindowKind {
        return when (attrs.type) {
            WindowManager.LayoutParams.TYPE_BASE_APPLICATION -> WindowKind.MAIN_ACTIVITY
            WindowManager.LayoutParams.TYPE_APPLICATION -> {
                if (!config.constrainFullscreenDialogs) {
                    WindowKind.UNMANAGED
                } else if (isAlreadyManaged ||
                    (attrs.width == WindowManager.LayoutParams.MATCH_PARENT &&
                        attrs.height == WindowManager.LayoutParams.MATCH_PARENT)
                ) {
                    WindowKind.FULLSCREEN_DIALOG
                } else {
                    WindowKind.UNMANAGED
                }
            }
            else -> WindowKind.UNMANAGED
        }
    }

    private fun shouldPauseForActivity(view: View, config: WindowConfig): Boolean {
        val activity = DisplayHelper.findActivity(view.context) ?: return false
        return isMultiWindowPaused(activity, config)
    }

    private fun isMultiWindowPaused(activity: Activity, config: WindowConfig): Boolean {
        if (!config.pauseInMultiWindow) return false
        return runCatching { activity.isInMultiWindowMode }.getOrDefault(false)
    }

    private fun needsLayoutUpdate(a: WindowManager.LayoutParams, b: WindowManager.LayoutParams): Boolean {
        return a.width != b.width ||
            a.height != b.height ||
            a.x != b.x ||
            a.y != b.y ||
            a.gravity != b.gravity ||
            a.flags != b.flags ||
            a.dimAmount != b.dimAmount
    }

    @Suppress("DEPRECATION")
    private fun applyLayoutParams(
        attrs: WindowManager.LayoutParams,
        config: WindowConfig,
        geometry: ResolvedWindowGeometry
    ) {
        // Keep window modal so black-border touches never leak to Launcher / underlying apps.
        // Also clear FLAG_SCALED so games changing internal render resolution cannot collapse the window frame.
        attrs.flags = attrs.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL.inv()
        attrs.flags = attrs.flags and WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH.inv()
        attrs.flags = attrs.flags and WindowManager.LayoutParams.FLAG_SCALED.inv()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            attrs.layoutInDisplayCutoutMode =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
        }

        if (config.immersiveMode) {
            attrs.flags = attrs.flags or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val immersiveTypes = WindowInsets.Type.statusBars() or
                    WindowInsets.Type.navigationBars() or
                    WindowInsets.Type.displayCutout()
                attrs.fitInsetsTypes = attrs.fitInsetsTypes and immersiveTypes.inv()
            }
        } else {
            attrs.flags = attrs.flags and WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN.inv()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                attrs.fitInsetsTypes = attrs.fitInsetsTypes or
                    WindowInsets.Type.statusBars() or
                    WindowInsets.Type.navigationBars()
            }
        }

        when (config.mode) {
            WindowMode.WINDOW_LAYOUT -> {
                attrs.width = geometry.targetWidth
                attrs.height = geometry.targetHeight
                attrs.gravity = Gravity.CENTER
                attrs.x = geometry.offsetX
                attrs.y = geometry.offsetY
                attrs.flags = attrs.flags or WindowManager.LayoutParams.FLAG_DIM_BEHIND
                attrs.dimAmount = 1.0f
            }

            WindowMode.DECOR_PADDING -> {
                attrs.width = WindowManager.LayoutParams.MATCH_PARENT
                attrs.height = WindowManager.LayoutParams.MATCH_PARENT
                attrs.gravity = Gravity.CENTER
                attrs.x = 0
                attrs.y = 0
                attrs.flags = attrs.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND.inv()
                attrs.dimAmount = 0f
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun applyDecorViewStyle(
        decorView: View,
        config: WindowConfig,
        geometry: ResolvedWindowGeometry
    ) {
        when (config.mode) {
            WindowMode.WINDOW_LAYOUT -> {
                // Clean up padding/listener if switching live from DECOR_PADDING -> WINDOW_LAYOUT
                if (ManagedWindowRegistry.getPaddingLockedState(decorView) != null) {
                    setPaddingInternal(decorView, 0, 0, 0, 0)
                    decorView.setOnApplyWindowInsetsListener(null)
                }
                // Eliminate ROM-injected drop shadows and rounded corner clipping on smaller windows
                if (decorView.elevation != 0f) {
                    decorView.elevation = 0f
                }
                if (decorView.clipToOutline) {
                    decorView.clipToOutline = false
                }
                if (decorView.outlineProvider != null) {
                    decorView.outlineProvider = null
                }
            }

            WindowMode.DECOR_PADDING -> {
                decorView.setBackgroundColor(Color.BLACK)
                setPaddingInternal(decorView, geometry.padLeft, geometry.padTop, geometry.padRight, geometry.padBottom)
                decorView.setOnApplyWindowInsetsListener { v, insets ->
                    val state = ManagedWindowRegistry.getPaddingLockedState(v)
                    val g = state?.geometry ?: geometry
                    setPaddingInternal(v, g.padLeft, g.padTop, g.padRight, g.padBottom)
                    buildForwardImeInsets(insets, g.padBottom)
                }
            }
        }
    }

    /**
     * In DECOR_PADDING mode, consumes status/navigation/cutout insets (already covered by black borders)
     * while preserving any remaining soft-keyboard (IME) inset that exceeds the bottom black border
     * so adjustResize continues working seamlessly when typing.
     */
    @Suppress("DEPRECATION")
    private fun buildForwardImeInsets(insets: WindowInsets, padBottom: Int): WindowInsets {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val imeInsets = insets.getInsets(WindowInsets.Type.ime())
            val remainingImeBottom = (imeInsets.bottom - padBottom).coerceAtLeast(0)
            if (remainingImeBottom <= 0) {
                return WindowInsets.CONSUMED
            }
            return WindowInsets.Builder(insets)
                .setInsets(WindowInsets.Type.statusBars(), Insets.NONE)
                .setInsets(WindowInsets.Type.navigationBars(), Insets.NONE)
                .setInsets(WindowInsets.Type.displayCutout(), Insets.NONE)
                .setInsets(WindowInsets.Type.systemGestures(), Insets.NONE)
                .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, remainingImeBottom))
                .build()
        }
        val remainingBottom = (insets.systemWindowInsetBottom - padBottom).coerceAtLeast(0)
        return if (remainingBottom > 0) {
            insets.replaceSystemWindowInsets(0, 0, 0, remainingBottom)
        } else {
            insets.consumeSystemWindowInsets()
        }
    }

    private fun setPaddingInternal(view: View, left: Int, top: Int, right: Int, bottom: Int) {
        if (view.paddingLeft == left &&
            view.paddingTop == top &&
            view.paddingRight == right &&
            view.paddingBottom == bottom
        ) {
            return
        }
        val prev = internalPaddingUpdate.get() == true
        internalPaddingUpdate.set(true)
        try {
            view.setPadding(left, top, right, bottom)
        } finally {
            internalPaddingUpdate.set(prev)
        }
    }

    @Suppress("DEPRECATION")
    private fun applyImmersiveAndBarColors(window: Window, config: WindowConfig) {
        try {
            window.statusBarColor = Color.BLACK
            window.navigationBarColor = Color.BLACK
            if (!config.immersiveMode) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    window.insetsController?.show(
                        WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars()
                    )
                }
                return
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.setDecorFitsSystemWindows(false)
                window.insetsController?.let { controller ->
                    controller.systemBarsBehavior =
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                }
            } else {
                val flags = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_FULLSCREEN
                window.decorView.systemUiVisibility = flags
            }
        } catch (_: Throwable) {
            // Safe ignore if window isn't ready yet
        }
    }
}
