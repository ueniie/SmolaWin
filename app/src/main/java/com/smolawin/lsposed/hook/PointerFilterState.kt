package com.smolawin.lsposed.hook

/**
 * Zero-allocation, bitmask-backed multi-touch border filter state machine.
 *
 * Uses O(1) 32-bit bitmasks for pointer IDs 0..31 (with lazy fallback sets for out-of-range IDs),
 * reusable [RewriteBuffer] output, and a zero-work fast path for normal in-bounds [ACTION_MOVE] streams.
 */
class PointerFilterState {

    enum class Verdict {
        PASS_THROUGH,
        DROP,
        REWRITE
    }

    class RewriteBuffer {
        var newAction: Int = 0
        var downTime: Long = 0L
        var keptCount: Int = 0
        var keptIndices: IntArray = IntArray(32)

        fun ensureCapacity(minSize: Int) {
            if (keptIndices.size < minSize) {
                keptIndices = IntArray(minSize)
            }
        }
    }

    private var activeMask: Int = 0
    private var blockedMask: Int = 0
    private var overflowActive: MutableSet<Int>? = null
    private var overflowBlocked: MutableSet<Int>? = null

    private var syntheticDownTime: Long = 0L
    private var hasSyntheticDownTime: Boolean = false

    val activeCount: Int
        get() = Integer.bitCount(activeMask) + (overflowActive?.size ?: 0)

    val blockedCount: Int
        get() = Integer.bitCount(blockedMask) + (overflowBlocked?.size ?: 0)

    fun canFastPassMove(pointerCount: Int): Boolean {
        return blockedMask == 0 &&
            overflowBlocked.isNullOrEmpty() &&
            !hasSyntheticDownTime &&
            pointerCount > 0 &&
            pointerCount == activeCount
    }

    fun reset() {
        activeMask = 0
        blockedMask = 0
        overflowActive?.clear()
        overflowBlocked?.clear()
        syntheticDownTime = 0L
        hasSyntheticDownTime = false
    }

    fun process(
        actionMasked: Int,
        actionIndex: Int,
        pointerCount: Int,
        pointerIds: IntArray,
        pointerXs: FloatArray,
        pointerYs: FloatArray,
        eventTime: Long,
        originalDownTime: Long,
        eventFlags: Int,
        boundsLeft: Float,
        boundsTop: Float,
        boundsRight: Float,
        boundsBottom: Float,
        outRewrite: RewriteBuffer
    ): Verdict {
        if (pointerCount <= 0) return Verdict.PASS_THROUGH

        fun isInside(x: Float, y: Float): Boolean {
            return x >= boundsLeft && x < boundsRight && y >= boundsTop && y < boundsBottom
        }

        return when (actionMasked) {
            ACTION_DOWN -> {
                // Brand new gesture stream: reset for self-healing guarantee.
                reset()
                val pid = pointerIds[0]
                if (isInside(pointerXs[0], pointerYs[0])) {
                    addActive(pid)
                    syntheticDownTime = originalDownTime
                    Verdict.PASS_THROUGH
                } else {
                    addBlocked(pid)
                    Verdict.DROP
                }
            }

            ACTION_POINTER_DOWN -> {
                if (actionIndex < 0 || actionIndex >= pointerCount) return Verdict.PASS_THROUGH
                val pid = pointerIds[actionIndex]
                if (!isInside(pointerXs[actionIndex], pointerYs[actionIndex])) {
                    addBlocked(pid)
                    Verdict.DROP
                } else {
                    val wasEmpty = isActiveEmpty()
                    addActive(pid)

                    val keptCount = collectKeptIndices(pointerCount, pointerIds, pointerXs, pointerYs, ::isInside, outRewrite)
                    if (wasEmpty) {
                        syntheticDownTime = eventTime
                        hasSyntheticDownTime = true
                        outRewrite.newAction = ACTION_DOWN
                        outRewrite.downTime = syntheticDownTime
                        outRewrite.keptCount = keptCount
                        Verdict.REWRITE
                    } else if (keptCount == pointerCount && !hasSyntheticDownTime) {
                        Verdict.PASS_THROUGH
                    } else {
                        val newIndex = indexOfInBuffer(outRewrite.keptIndices, keptCount, actionIndex).coerceAtLeast(0)
                        outRewrite.newAction = ACTION_POINTER_DOWN or (newIndex shl ACTION_POINTER_INDEX_SHIFT)
                        outRewrite.downTime = if (hasSyntheticDownTime) syntheticDownTime else originalDownTime
                        outRewrite.keptCount = keptCount
                        Verdict.REWRITE
                    }
                }
            }

            ACTION_MOVE -> {
                val keptCount = collectKeptIndices(pointerCount, pointerIds, pointerXs, pointerYs, ::isInside, outRewrite)
                if (keptCount == 0) {
                    Verdict.DROP
                } else if (keptCount == pointerCount && !hasSyntheticDownTime) {
                    Verdict.PASS_THROUGH
                } else {
                    outRewrite.newAction = ACTION_MOVE
                    outRewrite.downTime = if (hasSyntheticDownTime) syntheticDownTime else originalDownTime
                    outRewrite.keptCount = keptCount
                    Verdict.REWRITE
                }
            }

            ACTION_POINTER_UP -> {
                if (actionIndex < 0 || actionIndex >= pointerCount) return Verdict.PASS_THROUGH
                val pid = pointerIds[actionIndex]

                if (removeBlocked(pid)) {
                    // Blocked border finger lifted; app never saw it.
                    return Verdict.DROP
                }

                // Never drop UP for a non-blocked pointer (e.g., mid-gesture attach or state reset):
                // treat it as active so joysticks/buttons always receive release events.
                if (!containsActive(pid)) {
                    addActive(pid)
                }

                // Collect active pointers BEFORE removing the lifting pointer (UP event must include it).
                val keptCount = collectKeptIndices(pointerCount, pointerIds, pointerXs, pointerYs, ::isInside, outRewrite)
                removeActive(pid)

                val dt = if (hasSyntheticDownTime) syntheticDownTime else originalDownTime
                if (isActiveEmpty()) {
                    hasSyntheticDownTime = false
                    // Android 13+: if the system canceled this last active pointer, emit ACTION_CANCEL instead of ACTION_UP.
                    val isCanceled = (eventFlags and FLAG_CANCELED) != 0
                    outRewrite.newAction = if (isCanceled) ACTION_CANCEL else ACTION_UP
                    outRewrite.downTime = dt
                    outRewrite.keptCount = keptCount
                    Verdict.REWRITE
                } else if (keptCount == pointerCount && !hasSyntheticDownTime) {
                    Verdict.PASS_THROUGH
                } else {
                    val newIndex = indexOfInBuffer(outRewrite.keptIndices, keptCount, actionIndex).coerceAtLeast(0)
                    outRewrite.newAction = ACTION_POINTER_UP or (newIndex shl ACTION_POINTER_INDEX_SHIFT)
                    outRewrite.downTime = dt
                    outRewrite.keptCount = keptCount
                    Verdict.REWRITE
                }
            }

            ACTION_UP -> {
                val pid = pointerIds[0]
                val wasBlocked = removeBlocked(pid)
                val dt = if (hasSyntheticDownTime) syntheticDownTime else originalDownTime
                val hadSynthetic = hasSyntheticDownTime

                reset()

                if (wasBlocked) {
                    Verdict.DROP
                } else if (!hadSynthetic && pointerCount == 1) {
                    Verdict.PASS_THROUGH
                } else {
                    outRewrite.ensureCapacity(1)
                    outRewrite.keptIndices[0] = 0
                    outRewrite.keptCount = 1
                    outRewrite.newAction = ACTION_UP
                    outRewrite.downTime = dt
                    Verdict.REWRITE
                }
            }

            ACTION_CANCEL -> {
                val keptCount = collectKeptIndices(pointerCount, pointerIds, pointerXs, pointerYs, ::isInside, outRewrite)
                val dt = if (hasSyntheticDownTime) syntheticDownTime else originalDownTime
                val hadSynthetic = hasSyntheticDownTime

                reset()

                if (keptCount == 0) {
                    Verdict.DROP
                } else if (keptCount == pointerCount && !hadSynthetic) {
                    Verdict.PASS_THROUGH
                } else {
                    outRewrite.newAction = ACTION_CANCEL
                    outRewrite.downTime = dt
                    outRewrite.keptCount = keptCount
                    Verdict.REWRITE
                }
            }

            ACTION_OUTSIDE -> Verdict.DROP

            ACTION_HOVER_MOVE,
            ACTION_SCROLL,
            ACTION_HOVER_ENTER,
            ACTION_HOVER_EXIT,
            ACTION_BUTTON_PRESS,
            ACTION_BUTTON_RELEASE -> {
                if (isInside(pointerXs[0], pointerYs[0])) Verdict.PASS_THROUGH else Verdict.DROP
            }

            else -> Verdict.PASS_THROUGH
        }
    }

    private inline fun collectKeptIndices(
        pointerCount: Int,
        pointerIds: IntArray,
        pointerXs: FloatArray,
        pointerYs: FloatArray,
        isInside: (Float, Float) -> Boolean,
        outRewrite: RewriteBuffer
    ): Int {
        outRewrite.ensureCapacity(pointerCount)
        val dst = outRewrite.keptIndices
        var keptCount = 0
        for (i in 0 until pointerCount) {
            val pid = pointerIds[i]
            val keep = when {
                containsActive(pid) -> true
                containsBlocked(pid) -> false
                else -> {
                    // Mid-gesture attach fallback: classify once by current position.
                    if (isInside(pointerXs[i], pointerYs[i])) {
                        addActive(pid)
                        true
                    } else {
                        addBlocked(pid)
                        false
                    }
                }
            }
            if (keep) {
                dst[keptCount++] = i
            }
        }
        return keptCount
    }

    private fun indexOfInBuffer(buf: IntArray, len: Int, value: Int): Int {
        for (i in 0 until len) {
            if (buf[i] == value) return i
        }
        return -1
    }

    private fun isActiveEmpty(): Boolean = activeMask == 0 && overflowActive.isNullOrEmpty()

    private fun containsActive(pid: Int): Boolean {
        return if (pid in 0..31) (activeMask and (1 shl pid)) != 0
        else overflowActive?.contains(pid) == true
    }

    private fun addActive(pid: Int) {
        if (pid in 0..31) {
            activeMask = activeMask or (1 shl pid)
        } else {
            val set = overflowActive ?: LinkedHashSet<Int>(4).also { overflowActive = it }
            set.add(pid)
        }
    }

    private fun removeActive(pid: Int): Boolean {
        return if (pid in 0..31) {
            val bit = 1 shl pid
            val existed = (activeMask and bit) != 0
            activeMask = activeMask and bit.inv()
            existed
        } else {
            overflowActive?.remove(pid) == true
        }
    }

    private fun containsBlocked(pid: Int): Boolean {
        return if (pid in 0..31) (blockedMask and (1 shl pid)) != 0
        else overflowBlocked?.contains(pid) == true
    }

    private fun addBlocked(pid: Int) {
        if (pid in 0..31) {
            blockedMask = blockedMask or (1 shl pid)
        } else {
            val set = overflowBlocked ?: LinkedHashSet<Int>(4).also { overflowBlocked = it }
            set.add(pid)
        }
    }

    private fun removeBlocked(pid: Int): Boolean {
        return if (pid in 0..31) {
            val bit = 1 shl pid
            val existed = (blockedMask and bit) != 0
            blockedMask = blockedMask and bit.inv()
            existed
        } else {
            overflowBlocked?.remove(pid) == true
        }
    }

    companion object {
        // Mirror android.view.MotionEvent constants to keep this class JVM-pure.
        const val ACTION_DOWN = 0
        const val ACTION_UP = 1
        const val ACTION_MOVE = 2
        const val ACTION_CANCEL = 3
        const val ACTION_OUTSIDE = 4
        const val ACTION_POINTER_DOWN = 5
        const val ACTION_POINTER_UP = 6
        const val ACTION_HOVER_MOVE = 7
        const val ACTION_SCROLL = 8
        const val ACTION_HOVER_ENTER = 9
        const val ACTION_HOVER_EXIT = 10
        const val ACTION_BUTTON_PRESS = 11
        const val ACTION_BUTTON_RELEASE = 12
        const val ACTION_POINTER_INDEX_SHIFT = 8
        const val FLAG_CANCELED = 0x20
    }
}
