package com.onsu.game

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.onsu.data.local.entities.GameScoreEntity
import com.onsu.data.models.Track
import com.onsu.data.models.TrackSource
import com.onsu.game.chart.Difficulty
import com.onsu.game.ui.screens.GameSetupScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Setup flow: two-step wizard (song -> difficulty), search hidden behind a small
 * TOP-LEFT icon like Discover, exactly two source categories, and a leaderboard
 * that follows the chosen song + difficulty.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GameSetupFlowTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun track(id: String, source: TrackSource) = Track(
        id = id,
        title = "Song $id",
        artist = "Artist",
        durationMs = 180_000L,
        genre = "Pop",
        source = source
    )

    private val songs = listOf(
        track("online_1", TrackSource.AUDIUS),
        track("device_1", TrackSource.LOCAL)
    )

    private fun render(
        topScores: List<GameScoreEntity> = emptyList(),
        onSelectSong: (Track) -> Unit = {},
        onSelectDifficulty: (Difficulty) -> Unit = {},
        onStart: () -> Unit = {}
    ) {
        composeRule.setContent {
            var selectedId by remember { mutableStateOf<String?>(null) }
            var difficulty by remember { mutableStateOf(Difficulty.NORMAL) }
            GameSetupScreen(
                songs = songs,
                selectedSongId = selectedId,
                difficulty = difficulty,
                topScores = topScores,
                onSelectSong = { selectedId = it.id; onSelectSong(it) },
                onSelectDifficulty = { difficulty = it; onSelectDifficulty(it) },
                onStart = onStart
            )
        }
    }

    @Test
    fun `step one hides the search field behind a top left icon`() {
        render()

        composeRule.onNodeWithTag("game_open_search").assertExists()
        composeRule.onNodeWithTag("game_song_search").assertDoesNotExist()
        composeRule.onNodeWithTag("game_source_ONLINE").assertExists()
        composeRule.onNodeWithTag("game_source_DEVICE").assertExists()
        composeRule.onNodeWithTag("game_source_ALL").assertDoesNotExist()
        composeRule.onNodeWithTag("game_pick_song_hint").assertExists()
        composeRule.onNodeWithTag("game_start_button").assertDoesNotExist()
    }

    @Test
    fun `top left search icon toggles the search field on step one`() {
        render()

        composeRule.onNodeWithTag("game_open_search").performClick()
        composeRule.onNodeWithTag("game_song_search").assertExists()

        composeRule.onNodeWithTag("game_open_search").performClick()
        composeRule.onNodeWithTag("game_song_search").assertDoesNotExist()
    }

    @Test
    fun `title is the Auditsu brand`() {
        render()
        composeRule.onNodeWithTag("game_title")
            .assertExists()
            .assertTextContains("Auditsu!", substring = true)
    }

    @Test
    fun `online and device chips show disjoint song sets`() {
        render()

        composeRule.onNodeWithTag("game_song_online_1").assertExists()
        composeRule.onNodeWithTag("game_song_device_1").assertDoesNotExist()

        composeRule.onNodeWithTag("game_source_DEVICE").performClick()

        composeRule.onNodeWithTag("game_song_device_1").assertExists()
        composeRule.onNodeWithTag("game_song_online_1").assertDoesNotExist()
    }

    @Test
    fun `choosing a song asks for a difficulty and keeps search hidden`() {
        var selected: Track? = null
        render(onSelectSong = { selected = it })

        composeRule.onNodeWithTag("game_song_online_1").performClick()

        assertEquals("online_1", selected?.id)
        composeRule.onNodeWithTag("game_song_search").assertDoesNotExist()
        composeRule.onNodeWithTag("game_open_search").assertExists()
        composeRule.onNodeWithTag("game_difficulty_prompt").assertExists()
        composeRule.onNodeWithTag("game_selected_song").assertExists()
        composeRule.onNodeWithTag("game_setup_leaderboard").assertExists()
        composeRule.onNodeWithTag("game_start_button").assertIsNotEnabled()
    }

    @Test
    fun `picking a difficulty enables start and starting launches the game once`() {
        var chosenDifficulty: Difficulty? = null
        var starts = 0
        render(
            onSelectDifficulty = { chosenDifficulty = it },
            onStart = { starts++ }
        )

        composeRule.onNodeWithTag("game_song_online_1").performClick()
        composeRule.onNodeWithTag("game_difficulty_EXPERT").performClick()
        assertEquals(Difficulty.EXPERT, chosenDifficulty)

        composeRule.onNodeWithTag("game_start_button").assertIsEnabled().performClick()
        assertEquals(1, starts)
    }

    @Test
    fun `search icon returns to the song picker with the field open`() {
        render()

        composeRule.onNodeWithTag("game_song_online_1").performClick()
        composeRule.onNodeWithTag("game_difficulty_prompt").assertExists()

        composeRule.onNodeWithTag("game_open_search").performClick()

        composeRule.onNodeWithTag("game_song_search").assertExists()
        composeRule.onNodeWithTag("game_difficulty_prompt").assertDoesNotExist()
        composeRule.onNodeWithTag("game_song_online_1").assertExists()
    }

    @Test
    fun `change song button returns to step one without starting`() {
        var starts = 0
        render(onStart = { starts++ })

        composeRule.onNodeWithTag("game_song_online_1").performClick()
        composeRule.onNodeWithTag("game_change_song").performClick()

        composeRule.onNodeWithTag("game_song_search").assertDoesNotExist()
        composeRule.onNodeWithTag("game_difficulty_prompt").assertDoesNotExist()
        assertEquals(0, starts)
    }

    @Test
    fun `no difficulty is preselected and no leaderboard shows until one is picked`() {
        render()

        composeRule.onNodeWithTag("game_song_online_1").performClick()

        // All four segments must start OFF: picking a difficulty is an explicit act.
        listOf("EASY", "NORMAL", "EXPERT", "ASIAN").forEach { tier ->
            composeRule.onNodeWithTag("game_difficulty_$tier").assertIsNotSelected()
        }
        // And no Top 10 for a tier the user has not chosen.
        composeRule.onNodeWithTag("game_setup_leaderboard_title").assertDoesNotExist()
        composeRule.onNodeWithTag("game_start_button").assertIsNotEnabled()
    }

    @Test
    fun `leaderboard title follows the chosen difficulty`() {
        render()

        composeRule.onNodeWithTag("game_song_online_1").performClick()
        composeRule.onNodeWithTag("game_difficulty_NORMAL").performClick()
        composeRule.onNodeWithTag("game_difficulty_NORMAL").assertIsSelected()
        revealLeaderboardTitle()
        composeRule.onNodeWithTag("game_setup_leaderboard_title")
            .assertExists()
            .assertTextContains("Normal", substring = true)

        composeRule.onNodeWithTag("game_difficulty_ASIAN").performClick()
        composeRule.onNodeWithTag("game_difficulty_ASIAN").assertIsSelected()
        revealLeaderboardTitle()
        composeRule.onNodeWithTag("game_setup_leaderboard_title")
            .assertExists()
            .assertTextContains("Asian", substring = true)
    }

    /** The header is a lazy item below the fold on a 320x470 Robolectric display. */
    private fun revealLeaderboardTitle() {
        composeRule.onNodeWithTag("game_setup_leaderboard")
            .performScrollToNode(hasTestTag("game_setup_leaderboard_title"))
    }

    @Test
    fun `song picker exposes pull to refresh like the discover tab`() {
        composeRule.setContent {
            GameSetupScreen(
                songs = songs,
                selectedSongId = null,
                difficulty = Difficulty.NORMAL,
                onSelectSong = {},
                onSelectDifficulty = {},
                onStart = {}
            )
        }

        composeRule.onNodeWithTag("game_pull_to_refresh").assertExists()
        composeRule.onNodeWithTag("game_song_list").assertExists()
    }

    @Test
    fun `empty song list is still pull to refreshable`() {
        composeRule.setContent {
            GameSetupScreen(
                songs = emptyList(),
                selectedSongId = null,
                difficulty = Difficulty.NORMAL,
                onSelectSong = {},
                onSelectDifficulty = {},
                onStart = {}
            )
        }

        // The gesture container must exist even with no rows, or the user has no way
        // to reload suggestions after an offline start.
        composeRule.onNodeWithTag("game_pull_to_refresh").assertExists()
        composeRule.onNodeWithTag("game_song_list").assertDoesNotExist()
    }

    @Test
    fun `entering from now playing lands straight on the difficulty step`() {
        composeRule.setContent {
            var difficulty by remember { mutableStateOf(Difficulty.NORMAL) }
            GameSetupScreen(
                songs = songs,
                selectedSongId = "online_1",
                difficulty = difficulty,
                startAtDifficulty = true,
                onSelectSong = {},
                onSelectDifficulty = { difficulty = it },
                onStart = {}
            )
        }

        // Song already chosen: no list, straight to the difficulty prompt.
        composeRule.onNodeWithTag("game_song_list").assertDoesNotExist()
        composeRule.onNodeWithTag("game_selected_song").assertExists()
        composeRule.onNodeWithTag("game_difficulty_prompt").assertExists()
        composeRule.onNodeWithTag("game_start_button").assertIsNotEnabled()

        composeRule.onNodeWithTag("game_difficulty_EASY").performClick()
        composeRule.onNodeWithTag("game_start_button").assertIsEnabled()
    }

    @Test
    fun `without the shortcut flag the picker still starts on the song list`() {
        render()
        composeRule.onNodeWithTag("game_song_list").assertExists()
        composeRule.onNodeWithTag("game_difficulty_prompt").assertDoesNotExist()
    }
}
