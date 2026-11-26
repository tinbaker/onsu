package com.onsu.game

import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.onsu.game.chart.Difficulty
import com.onsu.game.engine.ScoreSummary
import com.onsu.game.ui.screens.GameResultsScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The result screen must turn the numeric accuracy into the requested letter rank. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class GameResultsRankUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun render(summary: ScoreSummary) {
        composeRule.setContent {
            GameResultsScreen(
                songTitle = "Test song",
                difficulty = Difficulty.NORMAL,
                summary = summary,
                topScores = emptyList(),
                onReplay = {},
                onBack = {}
            )
        }
    }

    private fun assertRank(rank: String, accuracy: Double, hasMiss: Boolean = false) {
        render(ScoreSummary(750_000, accuracy, 8, 10, hasMiss))
        composeRule.onNodeWithTag("game_result_rank")
            .assertExists()
            .assertTextContains(rank)
    }

    @Test
    fun `100 percent accuracy shows SS`() = assertRank("SS", 1.0)

    @Test
    fun `95 percent with no miss shows S`() = assertRank("S", 0.96)

    @Test
    fun `95 percent with a miss drops to A`() = assertRank("A", 0.96, hasMiss = true)

    @Test
    fun `90 percent shows A`() = assertRank("A", 0.90)

    @Test
    fun `80 percent shows B`() = assertRank("B", 0.80)

    @Test
    fun `70 percent shows C`() = assertRank("C", 0.70)

    @Test
    fun `below 70 percent shows D`() = assertRank("D", 0.699)

    @Test
    fun `result card still shows the score`() {
        render(ScoreSummary(1_000_000, 1.0, 10, 10, false))
        composeRule.onNodeWithTag("game_result_card").assertExists()
        composeRule.onNodeWithTag("game_result_rank").assertTextContains("SS")
    }
}
