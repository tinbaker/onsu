package com.onsu.player

import com.onsu.data.models.Track
import com.onsu.data.models.TrackSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pre-warm decides which upcoming tracks get their stream URL resolved in the
 * background. Its three guards each prevent a specific real bug, so they are pinned
 * down here. Plain JVM test: [PreWarmPolicy] touches no Android API and no player.
 */
class PreWarmPolicyTest {

    private fun yt(id: String, url: String = "") = Track(
        id = id,
        title = id,
        artist = "artist",
        genre = "pop",
        durationMs = 180_000L,
        source = TrackSource.YOUTUBE,
        sourceId = id.removePrefix("yt_"),
        audioUrl = url
    )

    private fun local(id: String) = Track(
        id = id,
        title = id,
        artist = "artist",
        genre = "pop",
        durationMs = 180_000L,
        source = TrackSource.LOCAL,
        audioUrl = "content://media/" + id
    )

    @Test
    fun `picks the next unresolved YouTube tracks`() {
        val queue = listOf(
            yt("a", "https://stream/a"),
            yt("b"),
            yt("c"),
            yt("d")
        )

        val targets = PreWarmPolicy.targets(queue, currentIndex = 0, count = 2)

        assertEquals(listOf("b", "c"), targets.map { it.id })
    }

    /**
     * The current track having no URL means `playTracks` is already resolving it.
     * Warming it here too would fire two `/player` requests for the same videoId.
     */
    @Test
    fun `does nothing while the current track is still unresolved`() {
        val queue = listOf(yt("a"), yt("b"), yt("c"))

        assertTrue(PreWarmPolicy.targets(queue, currentIndex = 0, count = 2).isEmpty())
    }

    @Test
    fun `skips tracks that already have a url`() {
        val queue = listOf(
            yt("a", "https://stream/a"),
            yt("b", "https://stream/b"),
            yt("c"),
            yt("d")
        )

        val targets = PreWarmPolicy.targets(queue, currentIndex = 0, count = 2)

        // "b" is already resolved, so only "c" and "d" remain.
        assertEquals(listOf("c", "d"), targets.map { it.id })
    }

    @Test
    fun `skips local files because they need no resolving`() {
        val queue = listOf(
            yt("a", "https://stream/a"),
            local("b"),
            yt("c")
        )

        val targets = PreWarmPolicy.targets(queue, currentIndex = 0, count = 2)

        assertEquals(listOf("c"), targets.map { it.id })
    }

    @Test
    fun `never looks backwards`() {
        val queue = listOf(yt("a"), yt("b", "https://stream/b"), yt("c"))

        val targets = PreWarmPolicy.targets(queue, currentIndex = 1, count = 2)

        // "a" is behind us; its URL would expire before we scroll back to it.
        assertEquals(listOf("c"), targets.map { it.id })
    }

    @Test
    fun `stops at the end of the queue`() {
        val queue = listOf(yt("a", "https://stream/a"), yt("b"))

        assertEquals(
            listOf("b"),
            PreWarmPolicy.targets(queue, currentIndex = 0, count = 5).map { it.id }
        )
    }

    @Test
    fun `empty queue and out of range index are safe`() {
        assertTrue(PreWarmPolicy.targets(emptyList(), 0, 2).isEmpty())
        assertTrue(PreWarmPolicy.targets(listOf(yt("a", "u")), 7, 2).isEmpty())
    }

    @Test
    fun `zero count disables pre-warm`() {
        val queue = listOf(yt("a", "https://stream/a"), yt("b"))

        assertTrue(PreWarmPolicy.targets(queue, 0, 0).isEmpty())
    }

    @Test
    fun `negative count is treated as none`() {
        val queue = listOf(yt("a", "https://stream/a"), yt("b"))

        assertTrue(PreWarmPolicy.targets(queue, 0, -1).isEmpty())
    }
}
