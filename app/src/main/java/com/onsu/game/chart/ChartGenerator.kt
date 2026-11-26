package com.onsu.game.chart

/**
 * Deterministic chart generation.
 *
 * The seed is derived ONLY from stable identity (song id + difficulty + chart version).
 * Phrase count is derived from the song duration but is stored in the chart header,
 * so once a chart is persisted it never changes even if file metadata changes later.
 *
 * `slotMs` is a fixed difficulty parameter, NOT derived from the song's BPM.
 */
object ChartGenerator {
    /**
     * v4 (2026-11-13): EXPERT/ASIAN `slotMs` -> 4000 and `reverseChance` ->
     * 0.10f / 0.30f. Both values are baked into the generated chart, and a non-zero
     * reverse chance also changes the PRNG draw sequence, so v3 charts cannot be
     * reused. The version is part of the seed, so ALL four tiers get fresh v4
     * charts; v1/v2/v3 scores remain stored but stop ranking (`topScores` filters
     * by the current version).
     */
    const val CHART_VERSION = 4
    const val MIN_PHRASES = 12
    const val MAX_PHRASES = 240
    const val FALLBACK_PHRASES = 24

    /** Arrows must be finished this long before the beat target. */
    const val ARROW_LEAD_MS = 200

    private const val TARGET_MIN_RATIO = 0.75f
    private const val TARGET_MAX_RATIO = 0.90f

    fun phraseCountFor(durationMs: Long, slotMs: Int): Int {
        require(slotMs > 0) { "slotMs must be positive" }
        if (durationMs <= 0L) return FALLBACK_PHRASES
        return (durationMs / slotMs).toInt().coerceIn(MIN_PHRASES, MAX_PHRASES)
    }

    fun seedFor(songId: String, difficulty: Difficulty, version: Int = CHART_VERSION): Long =
        SeedHash.fnv1a64("$songId|${difficulty.name}|$version")

    fun generate(songId: String, durationMs: Long, difficulty: Difficulty): GameChart {
        val spec = difficulty.spec
        val random = PinnedRandom(seedFor(songId, difficulty))
        val count = phraseCountFor(durationMs, spec.slotMs)
        val minTarget = (spec.slotMs * TARGET_MIN_RATIO).toInt()
        val maxTarget = (spec.slotMs * TARGET_MAX_RATIO).toInt()
        val pool = spec.directionPool

        val phrases = List(count) {
            val arrows = List(spec.arrowsPerPhrase) {
                val direction = pool[random.nextInt(pool.size)]
                val reverse = spec.reverseChance > 0f && random.chance(spec.reverseChance)
                Arrow(direction, reverse)
            }
            Phrase(arrows, random.nextIntInRange(minTarget, maxTarget))
        }
        return GameChart(CHART_VERSION, spec.slotMs, phrases)
    }
}
