package com.onsu.game

import com.onsu.game.audio.GameSoundSynth
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure-JVM checks for the PCM written directly into the gameplay AudioTracks. */
class GameSoundSynthTest {

    @Test
    fun `arrow tick and beat hit have the intended durations`() {
        assertEquals(
            GameSoundSynth.SAMPLE_RATE * GameSoundSynth.ARROW_DURATION_MS / 1000,
            GameSoundSynth.arrowTick().size
        )
        assertEquals(
            GameSoundSynth.SAMPLE_RATE * GameSoundSynth.BEAT_DURATION_MS / 1000,
            GameSoundSynth.beatHit().size
        )
        assertEquals(
            GameSoundSynth.beatHit().size * 2,
            GameSoundSynth.beatClipBytes
        )
    }

    @Test
    fun `both clips are audible but never clip the 16 bit range`() {
        for (clip in listOf(GameSoundSynth.arrowTick(), GameSoundSynth.beatHit())) {
            val peak = clip.maxOf { kotlin.math.abs(it.toInt()) }
            assertTrue("peak was $peak, expected audible", peak > 3000)
            assertTrue("peak was $peak, expected headroom", peak < 32_767)
            // 1-2 ms attack: the very first sample must be silent (no DC pop).
            assertEquals(0, clip[0].toInt())
        }
    }

    @Test
    fun `clips decay instead of ringing for the whole buffer`() {
        for (clip in listOf(GameSoundSynth.arrowTick(), GameSoundSynth.beatHit())) {
            val firstHalf = clip.take(clip.size / 2).maxOf { kotlin.math.abs(it.toInt()) }
            val lastSample = kotlin.math.abs(clip.last().toInt())
            assertTrue("last sample $lastSample should be quieter than $firstHalf", lastSample < firstHalf)
        }
    }

    @Test
    fun `synthesis is deterministic`() {
        assertArrayEquals(GameSoundSynth.arrowTick(), GameSoundSynth.arrowTick())
        assertArrayEquals(GameSoundSynth.beatHit(), GameSoundSynth.beatHit())
    }

    @Test
    fun `different arrow pitches produce different waveforms`() {
        val low = GameSoundSynth.arrowTick(660.0)
        val high = GameSoundSynth.arrowTick(1660.0)
        assertFalse(low.contentEquals(high))
        assertEquals(low.size, high.size)
        assertTrue(low.maxOf { kotlin.math.abs(it.toInt()) } > 3000)
        assertTrue(high.maxOf { kotlin.math.abs(it.toInt()) } > 3000)
    }

    /**
     * The BEAT must read as a kick drum "boom", not a beep: a falling pitch (many
     * zero crossings at the attack, few in the tail), the peak in the attack, and
     * enough length for a tail to be heard.
     */
    @Test
    fun `beat hit is a boom with a falling pitch and a real tail`() {
        val clip = GameSoundSynth.beatHit()
        val quarter = clip.size / 4

        fun crossings(from: Int, to: Int): Int {
            var count = 0
            for (i in from + 1 until to) {
                if ((clip[i - 1] < 0) != (clip[i] < 0)) count++
            }
            return count
        }

        val attack = crossings(0, quarter)
        val tail = crossings(clip.size - quarter, clip.size)
        assertTrue(
            "attack=$attack crossings, tail=$tail — the pitch should sweep downward",
            attack >= tail * 2
        )

        val peakIndex = clip.indices.maxBy { kotlin.math.abs(clip[it].toInt()) }
        assertTrue(
            "peak at sample $peakIndex of ${clip.size} — should land in the attack",
            peakIndex < quarter
        )

        assertTrue(
            "beat clip is only ${clip.size} samples",
            clip.size >= GameSoundSynth.SAMPLE_RATE * 200 / 1000
        )
    }

    @Test
    fun `beat hit is much heavier in the low end than an arrow tick`() {
        // Same-length windows, so the comparison is about spectrum, not length.
        val window = GameSoundSynth.SAMPLE_RATE * 40 / 1000
        fun crossingsOf(clip: ShortArray): Int {
            var count = 0
            for (i in 1 until window) {
                if ((clip[i - 1] < 0) != (clip[i] < 0)) count++
            }
            return count
        }

        val beat = crossingsOf(GameSoundSynth.beatHit())
        val arrow = crossingsOf(GameSoundSynth.arrowTick())
        assertTrue("beat=$beat arrow=$arrow — the boom must sit below the tick", beat < arrow)
    }
}
