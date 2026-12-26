package com.smolawin.lsposed.hook

import android.graphics.RectF
import android.view.InputEvent
import android.view.MotionEvent
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import java.lang.ref.WeakReference
import java.lang.reflect.Field

/**
 * Intercepts touch events right at [android.view.InputEventReceiver] before they reach
 * ViewRootImpl, DecorView, SurfaceView, UnityPlayer, or NativeActivity AInputQueue.
 *
 * - PassThrough: zero overhead on normal in-bounds touches.
 * - Replace: swaps the MotionEvent in dispatchInputEvent BEFORE mSeqMap.put() so
 *   finishInputEvent() cleanly acknowledges the system sequence number with zero ANR.
 * - Drop: marks the event in a ThreadLocal, lets dispatchInputEvent register its seq in mSeqMap,
 *   then intercepts WindowInputEventReceiver.onInputEvent() to call finishInputEvent(event, true)
 *   and short-circuit delivery completely.
 */
class InputTouchHooks(
    private val classLoader: ClassLoader
) {
    private class ReceiverStateSlot(
        val receiverRef: WeakReference<Any>,
        val state: ManagedWindowState,
        val generation: Int
    )

    private val pendingDropEvent = ThreadLocal<InputEvent?>()
    private val tempBounds = object : ThreadLocal<RectF>() {
        override fun initialValue(): RectF = RectF()
    }

    @Volatile
    private var cachedSlot: ReceiverStateSlot? = null

    @Volatile
    private var outerViewRootField: Field? = null

    @Volatile
    private var outerFieldSearched: Boolean = false

    fun install() {
        val receiverClass = XposedHelpers.findClassIfExists("android.view.InputEventReceiver", classLoader)
            ?: return
        val windowReceiverClass = XposedHelpers.findClassIfExists(
            "android.view.ViewRootImpl\$WindowInputEventReceiver",
            classLoader
        )

        XposedBridge.hookAllMethods(receiverClass, "dispatchInputEvent", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                // Fast-skip KeyEvent and non-MotionEvent inputs before any reflection or lookup.
                val args = param.args
                val eventArgIndex = findMotionEventArgIndex(args)
                if (eventArgIndex < 0) return

                val receiver = param.thisObject ?: return
                val state = resolveManagedState(receiver) ?: return

                if (!state.config.enabled || !state.config.blockBorderTouch) return

                val motionEvent = args[eventArgIndex] as MotionEvent
                val bounds = tempBounds.get() ?: RectF()
                if (!state.computeActiveTouchBounds(bounds)) return

                when (val result = state.touchFilter.filter(motionEvent, bounds)) {
                    TouchBorderFilter.Result.PassThrough -> Unit

                    TouchBorderFilter.Result.Drop -> {
                        pendingDropEvent.set(motionEvent)
                    }

                    is TouchBorderFilter.Result.Replace -> {
                        args[eventArgIndex] = result.newEvent
                        try {
                            motionEvent.recycle()
                        } catch (_: Throwable) {
                            // Ignore if already recycled
                        }
                    }
                }
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                // Safety net: ensure ThreadLocal never leaks across calls even if an exception occurred
                if (pendingDropEvent.get() != null) {
                    pendingDropEvent.remove()
                }
            }
        })

        val onInputEventHook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (param.args.isEmpty()) return
                val event = param.args[0] as? InputEvent ?: return
                val toDrop = pendingDropEvent.get() ?: return
                if (toDrop === event) {
                    pendingDropEvent.remove()
                    try {
                        XposedHelpers.callMethod(param.thisObject, "finishInputEvent", event, true)
                    } catch (_: Throwable) {
                        // Ignore if receiver already disposed
                    }
                    param.setResult(null)
                }
            }
        }

        if (windowReceiverClass != null) {
            XposedBridge.hookAllMethods(windowReceiverClass, "onInputEvent", onInputEventHook)
        } else {
            XposedBridge.hookAllMethods(receiverClass, "onInputEvent", onInputEventHook)
        }
    }

    private fun findMotionEventArgIndex(args: Array<Any?>): Int {
        // Fast path: standard AOSP dispatchInputEvent(int seq, InputEvent event)
        if (args.size >= 2 && args[1] is MotionEvent) return 1
        for (i in args.indices) {
            if (args[i] is MotionEvent) return i
        }
        return -1
    }

    private fun resolveManagedState(receiver: Any): ManagedWindowState? {
        val gen = ManagedWindowRegistry.generation()
        val slot = cachedSlot
        if (slot != null && slot.generation == gen && slot.receiverRef.get() === receiver) {
            return slot.state
        }

        val viewRootImpl = resolveOwningViewRoot(receiver) ?: return null
        // Capture generation BEFORE registry lookup so a concurrent unregister() can never
        // be tagged with the newer generation and leave a stale state cached.
        val genBeforeLookup = ManagedWindowRegistry.generation()
        val state = ManagedWindowRegistry.getByViewRoot(viewRootImpl)
        if (state != null) {
            if (ManagedWindowRegistry.generation() == genBeforeLookup) {
                cachedSlot = ReceiverStateSlot(WeakReference(receiver), state, genBeforeLookup)
            }
            return state
        }
        if (slot != null && (slot.generation != genBeforeLookup || slot.receiverRef.get() === receiver || slot.receiverRef.get() == null)) {
            cachedSlot = null
        }
        return null
    }

    private fun resolveOwningViewRoot(receiver: Any): Any? {
        val cls = receiver.javaClass
        if (cls.name != WINDOW_INPUT_EVENT_RECEIVER_NAME) return null

        val cached = outerViewRootField
        if (cached != null) {
            return runCatching { cached.get(receiver) }.getOrNull()
        }

        if (!outerFieldSearched) {
            outerFieldSearched = true
            val found = findViewRootField(cls)
            outerViewRootField = found
            if (found != null) {
                return runCatching { found.get(receiver) }.getOrNull()
            }
        }
        return null
    }

    private fun findViewRootField(cls: Class<*>): Field? {
        // Fast path: standard javac/kotlinc synthetic outer class reference
        runCatching {
            val f = cls.getDeclaredField("this\$0")
            f.isAccessible = true
            return f
        }
        // Fallback: scan declared fields for android.view.ViewRootImpl
        for (field in cls.declaredFields) {
            if (field.type.name == VIEW_ROOT_IMPL_NAME) {
                field.isAccessible = true
                return field
            }
        }
        return null
    }

    companion object {
        private const val VIEW_ROOT_IMPL_NAME = "android.view.ViewRootImpl"
        private const val WINDOW_INPUT_EVENT_RECEIVER_NAME = "android.view.ViewRootImpl\$WindowInputEventReceiver"
    }
}
