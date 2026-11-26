package com.onsu.game.engine

/** End-of-run letter grade. Kept language-neutral, so no i18n lookup is needed. */
enum class Rank(val label: String) {
    SS("SS"),
    S("S"),
    A("A"),
    B("B"),
    C("C"),
    D("D")
}

/**
 * Rank thresholds requested for the results screen:
 *
 * | Rank | Condition                      |
 * |------|--------------------------------|
 * | SS   | accuracy == 100%               |
 * | S    | accuracy >= 95% AND no MISS    |
 * | A    | accuracy >= 90%                |
 * | B    | accuracy >= 80%                |
 * | C    | accuracy >= 70%                |
 * | D    | anything else                  |
 *
 * The checks run in that exact order: >=95% WITH a miss falls through to A.
 */
object GameRank {
    fun from(accuracy: Double, hasMiss: Boolean): Rank = when {
        accuracy >= 1.0 -> Rank.SS
        accuracy >= 0.95 && !hasMiss -> Rank.S
        accuracy >= 0.90 -> Rank.A
        accuracy >= 0.80 -> Rank.B
        accuracy >= 0.70 -> Rank.C
        else -> Rank.D
    }

    fun from(summary: ScoreSummary): Rank = from(summary.accuracy, summary.hasMiss)
}
