package com.smolawin.lsposed.hook

import android.graphics.RectF
import android.view.InputDevice
import android.view.MotionEvent

/**
 * Zero-GC Android [MotionEvent] border filter built on top of [PointerFilterState].
 *
 * Optimizations & Guarantees:
 * 1. Fast pass-through for clean in-bounds touches with zero heap allocation.
 * 2. Pre-allocated scratch buffers for pointer arrays, [MotionEvent.PointerProperties], and [MotionEvent.PointerCoords].
 * 3. Clamps active pointers that drag out onto the black border to `[boundsLeft, boundsRight - 1] x [boundsTop, boundsBottom - 1]`
 *    so games/joysticks never receive negative/out-of-bounds coordinates on MOVE or UP (preventing stuck joysticks).
 * 4. Preserves exact screen-space `rawX/rawY` offsets via raw-coord shift + [MotionEvent.offsetLocation].
 * 5. Preserves full high-refresh-rate historical batches (`historySize` / `addBatch`).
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
    private var identityIndices = IntArray(INITIAL_POOL_SIZE) { it }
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

        // Fast path: all active pointers started inside, no blocked pointers, no shifted downTime,
        // and every pointer is still inside activeBounds (no clamping needed).
        if (actionMasked == MotionEvent.ACTION_MOVE && state.canFastPassMove(count)) {
            if (areAllPointersInside(event, count, activeBounds)) {
                return Result.PassThrough
            }
            // Active finger slid onto the black border: clamp coordinates to window edge cleanly.
            ensureScratchCapacity(count)
            val clamped = rebuildMotionEvent(
                src = event,
                newAction = event.action,
                downTime = event.downTime,
                keptIndices = identityIndices,
                newCount = count,
                clampBounds = activeBounds
            )
            return if (clamped != null) Result.Replace(clamped) else Result.PassThrough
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
            PointerFilterState.Verdict.PASS_THROUGH -> {
                // If an active pointer slid onto the black border and is moving or lifting (ACTION_UP / ACTION_POINTER_UP),
                // clamp its coordinates to the edge of activeBounds so joysticks/games always accept the UP event.
                if (needsEdgeClamp(count, activeBounds)) {
                    val clamped = rebuildMotionEvent(
                        src = event,
                        newAction = event.action,
                        downTime = event.downTime,
                        keptIndices = identityIndices,
                        newCount = count,
                        clampBounds = activeBounds
                    )
                    if (clamped != null) Result.Replace(clamped) else Result.PassThrough
                } else {
                    Result.PassThrough
                }
            }

            PointerFilterState.Verdict.DROP -> Result.Drop

            PointerFilterState.Verdict.REWRITE -> {
                val rebuilt = rebuildMotionEvent(
                    src = event,
                    newAction = rewriteBuffer.newAction,
                    downTime = rewriteBuffer.downTime,
                    keptIndices = rewriteBuffer.keptIndices,
                    newCount = rewriteBuffer.keptCount,
                    clampBounds = activeBounds
                )
                if (rebuilt != null) Result.Replace(rebuilt) else Result.PassThrough
            }
        }
    }

    private fun areAllPointersInside(event: MotionEvent, count: Int, b: RectF): Boolean {
        val l = b.left
        val t = b.top
        val r = b.right
        val bt = b.bottom
        for (i in 0 until count) {
            val x = event.getX(i)
            val y = event.getY(i)
            if (x < l || x >= r || y < t || y >= bt) return false
        }
        return true
    }

    private fun needsEdgeClamp(count: Int, b: RectF): Boolean {
        val l = b.left
        val t = b.top
        val r = b.right
        val bt = b.bottom
        for (i in 0 until count) {
            val x = xsScratch[i]
            val y = ysScratch[i]
            if (x < l || x >= r || y < t || y >= bt) return true
        }
        return false
    }

    private fun ensureScratchCapacity(count: Int) {
        if (idsScratch.size < count) {
            val next = maxOf(count, idsScratch.size * 2)
            idsScratch = IntArray(next)
            xsScratch = FloatArray(next)
            ysScratch = FloatArray(next)
            identityIndices = IntArray(next) { it }
            propsPool = Array(next) { MotionEvent.PointerProperties() }
            coordsPool = Array(next) { MotionEvent.PointerCoords() }
        }
    }

    private fun rebuildMotionEvent(
        src: MotionEvent,
        newAction: Int,
        downTime: Long,
        keptIndices: IntArray,
        newCount: Int,
        clampBounds: RectF
    ): MotionEvent? {
        if (newCount <= 0) return null
        ensureScratchCapacity(newCount)

        val minX = clampBounds.left
        val maxX = (clampBounds.right - 1f).coerceAtLeast(minX)
        val minY = clampBounds.top
        val maxY = (clampBounds.bottom - 1f).coerceAtLeast(minY)

        val props = propsPool
        val coords = coordsPool
        for (dstIdx in 0 until newCount) {
            src.getPointerProperties(keptIndices[dstIdx], props[dstIdx])
        }

        // Preserve exact screen-space rawX/rawY offset:
        // MotionEvent stores raw screen coords internally and applies mTransform translation to produce getX/getY.
        val rawDx = src.rawX - src.x
        val rawDy = src.rawY - src.y
        val preserveRaw = rawDx != 0f || rawDy != 0f

        val historySize = src.historySize
        val result: MotionEvent = if (historySize > 0 && (newAction and MotionEvent.ACTION_MASK) == MotionEvent.ACTION_MOVE) {
            for (dstIdx in 0 until newCount) {
                val c = coords[dstIdx]
                src.getHistoricalPointerCoords(keptIndices[dstIdx], 0, c)
                c.x = c.x.coerceIn(minX, maxX)
                c.y = c.y.coerceIn(minY, maxY)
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
                    c.x = c.x.coerceIn(minX, maxX)
                    c.y = c.y.coerceIn(minY, maxY)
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
                c.x = c.x.coerceIn(minX, maxX)
                c.y = c.y.coerceIn(minY, maxY)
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
                c.x = c.x.coerceIn(minX, maxX)
                c.y = c.y.coerceIn(minY, maxY)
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
