package com.onsu

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.onsu.data.local.AppDatabase
import com.onsu.data.local.dao.GameChartDao
import com.onsu.data.local.dao.GameScoreDao
import com.onsu.data.local.entities.GameChartEntity
import com.onsu.data.local.entities.GameScoreEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GameScoreDaoTest {

    private lateinit var database: AppDatabase
    private lateinit var scoreDao: GameScoreDao
    private lateinit var chartDao: GameChartDao

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        scoreDao = database.gameScoreDao()
        chartDao = database.gameChartDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun score(
        value: Int,
        playedAt: Long = 1L,
        songId: String = "song_a",
        difficulty: String = "ASIAN",
        chartVersion: Int = 1,
        playerName: String = "Tester"
    ) = GameScoreEntity(
        songId = songId,
        difficulty = difficulty,
        chartVersion = chartVersion,
        score = value,
        accuracy = 0.9,
        maxCombo = 10,
        playerName = playerName,
        playedAt = playedAt
    )

    @Test
    fun `topScores keeps exactly ten rows ordered by score desc`() = runTest {
        repeat(12) { i -> scoreDao.insertScore(score(value = (i + 1) * 1000, playedAt = 100L + i)) }

        assertEquals(12, scoreDao.countAll())
        val top = scoreDao.topScoresOnce("song_a", "ASIAN", 1)
        assertEquals(10, top.size)
        assertEquals(12_000, top.first().score)
        assertEquals(3_000, top.last().score)
        assertEquals((12 downTo 3).map { it * 1000 }, top.map { it.score })
    }

    @Test
    fun `equal scores are ordered by playedAt ascending`() = runTest {
        scoreDao.insertScore(score(value = 1000, playedAt = 50L, playerName = "Later"))
        scoreDao.insertScore(score(value = 1000, playedAt = 10L, playerName = "Earlier"))
        scoreDao.insertScore(score(value = 1000, playedAt = 30L, playerName = "Middle"))

        val top = scoreDao.topScoresOnce("song_a", "ASIAN", 1)
        assertEquals(listOf(10L, 30L, 50L), top.map { it.playedAt })
        assertEquals("Earlier", top.first().playerName)
    }

    @Test
    fun `leaderboard is scoped to song difficulty and chart version`() = runTest {
        scoreDao.insertScore(score(value = 900_000, songId = "song_a", difficulty = "ASIAN"))
        scoreDao.insertScore(score(value = 800_000, songId = "song_b", difficulty = "ASIAN"))
        scoreDao.insertScore(score(value = 700_000, songId = "song_a", difficulty = "EXPERT"))
        scoreDao.insertScore(score(value = 999_000, songId = "song_a", difficulty = "ASIAN", chartVersion = 2))
        scoreDao.insertScore(score(value = 600_000, songId = "song_a", difficulty = "ASIAN", chartVersion = 1))

        assertEquals(5, scoreDao.countAll())
        val current = scoreDao.topScoresOnce("song_a", "ASIAN", 1)
        assertEquals(listOf(900_000, 600_000), current.map { it.score })
        // Old chart versions are retained but never ranked.
        assertEquals(listOf(999_000), scoreDao.topScoresOnce("song_a", "ASIAN", 2).map { it.score })
        assertTrue(scoreDao.topScoresOnce("song_a", "ASIAN", 3).isEmpty())
        assertTrue(scoreDao.topScoresOnce("unplayed_song", "ASIAN", 1).isEmpty())
    }

    @Test
    fun `topScores flow emits the current ranking`() = runTest {
        assertTrue(scoreDao.topScores("song_a", "ASIAN", 1).first().isEmpty())
        scoreDao.insertScore(score(value = 500_000))
        val emitted = scoreDao.topScores("song_a", "ASIAN", 1).first()
        assertEquals(1, emitted.size)
        assertEquals(500_000, emitted.first().score)
    }

    @Test
    fun `score rows keep the player name snapshot`() = runTest {
        scoreDao.insertScore(score(value = 1_000_000, playerName = "Người nghe"))
        scoreDao.insertScore(score(value = 900_000, playerName = "Guest"))
        val top = scoreDao.topScoresOnce("song_a", "ASIAN", 1)
        assertEquals(listOf("Người nghe", "Guest"), top.map { it.playerName })
        assertEquals(1.0, top.first().score.toDouble() / 1_000_000.0, 0.0)
        assertTrue(top.first().id > 0L)
        assertNotEquals(top[0].id, top[1].id)
    }

    @Test
    fun `chart insert with IGNORE never overwrites a stored chart`() = runTest {
        val original = GameChartEntity("song_a", "ASIAN", 1, "v1;1100;1;0@900", createdAt = 1L)
        val insertedId = chartDao.insertChart(original)
        val duplicateId = chartDao.insertChart(original.copy(encodedChart = "DIFFERENT", createdAt = 999L))

        assertNotEquals(insertedId, duplicateId)
        val stored = chartDao.getChart("song_a", "ASIAN", 1)
        assertEquals("v1;1100;1;0@900", stored?.encodedChart)
        assertEquals(1L, stored?.createdAt)
    }

    @Test
    fun `charts are keyed by song difficulty and version`() = runTest {
        chartDao.insertChart(GameChartEntity("song_a", "ASIAN", 1, "ASIAN_V1"))
        chartDao.insertChart(GameChartEntity("song_a", "EXPERT", 1, "EXPERT_V1"))
        chartDao.insertChart(GameChartEntity("song_b", "ASIAN", 1, "SONG_B_V1"))
        chartDao.insertChart(GameChartEntity("song_a", "ASIAN", 2, "ASIAN_V2"))

        assertEquals("ASIAN_V1", chartDao.getChart("song_a", "ASIAN", 1)?.encodedChart)
        assertEquals("EXPERT_V1", chartDao.getChart("song_a", "EXPERT", 1)?.encodedChart)
        assertEquals("SONG_B_V1", chartDao.getChart("song_b", "ASIAN", 1)?.encodedChart)
        assertEquals("ASIAN_V2", chartDao.getChart("song_a", "ASIAN", 2)?.encodedChart)
        assertNull(chartDao.getChart("song_a", "EASY", 1))
        assertNull(chartDao.getChart("song_a", "ASIAN", 3))
    }
}
