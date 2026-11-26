package com.onsu.game.timing

import android.view.Choreographer

/**
 * Drives the rhythm UI from a Choreographer frame loop using `System.nanoTime()`.
 *
 * This is deliberately NOT `PlayerConnection.startPositionTicker()`: that polls the
 * media position every 250 ms, which is far too coarse for a ±20 ms Perfect window.
 * The bar is a visual metronome (charts are not BPM-synced), so no audio-latency API
 * is needed. Tap timestamps are read directly in the pointer DOWN event via
 * [elapsedMs] — never frame-quantized.
 *
 * All `elapsedMs` values are ABSOLUTE game time from [start], as required by
 * `GameStateMachine`. Pausing is a clock re-anchor rather than an accumulated delta,
 * so a resume cannot drift by the length of the pause.
 */
interface FrameSource {
    fun postFrame(action: () -> Unit)
    fun cancelFrames()
}

/** Production frame source. Must be constructed on a Looper thread (the main thread). */
class ChoreographerFrameSource : FrameSource {
    private val choreographer = Choreographer.getInstance()
    private var callback: Choreographer.FrameCallback? = null

    override fun postFrame(action: () -> Unit) {
        val next = Choreographer.FrameCallback { action() }
        callback = next
        choreographer.postFrameCallback(next)
    }

    override fun cancelFrames() {
        callback?.let { choreographer.removeFrameCallback(it) }
        callback = null
    }
}

class GameClock(
    private val frameSource: FrameSource,
    private val nanoTime: () -> Long = System::nanoTime,
    private val onFrame: (elapsedMs: Double) -> Unit
) {
    private var anchorNs: Long = 0L
    private var anchored: Boolean = false
    private var running: Boolean = false

    /** Absolute elapsed game time. Pass a DOWN-event `nanoTime()` for tap judgment. */
    fun elapsedMs(tapNs: Long = nanoTime()): Double {
        // A tap arriving before start() (or after stop()) must not be interpreted as
        // "hours of elapsed game time" and skip every phrase. `anchored` is a separate
        // flag because nanoTime() is an arbitrary origin: it may legitimately be 0 or
        // even negative, so anchorNs itself cannot double as a "not started" sentinel.
        if (!anchored) return 0.0
        return (tapNs - anchorNs) / NANOS_PER_MS
    }

    fun start() {
        anchorNs = nanoTime()
        anchored = true
        running = true
        schedule()
    }

    fun pause() {
        running = false
        frameSource.cancelFrames()
    }

    /**
     * Resume at the exact point where [GameStateMachine.pause] froze the run.
     * `anchorNs = now - frozenMs` makes [elapsedMs] return `frozenMs` immediately,
     * so every phrase boundary stays on the original absolute grid.
     */
    fun resume(frozenMs: Double) {
        anchorNs = nanoTime() - (frozenMs * NANOS_PER_MS).toLong()
        anchored = true
        running = true
        schedule()
    }

    fun stop() {
        pause()
        anchored = false
        anchorNs = 0L
    }

    private fun schedule() {
        frameSource.postFrame {
            if (!running) return@postFrame
            onFrame(elapsedMs())
            // `onFrame` may have called pause() (e.g. on FINISHED); don't re-arm then.
            if (running) schedule()
        }
    }

    private companion object {
        const val NANOS_PER_MS = 1_000_000.0
    }
}
