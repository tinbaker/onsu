package com.onsu.game

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.onsu.ui.components.BeatButton
import com.onsu.ui.components.DirectionPad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Regression coverage for the Audition pad. Every judged input is read at pointer
 * DOWN (see `gameTap`), so these tests must click EVERY direction — including the
 * left/right cells that sit in the middle row of the 3x3 grid — and also exercise
 * a disabled -> enabled transition, which catches a stale `pointerInput` closure.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GameInputTapTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `four direction pad reports every cardinal direction`() {
        val hits = mutableListOf<Int>()
        composeRule.setContent {
            DirectionPad(
                directions = 4,
                enabled = true,
                combo = 0,
                onDirection = { code, _ -> hits += code }
            )
        }

        listOf(0, 2, 4, 6).forEach { code ->
            composeRule.onNodeWithTag("game_pad_$code").performClick()
        }

        assertEquals(listOf(0, 2, 4, 6), hits)
    }

    @Test
    fun `eight direction pad reports all eight directions`() {
        val hits = mutableListOf<Int>()
        composeRule.setContent {
            DirectionPad(
                directions = 8,
                enabled = true,
                combo = 0,
                onDirection = { code, _ -> hits += code }
            )
        }

        (0..7).forEach { code ->
            composeRule.onNodeWithTag("game_pad_$code").performClick()
        }

        assertEquals((0..7).toList(), hits)
    }

    @Test
    fun `pad starts disabled then becomes enabled without losing taps`() {
        var enabled by mutableStateOf(false)
        val hits = mutableListOf<Int>()
        composeRule.setContent {
            DirectionPad(
                directions = 4,
                enabled = enabled,
                combo = 0,
                onDirection = { code, _ -> hits += code }
            )
        }

        composeRule.onNodeWithTag("game_pad_6").performClick()
        assertTrue(hits.isEmpty())

        composeRule.runOnUiThread { enabled = true }
        composeRule.waitForIdle()

        listOf(6, 2).forEach { code ->
            composeRule.onNodeWithTag("game_pad_$code").performClick()
        }
        assertEquals(listOf(6, 2), hits)
    }

    @Test
    fun `beat button reports a single down event and respects enabled`() {
        var enabled by mutableStateOf(false)
        var hits = 0
        composeRule.setContent {
            BeatButton(label = "BEAT", enabled = enabled, onBeat = { hits++ })
        }

        composeRule.onNodeWithTag("game_beat_button").performClick()
        assertEquals(0, hits)

        composeRule.runOnUiThread { enabled = true }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("game_beat_button").performClick()
        assertEquals(1, hits)
    }
}
