package com.smolawin.lsposed.hook

import android.graphics.RectF
import android.view.View
import com.smolawin.lsposed.config.ResolvedWindowGeometry
import com.smolawin.lsposed.config.WindowConfig
import com.smolawin.lsposed.config.WindowMode
import java.lang.ref.WeakReference
import java.util.WeakHashMap

class ManagedWindowState(
    decorView: View,
    @Volatile var config: WindowConfig,
    @Volatile var geometry: ResolvedWindowGeometry,
    @Volatile var isDialogWindow: Boolean = false
) {
    val decorViewRef: WeakReference<View> = WeakReference(decorView)
    val touchFilter: TouchBorderFilter = TouchBorderFilter()

    fun computeActiveTouchBounds(out: RectF): Boolean {
        val cfg = config
        val geo = geometry
        val view = decorViewRef.get()

        val left: Float
        val top: Float
        val right: Float
        val bottom: Float

        when (cfg.mode) {
            WindowMode.WINDOW_LAYOUT -> {
                val w = if (view != null && view.width > 0) view.width.toFloat() else geo.targetWidth.toFloat()
                val h = if (view != null && view.height > 0) view.height.toFloat() else geo.targetHeight.toFloat()
                left = 0f
                top = 0f
                right = w
                bottom = h
            }

            WindowMode.DECOR_PADDING -> {
                if (view != null && view.width > 0 && view.height > 0 &&
                    (view.paddingLeft > 0 || view.paddingTop > 0 || view.paddingRight > 0 || view.paddingBottom > 0)
                ) {
                    left = view.paddingLeft.toFloat()
                    top = view.paddingTop.toFloat()
                    right = (view.width - view.paddingRight).toFloat()
                    bottom = (view.height - view.paddingBottom).toFloat()
                } else {
                    left = geo.left.toFloat()
                    top = geo.top.toFloat()
                    right = geo.right.toFloat()
                    bottom = geo.bottom.toFloat()
                }
            }
        }

        val width = right - left
        val height = bottom - top
        if (width <= 0f || height <= 0f) return false

        out.set(left, top, right, bottom)
        return true
    }
}

object ManagedWindowRegistry {
    private val byViewRoot = WeakHashMap<Any, ManagedWindowState>()
    private val paddingLockedDecorViews = WeakHashMap<View, ManagedWindowState>()

    @Volatile
    private var hasPaddingLockedViews: Boolean = false

    @Volatile
    private var registryGeneration: Int = 0

    fun hasAnyPaddingLockedViews(): Boolean = hasPaddingLockedViews

    fun generation(): Int = registryGeneration

    @Synchronized
    fun register(
        viewRootImpl: Any,
        decorView: View,
        config: WindowConfig,
        geometry: ResolvedWindowGeometry,
        isDialogWindow: Boolean = false
    ): ManagedWindowState {
        val existing = byViewRoot[viewRootImpl]
        val state = if (existing != null && existing.decorViewRef.get() === decorView) {
            existing.config = config
            existing.geometry = geometry
            existing.isDialogWindow = isDialogWindow
            existing
        } else {
            ManagedWindowState(decorView, config, geometry, isDialogWindow).also {
                byViewRoot[viewRootImpl] = it
                registryGeneration++
            }
        }

        if (config.mode == WindowMode.DECOR_PADDING) {
            paddingLockedDecorViews[decorView] = state
        } else {
            paddingLockedDecorViews.remove(decorView)
        }
        hasPaddingLockedViews = paddingLockedDecorViews.isNotEmpty()
        return state
    }

    @Synchronized
    fun unregister(viewRootImpl: Any, decorView: View?) {
        val removed = byViewRoot.remove(viewRootImpl)
        if (removed != null) {
            removed.touchFilter.reset()
            registryGeneration++
        }
        if (decorView != null) {
            paddingLockedDecorViews.remove(decorView)
        }
        hasPaddingLockedViews = paddingLockedDecorViews.isNotEmpty()
    }

    @Synchronized
    fun getByViewRoot(viewRootImpl: Any): ManagedWindowState? = byViewRoot[viewRootImpl]

    fun getPaddingLockedState(view: View): ManagedWindowState? {
        if (!hasPaddingLockedViews) return null
        return getPaddingLockedStateLocked(view)
    }

    @Synchronized
    private fun getPaddingLockedStateLocked(view: View): ManagedWindowState? {
        val state = paddingLockedDecorViews[view]
        if (paddingLockedDecorViews.isEmpty()) {
            hasPaddingLockedViews = false
        }
        return state
    }

    @Synchronized
    fun resetTouchFilterForDecorView(decorView: View?) {
        if (decorView == null) return
        for (state in byViewRoot.values) {
            if (state.decorViewRef.get() === decorView) {
                state.touchFilter.reset()
            }
        }
    }
}
