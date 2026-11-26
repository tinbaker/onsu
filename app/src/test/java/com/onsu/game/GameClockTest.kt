package com.onsu.game

import com.onsu.game.timing.FrameSource
import com.onsu.game.timing.GameClock
import org.junit.Assert.assertEquals
import org.junit.Test

/** Manual Choreographer stand-in: frames only advance when the test fires them. */
private class ManualFrameSource : FrameSource {
    val pending = ArrayDeque<() -> Unit>()
    var cancelled = 0
        private set

    override fun postFrame(action: () -> Unit) {
        pending.addLast(action)
    }

    override fun cancelFrames() {
        cancelled++
        pending.clear()
    }

    fun fireFrame() {
        pending.removeFirst().invoke()
    }
}

/**
 * Pure-JVM tests for the pause/resume re-anchor math. The production clock posts to
 * `Choreographer`, but every timing decision here is driven by injected nanoTime and
 * an injected FrameSource, so no Android runtime is needed.
 */
class GameClockTest {

    @Test
    fun `elapsed time is absolute and uses injected nanoTime`() {
        var now = 1_000_000_000L
        val frames = ManualFrameSource()
        val seen = mutableListOf<Double>()
        val clock = GameClock(frames, nanoTime = { now }) { seen.add(it) }

        clock.start()
        now += 16_000_000L // one 60 Hz frame
        frames.fireFrame()

        assertEquals(16.0, seen.single(), 1e-9)
    }

    @Test
    fun `pause freezes and resume re-anchors to the frozen elapsed value`() {
        var now = 0L
        val frames = ManualFrameSource()
        val seen = mutableListOf<Double>()
        val clock = GameClock(frames, nanoTime = { now }) { seen.add(it) }

        clock.start()
        now = 500_000_000L // 500 ms into the run
        frames.fireFrame()
        assertEquals(500.0, seen.last(), 1e-9)

        clock.pause()
        assertEquals(1, frames.cancelled)
        assertEquals(0, frames.pending.size)

        now += 60_000_000_000L // a 60-second pause must not advance game time
        clock.resume(500.0)
        frames.fireFrame()
        assertEquals(500.0, seen.last(), 1e-9)

        now += 10_000_000L // +10 ms
        frames.fireFrame()
        assertEquals(510.0, seen.last(), 1e-9)
    }

    @Test
    fun `tap nanoseconds are not frame-quantized`() {
        var now = 0L
        val frames = ManualFrameSource()
        val clock = GameClock(frames, nanoTime = { now }) {}

        clock.start()
        now = 1_000_000L
        // A DOWN event 0.25 ms after the last frame keeps its sub-millisecond precision.
        assertEquals(1.25, clock.elapsedMs(now + 250_000L), 1e-9)
    }

    @Test
    fun `stop cancels pending frames and no callbacks run`() {
        var now = 0L
        val frames = ManualFrameSource()
        var calls = 0
        val clock = GameClock(frames, nanoTime = { now }) { calls++ }

        clock.start()
        clock.stop()

        assertEquals(0, frames.pending.size)
        assertEquals(0, calls)
        assertEquals(0.0, clock.elapsedMs(), 0.0)
    }

    @Test
    fun `pausing from inside a frame does not schedule another frame`() {
        var now = 0L
        val frames = ManualFrameSource()
        lateinit var clock: GameClock
        clock = GameClock(frames, nanoTime = { now }) { clock.pause() }

        clock.start()
        frames.fireFrame()

        assertEquals(0, frames.pending.size)
    }

    @Test
    fun `a tap before start is ignored rather than skipping the whole chart`() {
        var now = 5_000_000_000L
        val frames = ManualFrameSource()
        val clock = GameClock(frames, nanoTime = { now }) {}

        assertEquals(0.0, clock.elapsedMs(), 0.0)
    }

    @Test
    fun `nanoTime origin of zero or a negative value is still a valid anchor`() {
        // System.nanoTime() is an arbitrary origin and may be 0 or negative. The
        // "not started" state must not be encoded as anchorNs == 0L.
        for (origin in listOf(0L, -42_000_000_000L)) {
            var now = origin
            val frames = ManualFrameSource()
            val clock = GameClock(frames, nanoTime = { now }) {}

            clock.start()
            now += 5_000_000L
            assertEquals("origin=$origin", 5.0, clock.elapsedMs(), 1e-9)

            clock.stop()
            assertEquals("origin=$origin after stop", 0.0, clock.elapsedMs(), 0.0)
        }
    }
}
