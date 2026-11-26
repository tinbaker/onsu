package com.onsu.game

import com.onsu.game.engine.GameRank
import com.onsu.game.engine.Grade
import com.onsu.game.engine.PhraseOutcome
import com.onsu.game.engine.Rank
import com.onsu.game.engine.ScoreCalculator
import com.onsu.game.engine.ScoreSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Live HUD score, miss tracking and the SS/S/A/B/C/D end-of-run rank. */
class GameScoreRankTest {

    private fun flawless(n: Int): List<PhraseOutcome> =
        List(n) { i -> PhraseOutcome(arrowsCompleted = true, grade = Grade.PERFECT, comboBefore = i) }

    @Test
    fun `live score is zero before any phrase is judged`() {
        assertEquals(0, ScoreCalculator.liveScore(emptyList(), 40))
        assertEquals(0, ScoreCalculator.liveScore(flawless(3), 0))
    }

    @Test
    fun `live score climbs with every judged phrase`() {
        val outcomes = flawless(10)
        val scores = (0..10).map { ScoreCalculator.liveScore(outcomes.take(it), 10) }
        assertEquals(0, scores.first())
        for (i in 1..10) {
            assertTrue("score[$i]=${scores[i]} must exceed score[${i - 1}]=${scores[i - 1]}",
                scores[i] > scores[i - 1])
        }
    }

    @Test
    fun `flawless full run ends at exactly one million in the HUD and results`() {
        for (n in listOf(1, 3, 12, 40, 50, 100)) {
            val outcomes = flawless(n)
            assertEquals("live N=$n", ScoreCalculator.MAX_SCORE, ScoreCalculator.liveScore(outcomes, n))
            assertEquals("final N=$n", ScoreCalculator.MAX_SCORE, ScoreCalculator.calculate(outcomes).score)
        }
    }

    @Test
    fun `live score never exceeds one million`() {
        assertEquals(
            ScoreCalculator.MAX_SCORE,
            ScoreCalculator.liveScore(flawless(20), 10)
        )
    }

    @Test
    fun `a miss earns no live points`() {
        val clean = flawless(2)
        val withMiss = clean + PhraseOutcome(false, Grade.MISS, 2)
        val cleanScore = ScoreCalculator.liveScore(clean, 10)
        val missScore = ScoreCalculator.liveScore(withMiss, 10)
        assertEquals("a MISS earns no points", cleanScore, missScore)
        assertTrue(cleanScore > 0)
    }

    @Test
    fun `summary tracks whether any phrase was a miss`() {
        assertFalse(ScoreCalculator.calculate(flawless(10)).hasMiss)
        assertFalse(ScoreCalculator.calculate(emptyList()).hasMiss)
        assertTrue(
            ScoreCalculator.calculate(flawless(2) + PhraseOutcome(false, Grade.MISS, 2)).hasMiss
        )
        // A BAD judgement is not a MISS.
        assertFalse(
            ScoreCalculator.calculate(listOf(PhraseOutcome(true, Grade.BAD, 0))).hasMiss
        )
    }

    @Test
    fun `rank thresholds match the requested table`() {
        assertEquals(Rank.SS, GameRank.from(1.0, false))
        assertEquals(Rank.SS, GameRank.from(1.0, true)) // SS wins on 100%
        assertEquals(Rank.S, GameRank.from(0.95, false))
        assertEquals(Rank.S, GameRank.from(0.99, false))
        assertEquals(Rank.A, GameRank.from(0.95, true)) // >=95% WITH a miss drops to A
        assertEquals(Rank.A, GameRank.from(0.90, true))
        assertEquals(Rank.B, GameRank.from(0.80, true))
        assertEquals(Rank.C, GameRank.from(0.70, true))
        assertEquals(Rank.D, GameRank.from(0.699, true))
        assertEquals(Rank.D, GameRank.from(0.0, false))
    }

    @Test
    fun `rank from summary uses its accuracy and miss flag`() {
        assertEquals(
            Rank.SS,
            GameRank.from(ScoreSummary(1_000_000, 1.0, 10, 10, false))
        )
        assertEquals(
            Rank.A,
            GameRank.from(ScoreSummary(800_000, 0.96, 8, 10, true))
        )
    }
}
