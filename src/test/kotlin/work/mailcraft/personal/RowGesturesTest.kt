// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

import org.junit.Assert.*
import org.junit.Test

class RowGesturesTest {
    @Test
    fun tapsAndLongPressWithinTouchSlopSucceed() {
        val tap = RowGestureTracker(originX = 200f, originY = 120f, touchSlop = 24f)
        assertEquals(RowGestureDecision.Continue, tap.onMove(208f, 124f))
        assertEquals(RowGestureDecision.Continue, tap.onMove(200f, 120f))
        assertEquals(RowGestureDecision.Tap, tap.onUp(202f, 118f))
        assertFalse(tap.cancelled)

        val boundary = RowGestureTracker(originX = 200f, originY = 120f, touchSlop = 24f)
        assertEquals(RowGestureDecision.Continue, boundary.onMove(224f, 120f))
        assertTrue(boundary.onLongPressTimeout())
        assertEquals(RowGestureDecision.Tap, boundary.onUp(224f, 120f))
    }

    @Test
    fun horizontalDragBeyondTouchSlopCancelsTapAndLongPress() {
        for (delta in listOf(24.5f, -24.5f, 180f, -180f)) {
            val tracker = RowGestureTracker(originX = 300f, originY = 100f, touchSlop = 24f)
            assertEquals(RowGestureDecision.Cancel, tracker.onMove(300f + delta, 100f))
            assertTrue(tracker.cancelled)
            assertFalse(tracker.onLongPressTimeout())
            assertEquals(RowGestureDecision.Cancel, tracker.onUp(300f + delta, 100f))
        }
    }

    @Test
    fun horizontalDragReturningToOriginStillCancelsTapAndLongPress() {
        for (excursion in listOf(30f, -30f, 240f, -240f)) {
            val tracker = RowGestureTracker(originX = 400f, originY = 160f, touchSlop = 24f)
            val withinSlop = if (excursion > 0f) 10f else -10f
            assertEquals(RowGestureDecision.Continue, tracker.onMove(400f + withinSlop, 160f))
            assertEquals(RowGestureDecision.Cancel, tracker.onMove(400f + excursion, 160f))
            assertEquals(RowGestureDecision.Cancel, tracker.onMove(400f, 160f))
            assertFalse(tracker.onLongPressTimeout())
            assertEquals(RowGestureDecision.Cancel, tracker.onUp(400f, 160f))
        }
    }

    @Test
    fun horizontalBackAndForthSpanBeyondTouchSlopCancels() {
        val tracker = RowGestureTracker(originX = 300f, originY = 100f, touchSlop = 24f)
        assertEquals(RowGestureDecision.Continue, tracker.onMove(315f, 100f))
        assertEquals(RowGestureDecision.Cancel, tracker.onMove(285f, 100f))
        assertFalse(tracker.onLongPressTimeout())
        assertEquals(RowGestureDecision.Cancel, tracker.onUp(300f, 100f))
    }

    @Test
    fun verticalDiagonalImmediateUpAndExternalCancelRejectTap() {
        val vertical = RowGestureTracker(originX = 200f, originY = 100f, touchSlop = 24f)
        assertEquals(RowGestureDecision.Cancel, vertical.onMove(200f, 125f))
        assertEquals(RowGestureDecision.Cancel, vertical.onUp(200f, 100f))

        val diagonal = RowGestureTracker(originX = 200f, originY = 100f, touchSlop = 24f)
        assertEquals(RowGestureDecision.Cancel, diagonal.onMove(218f, 118f))

        val directUp = RowGestureTracker(originX = 200f, originY = 100f, touchSlop = 24f)
        assertEquals(RowGestureDecision.Cancel, directUp.onUp(240f, 100f))

        val external = RowGestureTracker(originX = 200f, originY = 100f, touchSlop = 24f)
        assertEquals(RowGestureDecision.Cancel, external.cancel())
        assertFalse(external.onLongPressTimeout())
        assertEquals(RowGestureDecision.Cancel, external.onUp(200f, 100f))
    }

    @Test
    fun nonFiniteCoordinatesAndZeroSlopAreSafe() {
        assertTrue(exceedsTouchSlop(Float.NaN, 0f, 24f))
        assertTrue(exceedsTouchSlop(Float.POSITIVE_INFINITY, 0f, 24f))
        assertTrue(exceedsTouchSlop(Float.MAX_VALUE, 0f, 24f))
        assertFalse(exceedsTouchSlop(0f, 0f, 0f))
        assertTrue(exceedsTouchSlop(0.1f, 0f, 0f))

        val tracker = RowGestureTracker(originX = 100f, originY = 100f, touchSlop = 24f)
        assertEquals(RowGestureDecision.Cancel, tracker.onMove(Float.NaN, 100f))
        assertTrue(tracker.cancelled)
    }
}
