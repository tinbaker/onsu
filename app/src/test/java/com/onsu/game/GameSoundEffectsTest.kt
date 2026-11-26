package com.onsu.game

import com.onsu.game.audio.GameSoundEffects
import com.onsu.game.engine.Grade
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The real player must never take down gameplay, even on an audio stack where
 * AudioTrack cannot be initialised (Robolectric is exactly such a stack). The
 * wiring itself is asserted separately in [GameSoundWiringTest] with a fake.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GameSoundEffectsTest {

    @Test
    fun `every effect can be emitted without throwing`() {
        val player = GameSoundEffects()
        for (direction in 0..7) player.playArrow(direction)
        for (grade in listOf<Grade?>(
            Grade.PERFECT, Grade.GREAT, Grade.COOL, Grade.BAD, Grade.MISS, null
        )) {
            player.playBeat(grade)
        }
        player.release()
    }

    @Test
    fun `playing after release stays safe`() {
        val player = GameSoundEffects()
        player.release()
        player.playArrow(0)
        player.playBeat(Grade.PERFECT)
    }

    @Test
    fun `out of range directions are clamped`() {
        val player = GameSoundEffects()
        player.playArrow(-5)
        player.playArrow(99)
        player.release()
    }
}
