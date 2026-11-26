package com.onsu.game

import com.onsu.game.engine.Grade
import com.onsu.game.engine.PhraseOutcome
import com.onsu.game.engine.ScoreCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoreCalculatorTest {

    private fun flawless(n: Int): List<PhraseOutcome> =
        List(n) { i -> PhraseOutcome(arrowsCompleted = true, grade = Grade.PERFECT, comboBefore = i) }

    @Test
    fun flawlessRunIsExactlyOneMillionForEveryChartLength() {
        for (n in listOf(1, 2, 3, 12, 24, 100, 181, 240)) {
            val summary = ScoreCalculator.calculate(flawless(n))
            assertEquals("flawless N=$n", ScoreCalculator.MAX_SCORE, summary.score)
            assertEquals(n, summary.phrases)
            assertEquals(n, summary.maxCombo)
            assertEquals(1.0, summary.accuracy, 0.0)
        }
    }

    @Test
    fun allMissScoresZero() {
        val outcomes = List(50) { PhraseOutcome(false, Grade.MISS, 0) }
        val summary = ScoreCalculator.calculate(outcomes)
        assertEquals(0, summary.score)
        assertEquals(0.0, summary.accuracy, 0.0)
        assertEquals(0, summary.maxCombo)
        assertEquals(50, summary.phrases)
    }

    @Test
    fun workedExampleFromPlanGives569697() {
        // N=3: sumR = 1.0 + 1.1 + 1.2 = 3.3
        // PERFECT, GREAT, then a wrong arrow -> sum r = 1.0 + 0.88 + 0 = 1.88
        val outcomes = listOf(
            PhraseOutcome(true, Grade.PERFECT, 0),
            PhraseOutcome(true, Grade.GREAT, 1),
            PhraseOutcome(false, Grade.MISS, 2)
        )
        assertEquals(569_697, ScoreCalculator.calculate(outcomes).score)
    }

    @Test
    fun scoreIsStrictlyMonotonicInGrade() {
        val grades = listOf(Grade.PERFECT, Grade.GREAT, Grade.COOL, Grade.BAD, Grade.MISS)
        val scores = grades.map { grade ->
            ScoreCalculator.calculate(List(10) { i -> PhraseOutcome(true, grade, i) }).score
        }
        assertEquals(ScoreCalculator.MAX_SCORE, scores[0])
        for (i in 1 until scores.size) {
            assertTrue("$scores", scores[i] < scores[i - 1])
        }
    }

    @Test
    fun brokenComboAlwaysLowersScore() {
        val full = ScoreCalculator.calculate(flawless(12)).score
        val noCombo = ScoreCalculator.calculate(
            List(12) { PhraseOutcome(true, Grade.PERFECT, 0) }
        ).score
        val oneBreak = ScoreCalculator.calculate(
            List(12) { i -> PhraseOutcome(true, Grade.PERFECT, if (i < 6) i else i - 6) }
        ).score
        assertEquals(ScoreCalculator.MAX_SCORE, full)
        assertTrue("$oneBreak < $full", oneBreak < full)
        assertTrue("$noCombo < $oneBreak", noCombo < oneBreak)
    }

    @Test
    fun aSingleLowerGradeAlwaysLowersTheTotal() {
        // With realistic (unbroken) combo values, replacing any one PERFECT with a
        // lower grade strictly reduces the numerator while the denominator is fixed.
        val flawlessScore = ScoreCalculator.calculate(flawless(12)).score
        for (grade in listOf(Grade.GREAT, Grade.COOL, Grade.BAD, Grade.MISS)) {
            val outcomes = flawless(12).toMutableList()
            outcomes[5] = PhraseOutcome(true, grade, 5)
            assertTrue("$grade must lower the score", ScoreCalculator.calculate(outcomes).score < flawlessScore)
        }
    }

    @Test
    fun scoreNeverExceedsOneMillionEvenWithAbsurdComboValues() {
        val absurd = List(30) { PhraseOutcome(true, Grade.PERFECT, 1_000_000) }
        assertTrue(ScoreCalculator.calculate(absurd).score <= ScoreCalculator.MAX_SCORE)
        assertEquals(ScoreCalculator.MAX_SCORE, ScoreCalculator.calculate(absurd).score)
    }

    @Test
    fun earlySongEndNormalizesOverCompletedPhrasesOnly() {
        // A run cut short after 3 flawless phrases still scores exactly 1,000,000,
        // because the denominator is built from the outcomes that actually exist.
        assertEquals(ScoreCalculator.MAX_SCORE, ScoreCalculator.calculate(flawless(3)).score)
        assertEquals(3, ScoreCalculator.calculate(flawless(3)).phrases)
    }

    @Test
    fun accuracyIsMeanOfArrowCompletionTimesGradeWeight() {
        val outcomes = listOf(
            PhraseOutcome(true, Grade.PERFECT, 0),
            PhraseOutcome(true, Grade.GREAT, 1),
            PhraseOutcome(false, Grade.MISS, 0)
        )
        val summary = ScoreCalculator.calculate(outcomes)
        assertEquals(0.6, summary.accuracy, 1e-9)
        assertEquals(2, summary.maxCombo)
        assertEquals(3, summary.phrases)
    }

    @Test
    fun badStillEarnsPointsButResetsCombo() {
        val outcomes = listOf(
            PhraseOutcome(true, Grade.PERFECT, 0),
            PhraseOutcome(true, Grade.PERFECT, 1),
            PhraseOutcome(true, Grade.BAD, 2),
            PhraseOutcome(true, Grade.PERFECT, 0)
        )
        val summary = ScoreCalculator.calculate(outcomes)
        assertTrue(summary.score > 0)
        assertTrue(summary.score < ScoreCalculator.MAX_SCORE)
        assertEquals(2, summary.maxCombo)
    }

    @Test
    fun emptyRunIsAllZero() {
        val summary = ScoreCalculator.calculate(emptyList())
        assertEquals(0, summary.score)
        assertEquals(0.0, summary.accuracy, 0.0)
        assertEquals(0, summary.maxCombo)
        assertEquals(0, summary.phrases)
    }

    @Test
    fun comboMultiplierCapsAtTenAndClampsNegatives() {
        assertEquals(1.0, ScoreCalculator.multiplier(0), 1e-9)
        assertEquals(1.5, ScoreCalculator.multiplier(5), 1e-9)
        assertEquals(2.0, ScoreCalculator.multiplier(10), 1e-9)
        assertEquals(2.0, ScoreCalculator.multiplier(11), 1e-9)
        assertEquals(2.0, ScoreCalculator.multiplier(10_000), 1e-9)
        assertEquals(1.0, ScoreCalculator.multiplier(-7), 1e-9)
        assertEquals(1.0, ScoreCalculator.theoreticalMax(0), 1e-9)
        assertEquals(2.0, ScoreCalculator.theoreticalMax(50), 1e-9)
    }
}
