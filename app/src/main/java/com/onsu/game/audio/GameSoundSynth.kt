package com.onsu.game.audio

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Pure-Kotlin SFX synthesis. No binary assets, no files and no decode step: the
 * 16-bit mono PCM clips are generated deterministically at runtime and written
 * straight into an AudioTrack. Keeping the DSP free of Android types makes it
 * unit-testable on a plain JVM and identical on every device / API level.
 */
object GameSoundSynth {
    const val SAMPLE_RATE = 44_100

    const val ARROW_DURATION_MS = 45

    /**
     * Long enough for a real "boom": the kick needs a visible tail, not a 100 ms
     * blip. At 240 ms two BEAT presses still never overlap audibly.
     */
    const val BEAT_DURATION_MS = 240

    // Kick-drum voicing. The pitch sweep (high -> low) is what the ear reads as a
    // boom; a fixed low sine just sounds like a hum.
    private const val BOOM_FLOOR_HZ = 46.0
    private const val BOOM_SWEEP_HZ = 120.0
    private const val BOOM_SWEEP_RATE = 28.0
    private const val BOOM_BODY_DECAY = 13.0
    private const val BOOM_SUB_DECAY = 9.0
    /** Midrange "thwack": phone speakers cannot reproduce 46 Hz, so the punch
     *  has to live up here or the boom is simply inaudible on a handset. */
    private const val BOOM_MID_HZ = 320.0
    private const val BOOM_CLICK_HZ = 1800.0

    /**
     * A short, bright tick for an arrow press. [frequencyHz] gives each of the
     * eight directions its own pitch without loading eight separate sounds.
     */
    fun arrowTick(frequencyHz: Double = 900.0): ShortArray {
        val frames = frames(ARROW_DURATION_MS)
        return ShortArray(frames) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val envelope = attack(t, 0.002) * exp(-t * 70.0)
            val wave = sin(2.0 * PI * frequencyHz * t) * 0.75 +
                sin(2.0 * PI * frequencyHz * 2.0 * t) * 0.25
            // Deliberately loud: these ticks must cut through a playing song.
            pcm(wave * envelope * 0.80)
        }
    }

    /**
     * The BEAT hit: a kick drum going "boom".
     *
     * Four layers, all summed before one soft-clip stage:
     *  - body: sine whose pitch sweeps 166 Hz -> 46 Hz, the classic kick drop
     *  - sub:  half-frequency sine for the chest thump on big speakers
     *  - mid:  320 Hz "thwack" so the hit still reads on a phone speaker
     *  - click: 1.8 kHz beater transient for attack definition
     *
     * `tanh` saturation is not decoration: it folds the low end into harmonics
     * above the phone-speaker cutoff, which is the difference between a boom you
     * can hear and a boom you can only see in a spectrum analyser.
     */
    fun beatHit(): ShortArray {
        val frames = frames(BEAT_DURATION_MS)
        var phase = 0.0
        return ShortArray(frames) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val sweepHz = BOOM_FLOOR_HZ + BOOM_SWEEP_HZ * exp(-t * BOOM_SWEEP_RATE)
            // Integrate the frequency to get phase: sweeping a sine by calling
            // sin(2*pi*f(t)*t) would click, because the phase would jump.
            phase += 2.0 * PI * sweepHz / SAMPLE_RATE

            val body = sin(phase) * exp(-t * BOOM_BODY_DECAY)
            val sub = sin(phase * 0.5) * exp(-t * BOOM_SUB_DECAY) * 0.40
            val mid = sin(2.0 * PI * BOOM_MID_HZ * t) * exp(-t * 70.0) * 0.35
            val click = sin(2.0 * PI * BOOM_CLICK_HZ * t) * exp(-t * 380.0) * 0.40

            val mixed = tanh((body + sub + mid + click) * 1.5)
            pcm(mixed * attack(t, 0.0015) * 0.95)
        }
    }

    /** Bytes used by the largest clip; the AudioTrack buffer must exceed this. */
    val beatClipBytes: Int = frames(BEAT_DURATION_MS) * 2

    private fun frames(durationMs: Int): Int = SAMPLE_RATE * durationMs / 1000

    /** 1-2 ms linear attack avoids the DC pop of a hard-started sine. */
    private fun attack(t: Double, seconds: Double): Double =
        (t / seconds).coerceIn(0.0, 1.0)

    private fun pcm(value: Double): Short =
        (value * Short.MAX_VALUE).toInt().coerceIn(-32768, 32767).toShort()
}
