package com.onsu.game.chart

/**
 * Audition-mode difficulty tiers.
 *
 * All numeric tuning lives ONLY in [spec]. `slotMs` and `arrowsPerPhrase` are also
 * written into the persisted chart header, so a chart never changes after it has been
 * generated. Changing the generator algorithm itself requires a CHART_VERSION bump.
 */
enum class Difficulty {
    EASY, NORMAL, EXPERT, ASIAN
}

/** Judgment windows are half-widths in milliseconds around the beat target. */
data class DifficultySpec(
    val slotMs: Int,
    val arrowsPerPhrase: Int,
    val directions: Int,
    val reverseChance: Float,
    val perfectWindowMs: Int,
    val greatWindowMs: Int,
    val coolWindowMs: Int
) {
    init {
        require(slotMs > 0) { "slotMs must be positive" }
        require(arrowsPerPhrase > 0) { "arrowsPerPhrase must be positive" }
        require(directions == 4 || directions == 8) { "directions must be 4 or 8" }
        require(reverseChance in 0f..1f) { "reverseChance must be within 0..1" }
        require(perfectWindowMs <= greatWindowMs && greatWindowMs <= coolWindowMs) {
            "judgment windows must be ordered Perfect <= Great <= Cool"
        }
    }

    /**
     * Direction codes go clockwise from Up: 0=Up, 1=UpRight, 2=Right, 3=DownRight,
     * 4=Down, 5=DownLeft, 6=Left, 7=UpLeft. 4-dir uses cardinals only; 8-dir adds diagonals.
     */
    val directionPool: IntArray
        get() = if (directions == 8) {
            intArrayOf(0, 1, 2, 3, 4, 5, 6, 7)
        } else {
            intArrayOf(0, 2, 4, 6)
        }
}

val Difficulty.spec: DifficultySpec
    get() = when (this) {
        // v4 (2026-11-13). All four tiers still share the SAME ±45/100/170 ms
        // judgment windows; difficulty comes from phrase pace, arrow count,
        // direction count and reverse-arrow chance. EXPERT now gets reverse arrows
        // too — with a 4-direction pad their opposite is always another cardinal,
        // so `Arrow.requiredDirection` stays answerable.
        Difficulty.EASY -> DifficultySpec(
            slotMs = 5000, arrowsPerPhrase = 4, directions = 4, reverseChance = 0f,
            perfectWindowMs = 45, greatWindowMs = 100, coolWindowMs = 170
        )
        Difficulty.NORMAL -> DifficultySpec(
            slotMs = 5000, arrowsPerPhrase = 5, directions = 4, reverseChance = 0f,
            perfectWindowMs = 45, greatWindowMs = 100, coolWindowMs = 170
        )
        Difficulty.EXPERT -> DifficultySpec(
            slotMs = 4000, arrowsPerPhrase = 7, directions = 4, reverseChance = 0.10f,
            perfectWindowMs = 45, greatWindowMs = 100, coolWindowMs = 170
        )
        Difficulty.ASIAN -> DifficultySpec(
            // Hardest via 8 directions + 30% reverse arrows, at the same pace
            // as expert (4000 ms). The windows are identical on every tier.
            slotMs = 4000, arrowsPerPhrase = 7, directions = 8, reverseChance = 0.30f,
            perfectWindowMs = 45, greatWindowMs = 100, coolWindowMs = 170
        )
    }
