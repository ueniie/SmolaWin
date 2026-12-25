package com.smolawin.lsposed.hook

import com.smolawin.lsposed.hook.PointerFilterState.Companion.ACTION_CANCEL
import com.smolawin.lsposed.hook.PointerFilterState.Companion.ACTION_DOWN
import com.smolawin.lsposed.hook.PointerFilterState.Companion.ACTION_MOVE
import com.smolawin.lsposed.hook.PointerFilterState.Companion.ACTION_OUTSIDE
import com.smolawin.lsposed.hook.PointerFilterState.Companion.ACTION_POINTER_DOWN
import com.smolawin.lsposed.hook.PointerFilterState.Companion.ACTION_POINTER_INDEX_SHIFT
import com.smolawin.lsposed.hook.PointerFilterState.Companion.ACTION_POINTER_UP
import com.smolawin.lsposed.hook.PointerFilterState.Companion.ACTION_UP
import com.smolawin.lsposed.hook.PointerFilterState.Companion.FLAG_CANCELED
import com.smolawin.lsposed.hook.PointerFilterState.RewriteBuffer
import com.smolawin.lsposed.hook.PointerFilterState.Verdict
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PointerFilterStateTest {

    // Active window bounds: [0, 1000) x [0, 800)
    private val left = 0f
    private val top = 0f
    private val right = 1000f
    private val bottom = 800f

    private fun RewriteBuffer.keptSlice(): IntArray = keptIndices.copyOf(keptCount)

    @Test
    fun singleTouchInsideUsesZeroAllocationFastPath() {
        val filter = PointerFilterState()
        val buf = RewriteBuffer()

        assertEquals(
            Verdict.PASS_THROUGH,
            filter.process(
                ACTION_DOWN, 0, 1, intArrayOf(0), floatArrayOf(500f), floatArrayOf(400f),
                100L, 100L, 0, left, top, right, bottom, buf
            )
        )
        assertTrue(filter.canFastPassMove(1))

        assertEquals(
            Verdict.PASS_THROUGH,
            filter.process(
                ACTION_MOVE, 0, 1, intArrayOf(0), floatArrayOf(520f), floatArrayOf(410f),
                116L, 100L, 0, left, top, right, bottom, buf
            )
        )

        assertEquals(
            Verdict.PASS_THROUGH,
            filter.process(
                ACTION_UP, 0, 1, intArrayOf(0), floatArrayOf(520f), floatArrayOf(410f),
                132L, 100L, 0, left, top, right, bottom, buf
            )
        )
        assertEquals(0, filter.activeCount)
        assertEquals(0, filter.blockedCount)
    }

    @Test
    fun singleTouchOnBlackBorderDroppedEvenIfDraggedInside() {
        val filter = PointerFilterState()
        val buf = RewriteBuffer()

        assertEquals(
            Verdict.DROP,
            filter.process(
                ACTION_DOWN, 0, 1, intArrayOf(0), floatArrayOf(-50f), floatArrayOf(300f),
                100L, 100L, 0, left, top, right, bottom, buf
            )
        )
        assertFalse(filter.canFastPassMove(1))

        // Drag into app area -> remains blocked until UP
        assertEquals(
            Verdict.DROP,
            filter.process(
                ACTION_MOVE, 0, 1, intArrayOf(0), floatArrayOf(200f), floatArrayOf(300f),
                120L, 100L, 0, left, top, right, bottom, buf
            )
        )

        assertEquals(
            Verdict.DROP,
            filter.process(
                ACTION_UP, 0, 1, intArrayOf(0), floatArrayOf(200f), floatArrayOf(300f),
                150L, 100L, 0, left, top, right, bottom, buf
            )
        )
    }

    @Test
    fun palmRestsOnBorderFirstThenFingerInsideRemapsCleanDownMoveUp() {
        val filter = PointerFilterState()
        val buf = RewriteBuffer()

        // T=1000: Palm P0 rests on right black border -> dropped
        assertEquals(
            Verdict.DROP,
            filter.process(
                ACTION_DOWN, 0, 1, intArrayOf(0), floatArrayOf(1150f), floatArrayOf(400f),
                1000L, 1000L, 0, left, top, right, bottom, buf
            )
        )

        // T=1500: Finger P1 touches inside -> rewritten to ACTION_DOWN with synthetic downTime=1500
        assertEquals(
            Verdict.REWRITE,
            filter.process(
                ACTION_POINTER_DOWN, 1, 2,
                intArrayOf(0, 1), floatArrayOf(1150f, 400f), floatArrayOf(400f, 300f),
                1500L, 1000L, 0, left, top, right, bottom, buf
            )
        )
        assertEquals(ACTION_DOWN, buf.newAction)
        assertEquals(1500L, buf.downTime)
        assertArrayEquals(intArrayOf(1), buf.keptSlice())

        // T=1520: Move -> only P1 kept, downTime stays 1500
        assertEquals(
            Verdict.REWRITE,
            filter.process(
                ACTION_MOVE, 0, 2,
                intArrayOf(0, 1), floatArrayOf(1160f, 410f), floatArrayOf(405f, 305f),
                1520L, 1000L, 0, left, top, right, bottom, buf
            )
        )
        assertEquals(ACTION_MOVE, buf.newAction)
        assertEquals(1500L, buf.downTime)
        assertArrayEquals(intArrayOf(1), buf.keptSlice())

        // T=1560: P1 lifts while palm P0 stays -> remapped to ACTION_UP
        assertEquals(
            Verdict.REWRITE,
            filter.process(
                ACTION_POINTER_UP, 1, 2,
                intArrayOf(0, 1), floatArrayOf(1160f, 410f), floatArrayOf(405f, 305f),
                1560L, 1000L, 0, left, top, right, bottom, buf
            )
        )
        assertEquals(ACTION_UP, buf.newAction)
        assertEquals(1500L, buf.downTime)
        assertArrayEquals(intArrayOf(1), buf.keptSlice())

        // T=1700: Palm P0 finally lifts -> dropped
        assertEquals(
            Verdict.DROP,
            filter.process(
                ACTION_UP, 0, 1, intArrayOf(0), floatArrayOf(1160f), floatArrayOf(405f),
                1700L, 1000L, 0, left, top, right, bottom, buf
            )
        )
    }

    @Test
    fun lastActivePointerUpWithFlagCanceledRemapsToActionCancel() {
        val filter = PointerFilterState()
        val buf = RewriteBuffer()

        // Palm P0 on border
        filter.process(
            ACTION_DOWN, 0, 1, intArrayOf(0), floatArrayOf(-20f), floatArrayOf(100f),
            1000L, 1000L, 0, left, top, right, bottom, buf
        )
        // Finger P1 inside
        filter.process(
            ACTION_POINTER_DOWN, 1, 2,
            intArrayOf(0, 1), floatArrayOf(-20f, 300f), floatArrayOf(100f, 300f),
            1200L, 1000L, 0, left, top, right, bottom, buf
        )
        // System cancels P1 via ACTION_POINTER_UP + FLAG_CANCELED while P0 stays down
        val verdict = filter.process(
            ACTION_POINTER_UP, 1, 2,
            intArrayOf(0, 1), floatArrayOf(-20f, 300f), floatArrayOf(100f, 300f),
            1250L, 1000L, FLAG_CANCELED, left, top, right, bottom, buf
        )
        assertEquals(Verdict.REWRITE, verdict)
        assertEquals(ACTION_CANCEL, buf.newAction)
        assertEquals(1200L, buf.downTime)
        assertArrayEquals(intArrayOf(1), buf.keptSlice())
    }

    @Test
    fun playingInsideThenAccidentalBorderTouchPreservesMultiTouchIndices() {
        val filter = PointerFilterState()
        val buf = RewriteBuffer()

        assertEquals(
            Verdict.PASS_THROUGH,
            filter.process(
                ACTION_DOWN, 0, 1, intArrayOf(0), floatArrayOf(200f), floatArrayOf(200f),
                100L, 100L, 0, left, top, right, bottom, buf
            )
        )

        // P1 accidentally hits top black border -> dropped
        assertEquals(
            Verdict.DROP,
            filter.process(
                ACTION_POINTER_DOWN, 1, 2,
                intArrayOf(0, 1), floatArrayOf(200f, 500f), floatArrayOf(200f, -40f),
                120L, 100L, 0, left, top, right, bottom, buf
            )
        )
        assertFalse(filter.canFastPassMove(2))

        // P2 hits inside (index 2 in [P0, P1, P2]) -> rewritten index must be 1 in [P0, P2]
        assertEquals(
            Verdict.REWRITE,
            filter.process(
                ACTION_POINTER_DOWN, 2, 3,
                intArrayOf(0, 1, 2), floatArrayOf(200f, 500f, 700f), floatArrayOf(200f, -40f, 500f),
                140L, 100L, 0, left, top, right, bottom, buf
            )
        )
        assertEquals(ACTION_POINTER_DOWN or (1 shl ACTION_POINTER_INDEX_SHIFT), buf.newAction)
        assertEquals(100L, buf.downTime)
        assertArrayEquals(intArrayOf(0, 2), buf.keptSlice())

        // Border P1 lifts -> dropped
        assertEquals(
            Verdict.DROP,
            filter.process(
                ACTION_POINTER_UP, 1, 3,
                intArrayOf(0, 1, 2), floatArrayOf(200f, 500f, 700f), floatArrayOf(200f, -40f, 500f),
                160L, 100L, 0, left, top, right, bottom, buf
            )
        )
        assertTrue(filter.canFastPassMove(2))

        // P2 lifts -> clean pass-through
        assertEquals(
            Verdict.PASS_THROUGH,
            filter.process(
                ACTION_POINTER_UP, 1, 2,
                intArrayOf(0, 2), floatArrayOf(200f, 700f), floatArrayOf(200f, 500f),
                180L, 100L, 0, left, top, right, bottom, buf
            )
        )
    }

    @Test
    fun dragStartingInsideCanSlideOntoBlackBorder() {
        val filter = PointerFilterState()
        val buf = RewriteBuffer()

        assertEquals(
            Verdict.PASS_THROUGH,
            filter.process(
                ACTION_DOWN, 0, 1, intArrayOf(0), floatArrayOf(50f), floatArrayOf(400f),
                100L, 100L, 0, left, top, right, bottom, buf
            )
        )
        assertEquals(
            Verdict.PASS_THROUGH,
            filter.process(
                ACTION_MOVE, 0, 1, intArrayOf(0), floatArrayOf(-30f), floatArrayOf(400f),
                116L, 100L, 0, left, top, right, bottom, buf
            )
        )
        assertEquals(
            Verdict.PASS_THROUGH,
            filter.process(
                ACTION_UP, 0, 1, intArrayOf(0), floatArrayOf(-30f), floatArrayOf(400f),
                132L, 100L, 0, left, top, right, bottom, buf
            )
        )
    }

    @Test
    fun midGestureResetStillDeliversActionUpToPreventStuckJoystick() {
        val filter = PointerFilterState()
        val buf = RewriteBuffer()

        // Finger starts inside joystick
        assertEquals(
            Verdict.PASS_THROUGH,
            filter.process(
                ACTION_DOWN, 0, 1, intArrayOf(0), floatArrayOf(120f), floatArrayOf(600f),
                100L, 100L, 0, left, top, right, bottom, buf
            )
        )

        // Simulate mid-gesture state reset (e.g., transient focus/pause event)
        filter.reset()

        // Finger lifts -> MUST NOT be dropped (otherwise joystick stays stuck forever!)
        assertEquals(
            Verdict.PASS_THROUGH,
            filter.process(
                ACTION_UP, 0, 1, intArrayOf(0), floatArrayOf(-30f), floatArrayOf(600f),
                200L, 100L, 0, left, top, right, bottom, buf
            )
        )
    }

    @Test
    fun handlesOverflowPointerIdsAbove31AndActionOutside() {
        val filter = PointerFilterState()
        val buf = RewriteBuffer()

        assertEquals(
            Verdict.DROP,
            filter.process(
                ACTION_OUTSIDE, 0, 1, intArrayOf(40), floatArrayOf(-10f), floatArrayOf(-10f),
                10L, 10L, 0, left, top, right, bottom, buf
            )
        )
        assertEquals(
            Verdict.DROP,
            filter.process(
                ACTION_DOWN, 0, 1, intArrayOf(40), floatArrayOf(-10f), floatArrayOf(100f),
                100L, 100L, 0, left, top, right, bottom, buf
            )
        )
        assertEquals(
            Verdict.REWRITE,
            filter.process(
                ACTION_POINTER_DOWN, 1, 2,
                intArrayOf(40, 41), floatArrayOf(-10f, 500f), floatArrayOf(100f, 400f),
                120L, 100L, 0, left, top, right, bottom, buf
            )
        )
        assertEquals(ACTION_DOWN, buf.newAction)
        assertArrayEquals(intArrayOf(1), buf.keptSlice())
    }

    /**
     * 20,000-step deterministic multi-touch fuzz test verifying all Android MotionEvent
     * invariants under chaotic simultaneous border + inner touches, drags, and cancellations.
     */
    @Test
    fun fuzzTestTwentyThousandMultiTouchEventsMaintainsStrictInvariants() {
        val rng = Random(20261225L)
        val filter = PointerFilterState()
        val buf = RewriteBuffer()

        data class PhysFinger(val id: Int, var x: Float, var y: Float, val startedInside: Boolean)

        val physFingers = mutableListOf<PhysFinger>()
        var rawDownTime = 0L
        var now = 1000L

        // App-side oracle tracking what the target app actually sees
        val appVisibleIds = LinkedHashSet<Int>()
        var appGestureDownTime: Long? = null

        fun randomCoord(inside: Boolean): Pair<Float, Float> {
            return if (inside) {
                rng.nextFloat() * 999f to rng.nextFloat() * 799f
            } else {
                when (rng.nextInt(4)) {
                    0 -> -1f - rng.nextFloat() * 200f to rng.nextFloat() * 800f
                    1 -> 1000f + rng.nextFloat() * 200f to rng.nextFloat() * 800f
                    2 -> rng.nextFloat() * 1000f to -1f - rng.nextFloat() * 200f
                    else -> rng.nextFloat() * 1000f to 800f + rng.nextFloat() * 200f
                }
            }
        }

        fun verifyOutput(
            verdict: Verdict,
            rawAction: Int,
            rawActionIndex: Int,
            ids: IntArray,
            flags: Int
        ) {
            if (verdict == Verdict.DROP) return

            val outAction: Int
            val outDownTime: Long
            val outIds: IntArray
            if (verdict == Verdict.PASS_THROUGH) {
                outAction = rawAction or (rawActionIndex shl ACTION_POINTER_INDEX_SHIFT)
                outDownTime = rawDownTime
                outIds = ids
            } else {
                outAction = buf.newAction
                outDownTime = buf.downTime
                outIds = IntArray(buf.keptCount) { ids[buf.keptIndices[it]] }
            }

            assertTrue("Emitted event must contain at least 1 pointer", outIds.isNotEmpty())

            // No blocked finger may ever leak into app-visible events
            for (pid in outIds) {
                val f = physFingers.firstOrNull { it.id == pid }
                if (f != null) {
                    assertTrue("Blocked pointer $pid leaked into app event!", f.startedInside)
                }
            }

            val masked = outAction and 0xff
            val idx = (outAction shr ACTION_POINTER_INDEX_SHIFT) and 0xff

            when (masked) {
                ACTION_DOWN -> {
                    assertTrue("ACTION_DOWN emitted while app already had active fingers", appVisibleIds.isEmpty())
                    assertEquals(1, outIds.size)
                    appVisibleIds.add(outIds[0])
                    appGestureDownTime = outDownTime
                }

                ACTION_POINTER_DOWN -> {
                    assertTrue("ACTION_POINTER_DOWN emitted while app had 0 fingers", appVisibleIds.isNotEmpty())
                    assertTrue("Invalid pointer index $idx for size ${outIds.size}", idx in outIds.indices)
                    assertEquals("downTime changed mid-gesture", appGestureDownTime, outDownTime)
                    assertTrue("Duplicate pointer down ${outIds[idx]}", appVisibleIds.add(outIds[idx]))
                    assertEquals(appVisibleIds.size, outIds.size)
                }

                ACTION_MOVE -> {
                    assertTrue("ACTION_MOVE emitted while app had 0 fingers", appVisibleIds.isNotEmpty())
                    assertEquals("downTime changed mid-gesture", appGestureDownTime, outDownTime)
                    assertEquals(appVisibleIds, outIds.toSet())
                }

                ACTION_POINTER_UP -> {
                    assertTrue("ACTION_POINTER_UP emitted with < 2 active fingers", appVisibleIds.size >= 2)
                    assertTrue("Invalid pointer index $idx for size ${outIds.size}", idx in outIds.indices)
                    assertEquals("downTime changed mid-gesture", appGestureDownTime, outDownTime)
                    assertTrue("Lifting unknown pointer ${outIds[idx]}", appVisibleIds.remove(outIds[idx]))
                }

                ACTION_UP -> {
                    assertEquals("ACTION_UP emitted when active count != 1", 1, appVisibleIds.size)
                    assertEquals(1, outIds.size)
                    assertEquals("downTime changed on UP", appGestureDownTime, outDownTime)
                    assertTrue(appVisibleIds.remove(outIds[0]))
                    appGestureDownTime = null
                }

                ACTION_CANCEL -> {
                    assertTrue("ACTION_CANCEL emitted while app had 0 fingers", appVisibleIds.isNotEmpty())
                    assertEquals("downTime changed on CANCEL", appGestureDownTime, outDownTime)
                    appVisibleIds.clear()
                    appGestureDownTime = null
                }

                else -> throw AssertionError("Unexpected masked action: $masked (flags=$flags)")
            }
        }

        for (step in 0 until 20_000) {
            now += rng.nextLong(1L, 20L)

            val op = when {
                physFingers.isEmpty() -> 0 // MUST start with DOWN
                physFingers.size >= 10 -> if (rng.nextInt(10) < 3) 2 else 1 // lift or move
                else -> rng.nextInt(100).let { r ->
                    when {
                        r < 35 -> 0 // add finger
                        r < 68 -> 1 // move fingers
                        r < 96 -> 2 // lift finger
                        else -> 3   // system cancel
                    }
                }
            }

            when (op) {
                0 -> {
                    // Allocate lowest unused pointer ID
                    var newId = 0
                    while (physFingers.any { it.id == newId }) newId++
                    val inside = rng.nextBoolean()
                    val (x, y) = randomCoord(inside)
                    val isFirst = physFingers.isEmpty()
                    if (isFirst) rawDownTime = now

                    val insertPos = if (isFirst) 0 else rng.nextInt(physFingers.size + 1)
                    physFingers.add(insertPos, PhysFinger(newId, x, y, inside))

                    val count = physFingers.size
                    val ids = IntArray(count) { physFingers[it].id }
                    val xs = FloatArray(count) { physFingers[it].x }
                    val ys = FloatArray(count) { physFingers[it].y }
                    val rawAction = if (isFirst) ACTION_DOWN else ACTION_POINTER_DOWN
                    val verdict = filter.process(
                        rawAction, insertPos, count, ids, xs, ys,
                        now, rawDownTime, 0, left, top, right, bottom, buf
                    )
                    verifyOutput(verdict, rawAction, insertPos, ids, 0)
                }

                1 -> {
                    // Move all fingers randomly (including crossing inside <-> border!)
                    for (f in physFingers) {
                        val (nx, ny) = randomCoord(rng.nextBoolean())
                        f.x = nx
                        f.y = ny
                    }
                    val count = physFingers.size
                    val ids = IntArray(count) { physFingers[it].id }
                    val xs = FloatArray(count) { physFingers[it].x }
                    val ys = FloatArray(count) { physFingers[it].y }
                    val verdict = filter.process(
                        ACTION_MOVE, 0, count, ids, xs, ys,
                        now, rawDownTime, 0, left, top, right, bottom, buf
                    )
                    verifyOutput(verdict, ACTION_MOVE, 0, ids, 0)
                }

                2 -> {
                    val liftIdx = rng.nextInt(physFingers.size)
                    val count = physFingers.size
                    val ids = IntArray(count) { physFingers[it].id }
                    val xs = FloatArray(count) { physFingers[it].x }
                    val ys = FloatArray(count) { physFingers[it].y }
                    val isLast = count == 1
                    val rawAction = if (isLast) ACTION_UP else ACTION_POINTER_UP
                    val flags = if (!isLast && rng.nextInt(10) == 0) FLAG_CANCELED else 0

                    val verdict = filter.process(
                        rawAction, liftIdx, count, ids, xs, ys,
                        now, rawDownTime, flags, left, top, right, bottom, buf
                    )
                    verifyOutput(verdict, rawAction, liftIdx, ids, flags)
                    physFingers.removeAt(liftIdx)

                    if (physFingers.isEmpty()) {
                        assertTrue("App still has active fingers after all physical fingers lifted!", appVisibleIds.isEmpty())
                        assertEquals(0, filter.activeCount)
                        assertEquals(0, filter.blockedCount)
                    }
                }

                3 -> {
                    val count = physFingers.size
                    val ids = IntArray(count) { physFingers[it].id }
                    val xs = FloatArray(count) { physFingers[it].x }
                    val ys = FloatArray(count) { physFingers[it].y }
                    val verdict = filter.process(
                        ACTION_CANCEL, 0, count, ids, xs, ys,
                        now, rawDownTime, 0, left, top, right, bottom, buf
                    )
                    verifyOutput(verdict, ACTION_CANCEL, 0, ids, 0)
                    physFingers.clear()
                    assertTrue(appVisibleIds.isEmpty())
                }
            }
        }
    }
}
