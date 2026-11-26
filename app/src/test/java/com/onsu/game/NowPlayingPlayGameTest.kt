package com.onsu.game

import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.onsu.data.models.Track
import com.onsu.data.models.TrackSource
import com.onsu.ui.components.NowPlayingSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * "This song is nice — let me play Auditsu! with it." The Now Playing sheet exposes
 * a shortcut that hands the current track to the rhythm game.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class NowPlayingPlayGameTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun track() = Track(
        id = "online_1",
        title = "Nice Song",
        artist = "Artist",
        durationMs = 180_000L,
        genre = "Pop",
        source = TrackSource.AUDIUS
    )

    @Test
    fun `now playing offers a play game shortcut`() {
        var clicks = 0
        composeRule.setContent {
            NowPlayingSheet(
                track = track(),
                isPlaying = true,
                currentPosMs = 0L,
                durationMs = 180_000L,
                playlists = emptyList(),
                onDismiss = {},
                onPlayPause = {},
                onNext = {},
                onPrev = {},
                onSeek = {},
                onToggleLike = {},
                onToggleDownload = {},
                onAddToPlaylist = {},
                onPlayGame = { clicks++ }
            )
        }

        composeRule.onNodeWithTag("now_playing_play_game").assertExists().performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun `shortcut is hidden when no handler is wired`() {
        composeRule.setContent {
            NowPlayingSheet(
                track = track(),
                isPlaying = false,
                currentPosMs = 0L,
                durationMs = 180_000L,
                playlists = emptyList(),
                onDismiss = {},
                onPlayPause = {},
                onNext = {},
                onPrev = {},
                onSeek = {},
                onToggleLike = {},
                onToggleDownload = {},
                onAddToPlaylist = {}
            )
        }

        composeRule.onNodeWithTag("now_playing_play_game").assertDoesNotExist()
    }

    /**
     * Regression: the sheet content used to be taller than the sheet, so this button
     * was measured at ~14dp and its label was clipped to an unreadable sliver.
     */
    @Test
    fun `the play game button keeps a tappable height`() {
        composeRule.setContent {
            NowPlayingSheet(
                track = track(),
                isPlaying = true,
                currentPosMs = 0L,
                durationMs = 180_000L,
                playlists = emptyList(),
                onDismiss = {},
                onPlayPause = {},
                onNext = {},
                onPrev = {},
                onSeek = {},
                onToggleLike = {},
                onToggleDownload = {},
                onAddToPlaylist = {},
                onPlayGame = {}
            )
        }

        val bounds = composeRule.onNodeWithTag("now_playing_play_game").getBoundsInRoot()
        val height = bounds.bottom - bounds.top
        assertTrue("button height was $height, expected at least 48dp", height >= 48.dp)
    }
}
