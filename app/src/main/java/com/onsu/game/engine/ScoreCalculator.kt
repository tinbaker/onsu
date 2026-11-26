package com.onsu.game.engine

import kotlin.math.roundToInt

/**
 * One phrase's outcome.
 *
 * A wrong arrow, an expired arrow or a forfeited beat fails the whole phrase,
 * so [arrowsCompleted] is binary rather than a partial fraction.
 */
data class PhraseOutcome(
    val arrowsCompleted: Boolean,
    val grade: Grade,
    val comboBefore: Int
)

data class ScoreSummary(
    val score: Int,
    val accuracy: Double,
    val maxCombo: Int,
    val phrases: Int,
    /** A MISS on any phrase disqualifies the S rank even at >=95% accuracy. */
    val hasMiss: Boolean = false
)

/**
 * DDR / ScoreV2 style normalization:
 *
 *   r_p = a_p * w_p * (1 + min(comboBefore_p, 10) * 0.1)
 *   R_p = 1 + min(p - 1, 10) * 0.1          (theoretical flawless maximum)
 *   score = round(1_000_000 * sum(r_p) / sum(R_p))
 *
 * A flawless full-combo run gives sum(r) == sum(R), i.e. EXACTLY 1,000,000 for
 * any phrase count (including song-length-dependent counts and early finishes).
 * A lower grade or a broken combo only ever lowers the numerator, so combo can
 * never compensate for a missed judgment.
 */
object ScoreCalculator {
    const val MAX_SCORE = 1_000_000
    const val COMBO_CAP = 10
    const val COMBO_STEP = 0.1

    fun multiplier(comboBefore: Int): Double =
        1.0 + minOf(comboBefore.coerceAtLeast(0), COMBO_CAP) * COMBO_STEP

    /** In a flawless run the combo before 0-based phrase [phraseIndex] equals the index. */
    fun theoreticalMax(phraseIndex: Int): Double = multiplier(phraseIndex)

    /**
     * Cumulative score for the HUD while a run is in progress. Unlike [calculate],
     * the denominator covers the WHOLE chart, so the value climbs from 0 toward
     * 1,000,000 as phrases are judged instead of reporting a relative average.
     * For a flawless full-length run it ends at exactly 1,000,000, matching
     * [calculate] on the same outcomes.
     */
    fun liveScore(outcomes: List<PhraseOutcome>, totalPhrases: Int): Int {
        if (outcomes.isEmpty() || totalPhrases <= 0) return 0
        var earned = 0.0
        for (outcome in outcomes) {
            val arrows = if (outcome.arrowsCompleted) 1.0 else 0.0
            earned += arrows * outcome.grade.weight * multiplier(outcome.comboBefore)
        }
        var possible = 0.0
        for (index in 0 until totalPhrases) possible += theoreticalMax(index)
        return (MAX_SCORE.toDouble() * earned / possible)
            .roundToInt()
            .coerceIn(0, MAX_SCORE)
    }

    fun calculate(outcomes: List<PhraseOutcome>): ScoreSummary {
        if (outcomes.isEmpty()) return ScoreSummary(0, 0.0, 0, 0, false)

        var earned = 0.0
        var possible = 0.0
        var accuracySum = 0.0
        var maxCombo = 0

        outcomes.forEachIndexed { index, outcome ->
            val arrows = if (outcome.arrowsCompleted) 1.0 else 0.0
            val weight = outcome.grade.weight
            earned += arrows * weight * multiplier(outcome.comboBefore)
            accuracySum += arrows * weight
            // Both accumulators receive the same double values in the same order,
            // so a flawless run compares bit-for-bit equal and yields exactly 1,000,000.
            possible += theoreticalMax(index)

            val comboNow = if (outcome.arrowsCompleted && outcome.grade.keepsCombo) {
                outcome.comboBefore + 1
            } else {
                0
            }
            if (comboNow > maxCombo) maxCombo = comboNow
        }

        val score = (MAX_SCORE.toDouble() * earned / possible)
            .roundToInt()
            .coerceIn(0, MAX_SCORE)

        return ScoreSummary(
            score = score,
            accuracy = accuracySum / outcomes.size,
            maxCombo = maxCombo,
            phrases = outcomes.size,
            hasMiss = outcomes.any { it.grade == Grade.MISS }
        )
    }
}
