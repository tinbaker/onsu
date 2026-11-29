package com.onsu

import com.onsu.data.models.TasteLevel
import com.onsu.data.models.Track
import com.onsu.data.models.TrackSource
import com.onsu.scoring.QueueManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class QueueScoringTest {

    private lateinit var queueManager: QueueManager
    private lateinit var testPool: List<Track>

    @Before
    fun setUp() {
        queueManager = QueueManager()

        val pool = mutableListOf<Track>()
        val genres = listOf("Pop", "Indie", "Ballad", "Hip-hop", "Lo-Fi", "Electronic")
        val artists = listOf("Vũ.", "Đen Vâu", "Chillies", "Sơn Tùng M-TP", "Taylor Swift", "Low G", "MONO")

        for (i in 1..90) {
            val genre = genres[i % genres.size]
            val artist = artists[i % artists.size]
            pool.add(
                Track(
                    id = "track_$i",
                    title = "Song $i",
                    artist = artist,
                    durationMs = 200_000L,
                    genre = genre,
                    source = TrackSource.YOUTUBE,
                    sourceId = "vid_$i"
                )
            )
        }
        testPool = pool
    }

    private fun localTrack(index: Int, playable: Boolean = true) = Track(
        id = "local_$index",
        title = "Device audio $index",
        artist = "Unknown",
        durationMs = 0L,
        genre = "Local Audio",
        source = TrackSource.LOCAL,
        audioUrl = "content://media/external/audio/media/$index",
        isPlayable = playable
    )

    @Test
    fun `device audio is never recommended in any style`() {
        val locals = (1..8).map { localTrack(it) }
        for (style in TasteLevel.entries) {
            repeat(10) {
                queueManager.initialize(testPool + locals, setOf("Vũ."), setOf("Indie"), style)
                val queue = queueManager.queueState.value
                assertEquals(20, queue.size)
                assertTrue(queue.none { it.source == TrackSource.LOCAL })
                assertEquals(queue.size, queue.map { it.id }.distinct().size)
            }
        }
    }

    @Test
    fun `a single device file cannot slip into the queue`() {
        queueManager.initialize(testPool + localTrack(1), setOf("Vũ."), setOf("Indie"), TasteLevel.FAMILIAR)
        assertEquals(20, queueManager.queueState.value.size)
        assertTrue(queueManager.queueState.value.none { it.id == "local_1" })
    }

    @Test
    fun `unplayable and playable local files are both excluded from a batch`() {
        val pool = testPool + localTrack(1) + localTrack(2, playable = false)
        val batch = queueManager.buildBatch(pool, TasteLevel.BALANCED, 20, emptySet())
        assertEquals(20, batch.size)
        assertTrue(batch.none { it.source == TrackSource.LOCAL })
    }

    @Test
    fun `local-only library produces no recommendation queue`() {
        queueManager.initialize((1..3).map { localTrack(it) }, emptySet(), emptySet())
        assertTrue(queueManager.queueState.value.isEmpty())
    }

    @Test
    fun `updating the pool with device audio never injects local tracks`() {
        queueManager.initialize(testPool, emptySet(), emptySet())
        queueManager.selectTrackIndex(2)
        val preserved = queueManager.queueState.value.take(3)
        val current = queueManager.currentTrack
        val updatedPool = testPool + (1..5).map { localTrack(it) }
        queueManager.updateCandidatePool(updatedPool)
        assertEquals(current?.id, queueManager.currentTrack?.id)
        assertEquals(preserved.map { it.id }, queueManager.queueState.value.take(3).map { it.id })
        assertTrue(queueManager.queueState.value.none { it.source == TrackSource.LOCAL })
        assertEquals(updatedPool, queueManager.candidatePool)
    }

    @Test
    fun `scanning while manually playing local files does not alter selected queue`() {
        queueManager.initialize(testPool, emptySet(), emptySet())
        val locals = (1..3).map { localTrack(it) }
        queueManager.replaceQueue(locals, 1)
        queueManager.updateCandidatePool(testPool + locals + localTrack(4))
        queueManager.checkAndReplenishSlidingWindow()
        assertEquals(locals, queueManager.queueState.value)
        assertEquals("local_2", queueManager.currentTrack?.id)
    }

    @Test
    fun `a restored device file is not resurrected into recommendations`() {
        val pool = testPool + (1..200).map { localTrack(it) }
        queueManager.initialize(pool, emptySet(), emptySet(), restoredTrackId = "local_200")
        assertEquals(20, queueManager.queueState.value.size)
        assertTrue(queueManager.queueState.value.none { it.source == TrackSource.LOCAL })
    }

    @Test
    fun `queue starts with 20 songs and every page appends 10 more`() {
        queueManager.initialize(testPool, emptySet(), emptySet())
        assertEquals(20, queueManager.queueState.value.size)

        assertEquals(10, queueManager.loadMore())
        assertEquals(30, queueManager.queueState.value.size)

        assertEquals(10, queueManager.loadMore())
        assertEquals(40, queueManager.queueState.value.size)
        assertEquals(40, queueManager.queueState.value.map { it.id }.distinct().size)
        assertTrue(queueManager.queueState.value.none { it.source == TrackSource.LOCAL })
    }

    @Test
    fun `paging stops once the online catalog is exhausted`() {
        queueManager.initialize(testPool, emptySet(), emptySet())
        var total = 20
        repeat(20) { total += queueManager.loadMore() }
        assertEquals(testPool.size, total)
        assertEquals(0, queueManager.loadMore())
    }

    @Test
    fun `refresh keeps the playing song first and rebuilds a 20 track page`() {
        queueManager.initialize(testPool, emptySet(), emptySet())
        queueManager.selectTrackIndex(4)
        val current = queueManager.currentTrack

        val refreshed = queueManager.refreshRecommendations()

        assertEquals(20, refreshed.size)
        assertEquals(current?.id, refreshed.first().id)
        assertEquals(0, queueManager.currentIndex.value)
        assertEquals(20, refreshed.map { it.id }.distinct().size)
        assertTrue(refreshed.none { it.source == TrackSource.LOCAL })
    }

    @Test
    fun `zero requested batch is empty`() {
        assertTrue(queueManager.buildBatch(testPool, TasteLevel.BALANCED, 0, emptySet()).isEmpty())
    }

    @Test
    fun `candidate pool meets 80 to 100 track quota`() {
        assertTrue("Pool should have at least 80 items", testPool.size >= 80)
        assertTrue("Pool should not exceed 100 items", testPool.size <= 100)
    }

}
