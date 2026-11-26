package com.onsu.game.chart

import android.content.Context
import android.util.Log
import com.onsu.data.local.AppDatabase
import com.onsu.data.local.entities.GameChartEntity
import com.onsu.data.local.entities.GameScoreEntity
import kotlinx.coroutines.flow.Flow

/**
 * Owns the "generate once, persist forever" chart rule and the device-wide leaderboard.
 *
 * A chart is a pure function of `(songId, difficulty, CHART_VERSION)`, so the first
 * generation is written to Room and every later play reads that exact row back.
 * `durationMs` is therefore only consulted on the very first play of a key — if the
 * file metadata changes later, the stored chart (and hence every local score) stays
 * comparable.
 */
class ChartRepository(context: Context) {

    private val db = AppDatabase.getInstance(context.applicationContext)
    private val chartDao = db.gameChartDao()
    private val scoreDao = db.gameScoreDao()

    /**
     * Read the stored chart, or generate + insert it. `insertChart` uses IGNORE, so two
     * concurrent first plays of the same key are safe: both generate a byte-identical
     * chart and the loser's insert is discarded. We then re-read the winning row.
     */
    suspend fun getOrCreate(
        songId: String,
        durationMs: Long,
        difficulty: Difficulty
    ): GameChart {
        val version = ChartGenerator.CHART_VERSION
        val key = difficulty.name

        chartDao.getChart(songId, key, version)?.let { stored ->
            return decodeStored(stored.encodedChart, songId, durationMs, difficulty)
        }

        val generated = ChartGenerator.generate(songId, durationMs, difficulty)
        chartDao.insertChart(
            GameChartEntity(
                songId = songId,
                difficulty = key,
                chartVersion = version,
                encodedChart = generated.encode()
            )
        )
        // Prefer the persisted row so every player sees the identical chart, even in
        // the (theoretical) case where an older app version already stored one.
        return chartDao.getChart(songId, key, version)
            ?.let { decodeStored(it.encodedChart, songId, durationMs, difficulty) }
            ?: generated
    }

    private fun decodeStored(
        raw: String,
        songId: String,
        durationMs: Long,
        difficulty: Difficulty
    ): GameChart = runCatching { GameChart.decode(raw) }
        .onFailure { error ->
            Log.e(TAG, "Corrupt stored chart for $songId/$difficulty; regenerating", error)
        }
        .getOrElse { ChartGenerator.generate(songId, durationMs, difficulty) }

    fun topScores(
        songId: String,
        difficulty: Difficulty,
        version: Int = ChartGenerator.CHART_VERSION
    ): Flow<List<GameScoreEntity>> = scoreDao.topScores(songId, difficulty.name, version)

    suspend fun saveScore(score: GameScoreEntity): Long = scoreDao.insertScore(score)

    private companion object {
        const val TAG = "ChartRepository"
    }
}
