package com.smolawin.lsposed.hook

import android.graphics.RectF
import android.view.InputDevice
import android.view.MotionEvent

/**
 * Zero-GC Android [MotionEvent] border filter built on top of [PointerFilterState].
 *
 * Optimizations:
 * 1. Ultra-fast bypass for clean in-bounds ACTION_MOVE streams without even querying JNI coordinates.
 * 2. Pre-allocated scratch buffers for pointer arrays, [MotionEvent.PointerProperties], and [MotionEvent.PointerCoords].
 * 3. Preserves exact screen-space `rawX/rawY` offsets via raw-coord shift + [MotionEvent.offsetLocation].
 * 4. Preserves full high-refresh-rate historical batches (`historySize` / `addBatch`).
 */
class TouchBorderFilter {

    sealed class Result {
        data object PassThrough : Result()
        data object Drop : Result()
        class Replace(val newEvent: MotionEvent) : Result()
    }

    private val state = PointerFilterState()
    private val rewriteBuffer = PointerFilterState.RewriteBuffer()

    // Reusable per-window scratch buffers (InputEventReceiver always runs on the window's Looper thread).
    private var idsScratch = IntArray(INITIAL_POOL_SIZE)
    private var xsScratch = FloatArray(INITIAL_POOL_SIZE)
    private var ysScratch = FloatArray(INITIAL_POOL_SIZE)
    private var propsPool = Array(INITIAL_POOL_SIZE) { MotionEvent.PointerProperties() }
    private var coordsPool = Array(INITIAL_POOL_SIZE) { MotionEvent.PointerCoords() }

    fun reset() {
        state.reset()
    }

    fun filter(event: MotionEvent, activeBounds: RectF): Result {
        // Never interfere with gamepads, joysticks, or non-pointer sources.
        if ((event.source and InputDevice.SOURCE_CLASS_POINTER) == 0) {
            return Result.PassThrough
        }

        // Fail open if bounds are invalid.
        if (activeBounds.width() <= 0f || activeBounds.height() <= 0f) {
            return Result.PassThrough
        }

        val count = event.pointerCount
        if (count <= 0) return Result.PassThrough

        val actionMasked = event.actionMasked

        // Fast path: all touches started inside, no blocked pointers, no shifted downTime.
        if (actionMasked == MotionEvent.ACTION_MOVE && state.canFastPassMove(count)) {
            return Result.PassThrough
        }

        ensureScratchCapacity(count)
        for (i in 0 until count) {
            idsScratch[i] = event.getPointerId(i)
            xsScratch[i] = event.getX(i)
            ysScratch[i] = event.getY(i)
        }

        return when (
            state.process(
                actionMasked = actionMasked,
                actionIndex = event.actionIndex,
                pointerCount = count,
                pointerIds = idsScratch,
                pointerXs = xsScratch,
                pointerYs = ysScratch,
                eventTime = event.eventTime,
                originalDownTime = event.downTime,
                eventFlags = event.flags,
                boundsLeft = activeBounds.left,
                boundsTop = activeBounds.top,
                boundsRight = activeBounds.right,
                boundsBottom = activeBounds.bottom,
                outRewrite = rewriteBuffer
            )
        ) {
            PointerFilterState.Verdict.PASS_THROUGH -> Result.PassThrough
            PointerFilterState.Verdict.DROP -> Result.Drop
            PointerFilterState.Verdict.REWRITE -> {
                val rebuilt = rebuildMotionEvent(
                    src = event,
                    newAction = rewriteBuffer.newAction,
                    downTime = rewriteBuffer.downTime,
                    keptIndices = rewriteBuffer.keptIndices,
                    newCount = rewriteBuffer.keptCount
                )
                if (rebuilt != null) Result.Replace(rebuilt) else Result.PassThrough
            }
        }
    }

    private fun ensureScratchCapacity(count: Int) {
        if (idsScratch.size < count) {
            val next = maxOf(count, idsScratch.size * 2)
            idsScratch = IntArray(next)
            xsScratch = FloatArray(next)
            ysScratch = FloatArray(next)
            propsPool = Array(next) { MotionEvent.PointerProperties() }
            coordsPool = Array(next) { MotionEvent.PointerCoords() }
        }
    }

    private fun rebuildMotionEvent(
        src: MotionEvent,
        newAction: Int,
        downTime: Long,
        keptIndices: IntArray,
        newCount: Int
    ): MotionEvent? {
        if (newCount <= 0) return null
        ensureScratchCapacity(newCount)

        val props = propsPool
        val coords = coordsPool
        for (dstIdx in 0 until newCount) {
            src.getPointerProperties(keptIndices[dstIdx], props[dstIdx])
        }

        // Preserve exact screen-space rawX/rawY offset:
        // MotionEvent stores raw screen coords internally and applies mXOffset/mYOffset to produce getX/getY.
        val rawDx = src.rawX - src.x
        val rawDy = src.rawY - src.y
        val preserveRaw = rawDx != 0f || rawDy != 0f

        val historySize = src.historySize
        val result: MotionEvent = if (historySize > 0 && (newAction and MotionEvent.ACTION_MASK) == MotionEvent.ACTION_MOVE) {
            for (dstIdx in 0 until newCount) {
                val c = coords[dstIdx]
                src.getHistoricalPointerCoords(keptIndices[dstIdx], 0, c)
                if (preserveRaw) {
                    c.x += rawDx
                    c.y += rawDy
                }
            }
            val ev = MotionEvent.obtain(
                downTime,
                src.getHistoricalEventTime(0),
                newAction,
                newCount,
                props,
                coords,
                src.metaState,
                src.buttonState,
                src.xPrecision,
                src.yPrecision,
                src.deviceId,
                src.edgeFlags,
                src.source,
                src.flags
            )
            for (h in 1 until historySize) {
                for (dstIdx in 0 until newCount) {
                    val c = coords[dstIdx]
                    src.getHistoricalPointerCoords(keptIndices[dstIdx], h, c)
                    if (preserveRaw) {
                        c.x += rawDx
                        c.y += rawDy
                    }
                }
                ev.addBatch(src.getHistoricalEventTime(h), coords, src.metaState)
            }
            for (dstIdx in 0 until newCount) {
                val c = coords[dstIdx]
                src.getPointerCoords(keptIndices[dstIdx], c)
                if (preserveRaw) {
                    c.x += rawDx
                    c.y += rawDy
                }
            }
            ev.addBatch(src.eventTime, coords, src.metaState)
            ev
        } else {
            for (dstIdx in 0 until newCount) {
                val c = coords[dstIdx]
                src.getPointerCoords(keptIndices[dstIdx], c)
                if (preserveRaw) {
                    c.x += rawDx
                    c.y += rawDy
                }
            }
            MotionEvent.obtain(
                downTime,
                src.eventTime,
                newAction,
                newCount,
                props,
                coords,
                src.metaState,
                src.buttonState,
                src.xPrecision,
                src.yPrecision,
                src.deviceId,
                src.edgeFlags,
                src.source,
                src.flags
            )
        }

        if (preserveRaw) {
            result.offsetLocation(-rawDx, -rawDy)
        }
        return result
    }

    companion object {
        private const val INITIAL_POOL_SIZE = 32
    }
}
