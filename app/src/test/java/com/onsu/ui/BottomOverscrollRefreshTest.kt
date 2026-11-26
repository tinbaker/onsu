package com.onsu.ui

import com.onsu.ui.components.OverscrollAccumulator
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Scroll to the bottom, then keep scrolling" is the mirror of pull-to-refresh.
 * The rule lives in a pure accumulator so it can be pinned without simulating a
 * touch gesture.
 */
class BottomOverscrollRefreshTest {

    @Test
    fun `a short overscroll does not refresh`() {
        val accumulator = OverscrollAccumulator(thresholdPx = 100f)

        assertFalse(accumulator.onDrag(-40f))
        assertFalse(accumulator.onDrag(-40f))
    }

    @Test
    fun `crossing the threshold refreshes exactly once`() {
        val accumulator = OverscrollAccumulator(thresholdPx = 100f)

        assertFalse(accumulator.onDrag(-60f))
        assertTrue(accumulator.onDrag(-60f))
        // Reset on fire: holding the overscroll must not machine-gun refreshes.
        assertFalse(accumulator.onDrag(-60f))
        assertFalse(accumulator.onDrag(-10f))
    }

    @Test
    fun `reversing direction clears the progress`() {
        val accumulator = OverscrollAccumulator(thresholdPx = 100f)

        accumulator.onDrag(-90f)
        assertFalse(accumulator.onDrag(10f))
        // 90 was discarded, so 50 more is still short of 100.
        assertFalse(accumulator.onDrag(-50f))
    }

    @Test
    fun `downward drags never accumulate`() {
        val accumulator = OverscrollAccumulator(thresholdPx = 10f)

        assertFalse(accumulator.onDrag(500f))
        assertFalse(accumulator.onDrag(0f))
        assertFalse(accumulator.onDrag(5f))
    }

    @Test
    fun `threshold is inclusive`() {
        val accumulator = OverscrollAccumulator(thresholdPx = 100f)
        assertTrue(accumulator.onDrag(-100f))
    }
}
