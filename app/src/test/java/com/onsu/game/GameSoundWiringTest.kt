package com.onsu.game

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.onsu.game.audio.GameSoundPlayer
import com.onsu.game.chart.Arrow
import com.onsu.game.chart.Difficulty
import com.onsu.game.chart.GameChart
import com.onsu.game.chart.Phrase
import com.onsu.game.engine.Grade
import com.onsu.game.haptics.GameHaptics
import com.onsu.game.timing.FrameSource
import com.onsu.game.ui.screens.GamePlayScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies the SFX hook is actually reached from a real gameplay press, using a
 * fake player and a no-op frame source (so no live Choreographer loop is needed).
 * This also re-checks the disabled -> enabled pointer-input fix in the full screen.
 */
/**
 * The gameplay screen needs a modern portrait viewport: Robolectric's 320x470dp
 * default is shorter than any supported phone and squeezes the weighted direction
 * pad to zero height (the beat button then covers it). Test at a Pixel-sized
 * 411x891dp display so `performClick` lands on the real pad/beat nodes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class GameSoundWiringTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class RecordingPlayer : GameSoundPlayer {
        val arrows = mutableListOf<Int>()
        val beats = mutableListOf<Grade?>()
        var released = false
        override fun playArrow(direction: Int) { arrows += direction }
        override fun playBeat(grade: Grade?) { beats += grade }
        override fun release() { released = true }
    }

    private class NoFrameSource : FrameSource {
        override fun postFrame(action: () -> Unit) {}
        override fun cancelFrames() {}
    }

    private class RecordingHaptics : GameHaptics {
        var beats = 0
        override fun beatHit() { beats++ }
    }

    private class TestOwner : LifecycleOwner {
        private val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    @Test
    fun `arrow and beat presses fire their sound effects`() {
        val player = RecordingPlayer()
        // One phrase, one Up arrow, beat target at 4000 ms inside a 5000 ms slot.
        val chart = GameChart(3, 5000, listOf(Phrase(listOf(Arrow(0)), 4000)))

        composeRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides TestOwner()) {
                GamePlayScreen(
                    songTitle = "Test song",
                    difficulty = Difficulty.EASY,
                    chart = chart,
                    songEnded = false,
                    onFinish = {},
                    onPauseAudio = {},
                    onResumeAudio = {},
                    onQuitRequest = {},
                    soundPlayer = player,
                    frameSource = NoFrameSource()
                )
            }
        }

        // The live score HUD is part of the same screen and starts at zero.
        composeRule.onNodeWithTag("game_live_score").assertExists()
        composeRule.onNodeWithTag("game_live_score").assertTextContains("0")

        // The pad starts disabled (IDLE) and only becomes live after machine.start().
        composeRule.onNodeWithTag("game_pad_0").performClick()
        assertEquals(listOf(0), player.arrows)

        // Completing the arrow sequence enables BEAT; its press must also sound.
        composeRule.onNodeWithTag("game_beat_button").performClick()
        assertEquals(1, player.beats.size)
    }

    @Test
    fun `beat press vibrates when the setting is on`() {
        val haptics = RecordingHaptics()
        renderWithHaptics(haptics, enabled = true)

        composeRule.onNodeWithTag("game_pad_0").performClick()
        composeRule.onNodeWithTag("game_beat_button").performClick()

        assertEquals(1, haptics.beats)
    }

    @Test
    fun `beat press stays silent when the setting is off`() {
        val haptics = RecordingHaptics()
        renderWithHaptics(haptics, enabled = false)

        composeRule.onNodeWithTag("game_pad_0").performClick()
        composeRule.onNodeWithTag("game_beat_button").performClick()

        assertEquals(0, haptics.beats)
    }

    private fun renderWithHaptics(haptics: GameHaptics, enabled: Boolean) {
        val chart = GameChart(3, 5000, listOf(Phrase(listOf(Arrow(0)), 4000)))
        composeRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides TestOwner()) {
                GamePlayScreen(
                    songTitle = "Test song",
                    difficulty = Difficulty.EASY,
                    chart = chart,
                    songEnded = false,
                    onFinish = {},
                    onPauseAudio = {},
                    onResumeAudio = {},
                    onQuitRequest = {},
                    soundPlayer = RecordingPlayer(),
                    frameSource = NoFrameSource(),
                    hapticsEnabled = enabled,
                    haptics = haptics
                )
            }
        }
    }
}
