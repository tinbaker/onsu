package com.onsu.game

import com.onsu.data.models.Track
import com.onsu.data.models.TrackSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The game picker used to receive only `localMusicList + recommendationPool`, so
 * online songs vanished whenever the async catalog fetch came back empty. These
 * tests pin the merge rules that keep Discover songs selectable.
 */
class GameSongPoolTest {

    private fun track(
        id: String,
        source: TrackSource,
        playable: Boolean = true,
        title: String = "Song $id"
    ) = Track(
        id = id,
        title = title,
        artist = "Artist",
        durationMs = 180_000L,
        genre = "Pop",
        source = source,
        isPlayable = playable
    )

    @Test
    fun `discover queue songs are offered even when the online catalog is empty`() {
        val discover = track("discover_1", TrackSource.AUDIUS)
        val local = track("local_1", TrackSource.LOCAL)

        val pool = GameSongPool.build(
            discoverQueue = listOf(discover),
            onlineCatalog = emptyList(),
            downloaded = emptyList(),
            liked = emptyList(),
            local = listOf(local)
        )

        assertEquals(listOf("discover_1", "local_1"), pool.map { it.id })
        assertTrue(GameSongPool.hasOnline(pool))
    }

    @Test
    fun `online catalog songs are merged in and duplicates keep the first copy`() {
        val online = track("jam_1", TrackSource.JAMENDO)
        val duplicate = track("jam_1", TrackSource.JAMENDO, title = "Duplicate")
        val likedCopy = track("jam_1", TrackSource.JAMENDO, title = "Liked copy")

        val pool = GameSongPool.build(
            discoverQueue = listOf(online),
            onlineCatalog = listOf(duplicate),
            downloaded = emptyList(),
            liked = listOf(likedCopy),
            local = emptyList()
        )

        assertEquals(1, pool.size)
        assertEquals("Song jam_1", pool.single().title)
    }

    @Test
    fun `unplayable tracks never reach the picker`() {
        val broken = track("broken", TrackSource.LOCAL, playable = false)
        val ok = track("ok", TrackSource.AUDIUS)

        val pool = GameSongPool.build(
            discoverQueue = emptyList(),
            onlineCatalog = listOf(ok),
            downloaded = emptyList(),
            liked = emptyList(),
            local = listOf(broken)
        )

        assertEquals(listOf("ok"), pool.map { it.id })
    }

    @Test
    fun `hasOnline is false for a device-only pool`() {
        val pool = listOf(track("local_1", TrackSource.LOCAL))
        assertFalse(GameSongPool.hasOnline(pool))
        assertTrue(GameSongPool.hasOnline(pool + track("aud_1", TrackSource.AUDIUS)))
    }

    @Test
    fun `a refresh seed reshuffles the online half and keeps device files last`() {
        val online = (1..12).map { track("o$it", TrackSource.AUDIUS) }
        val device = (1..3).map { track("l$it", TrackSource.LOCAL) }

        fun build(seed: Int) = GameSongPool.build(
            discoverQueue = emptyList(),
            onlineCatalog = online,
            downloaded = emptyList(),
            liked = emptyList(),
            local = device,
            shuffleSeed = seed
        )

        val natural = build(0)
        val refreshed = build(7)

        // Same songs, different order: a reload must never lose a track.
        assertEquals(natural.map { it.id }.toSet(), refreshed.map { it.id }.toSet())
        assertNotEquals(natural.map { it.id }, refreshed.map { it.id })

        // Device audio stays grouped at the end, in scan order.
        assertEquals(listOf("l1", "l2", "l3"), refreshed.takeLast(3).map { it.id })

        // Deterministic: the same seed always yields the same order.
        assertEquals(refreshed.map { it.id }, build(7).map { it.id })
    }

    @Test
    fun `seed zero keeps the original order`() {
        val online = (1..6).map { track("o$it", TrackSource.AUDIUS) }
        val pool = GameSongPool.build(
            discoverQueue = listOf(online[0]),
            onlineCatalog = online,
            downloaded = emptyList(),
            liked = emptyList(),
            local = emptyList(),
            shuffleSeed = 0
        )
        assertEquals(online.map { it.id }, pool.map { it.id })
    }

    @Test
    fun `a song chosen outside the picker is prepended when missing`() {
        val pool = listOf(track("o1", TrackSource.AUDIUS), track("o2", TrackSource.AUDIUS))
        // Playing from a playlist: the track is in neither the catalog nor Discover.
        val fromPlaylist = track("pl_1", TrackSource.AUDIUS)

        val withSelection = GameSongPool.ensureSelectable(pool, fromPlaylist)
        assertEquals(listOf("pl_1", "o1", "o2"), withSelection.map { it.id })

        // Already present: the pool is returned untouched (no duplicate row).
        assertEquals(pool.map { it.id }, GameSongPool.ensureSelectable(pool, pool[1]).map { it.id })
        assertEquals(pool.map { it.id }, GameSongPool.ensureSelectable(pool, null).map { it.id })
    }
}
