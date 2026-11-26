package com.onsu.game.engine

import com.onsu.game.chart.Arrow
import com.onsu.game.chart.ChartGenerator
import com.onsu.game.chart.DifficultySpec
import com.onsu.game.chart.GameChart
import com.onsu.game.chart.Phrase

/**
 * Phrase state machine:
 *
 * ```
 * IDLE -> ARROWS -> BEAT_SWEEP -> PHRASE_RESULT -> (next slot) ARROWS -> ... -> FINISHED
 *           |            |                              ^
 *           +-- wrong / expired / no space -> MISS -----+
 * ```
 *
 * Pure Kotlin, no Android types, so the whole run is unit-testable.
 *
 * **Time contract:** every `elapsedMs` argument is ABSOLUTE elapsed game time in
 * milliseconds measured from [start], already adjusted for pause by the caller.
 * Phrase `i` occupies `[i * slotMs, (i + 1) * slotMs)`. Keeping slot boundaries on
 * an absolute grid makes the machine independent of frame rate, and makes resume a
 * simple clock re-anchor (`anchorNs = now - frozenElapsedMs`) in `GameClock`.
 *
 * Design assumption (easy to change): a single wrong arrow fails the whole phrase,
 * forfeits its remaining arrows AND its beat input, and resets the combo. This is
 * faithful to Audition's "MISS loses the move".
 */
enum class GamePhase {
    IDLE,
    ARROWS,
    BEAT_SWEEP,
    PHRASE_RESULT,
    PAUSED,
    FINISHED
}

enum class ArrowResult {
    /** Correct arrow, more arrows still expected. */
    ACCEPTED,

    /** Correct final arrow; the beat bar is now actionable. */
    COMPLETED,

    /** Wrong direction / out-of-order arrow; the phrase is forfeited. */
    WRONG,

    /** Arrow arrived after `targetOffsetMs - ARROW_LEAD_MS`; phrase is forfeited. */
    EXPIRED,

    /** Input was ignored (not in ARROWS phase, or the slot already ended). */
    IGNORED
}

/** Immutable view for the UI. Rebuilt on each frame from the machine's live fields. */
data class GameSnapshot(
    val phase: GamePhase,
    val phraseIndex: Int,
    val phraseCount: Int,
    val arrows: List<Arrow>,
    val nextArrowIndex: Int,
    val combo: Int,
    val maxCombo: Int,
    val lastGrade: Grade?,
    val slotMs: Int,
    val targetOffsetMs: Int,
    val arrowDeadlineOffsetMs: Int,
    val beatEnabled: Boolean,
    val completedPhrases: Int
)

class GameStateMachine(
    val chart: GameChart,
    val spec: DifficultySpec,
    val inputOffsetMs: Int = 0
) {
    var phase: GamePhase = GamePhase.IDLE
        private set
    var phraseIndex: Int = 0
        private set
    var nextArrowIndex: Int = 0
        private set
    var combo: Int = 0
        private set
    var maxCombo: Int = 0
        private set
    var lastGrade: Grade? = null
        private set
    var frozenElapsedMs: Double = 0.0
        private set

    private val outcomes = mutableListOf<PhraseOutcome>()
    private var phaseBeforePause: GamePhase = GamePhase.IDLE
    private var lastElapsedMs: Double = 0.0

    val currentPhrase: Phrase
        get() = chart.phrases[phraseIndex.coerceAtMost(chart.phraseCount - 1)]

    val phrases: List<Phrase>
        get() = chart.phrases

    val slotMs: Int
        get() = chart.slotMs

    val phraseCount: Int
        get() = chart.phraseCount

    val beatEnabled: Boolean
        get() = phase == GamePhase.BEAT_SWEEP

    val isFinished: Boolean
        get() = phase == GamePhase.FINISHED

    val outcomesSnapshot: List<PhraseOutcome>
        get() = outcomes.toList()

    /** Only meaningful at FINISHED; the caller writes the score row here. */
    fun summary(): ScoreSummary = ScoreCalculator.calculate(outcomes)

    /** Beat target relative to the current phrase start, for `BeatBar` rendering. */
    val targetOffsetMs: Int
        get() = currentPhrase.targetOffsetMs

    /** Arrows must all be entered before this point, relative to the phrase start. */
    val arrowDeadlineOffsetMs: Int
        get() = currentPhrase.targetOffsetMs - ChartGenerator.ARROW_LEAD_MS

    private fun phraseStartMs(index: Int = phraseIndex): Double = index.toDouble() * slotMs

    /** Absolute beat target on the game timeline, for `GameClock` / `Judgment`. */
    fun beatTargetAbsMs(index: Int = phraseIndex): Double =
        phraseStartMs(index) + chart.phrases[index].targetOffsetMs

    private fun arrowDeadlineAbsMs(index: Int = phraseIndex): Double =
        beatTargetAbsMs(index) - ChartGenerator.ARROW_LEAD_MS

    private fun slotEndMs(index: Int = phraseIndex): Double = (index.toDouble() + 1) * slotMs

    /** Relative position inside the current phrase slot, for the sweeping beat bar. */
    fun elapsedInPhraseMs(elapsedMs: Double): Double = elapsedMs - phraseStartMs()

    fun start() {
        outcomes.clear()
        phraseIndex = 0
        nextArrowIndex = 0
        combo = 0
        maxCombo = 0
        lastGrade = null
        lastElapsedMs = 0.0
        frozenElapsedMs = 0.0
        phaseBeforePause = GamePhase.IDLE
        phase = GamePhase.ARROWS
    }

    /** Never lets the observed clock move backwards after a resume re-anchor. */
    private fun observe(elapsedMs: Double) {
        if (elapsedMs > lastElapsedMs) lastElapsedMs = elapsedMs
    }

    /**
     * Enter one direction. Use [Arrow.requiredDirection] for reverse/red arrows.
     * Returns the disposition so the UI can flash a wrong-arrow indicator.
     */
    fun onArrow(direction: Int, elapsedMs: Double): ArrowResult {
        if (phase != GamePhase.ARROWS) return ArrowResult.IGNORED
        if (elapsedMs >= slotEndMs()) return ArrowResult.IGNORED
        observe(elapsedMs)

        if (elapsedMs > arrowDeadlineAbsMs()) {
            finalize(arrowsCompleted = false, grade = Grade.MISS)
            return ArrowResult.EXPIRED
        }

        val expected = currentPhrase.arrows[nextArrowIndex].requiredDirection
        if (direction != expected) {
            finalize(arrowsCompleted = false, grade = Grade.MISS)
            return ArrowResult.WRONG
        }

        nextArrowIndex++
        return if (nextArrowIndex == currentPhrase.arrows.size) {
            phase = GamePhase.BEAT_SWEEP
            ArrowResult.COMPLETED
        } else {
            ArrowResult.ACCEPTED
        }
    }

    /**
     * BEAT / space-bar hit. `elapsedMs` must be a direct `System.nanoTime()` read
     * taken inside the pointer DOWN event — never a frame-quantized value.
     * Returns null when the input is not actionable.
     */
    fun onBeat(elapsedMs: Double): Grade? {
        if (phase != GamePhase.BEAT_SWEEP) return null
        if (elapsedMs >= slotEndMs()) return null
        observe(elapsedMs)

        val delta = elapsedMs - beatTargetAbsMs() - inputOffsetMs
        val grade = Judgment.grade(delta, spec)
        finalize(arrowsCompleted = true, grade = grade)
        return grade
    }

    /** Drive the machine from the `GameClock` frame callback with absolute elapsed ms. */
    fun onTick(elapsedMs: Double) {
        if (phase == GamePhase.IDLE ||
            phase == GamePhase.PAUSED ||
            phase == GamePhase.FINISHED
        ) {
            return
        }
        val now = maxOf(lastElapsedMs, elapsedMs)
        lastElapsedMs = now

        // A large jump (e.g. app backgrounded without an auto-pause) can skip slots;
        // each skipped phrase is scored MISS. The loop is bounded by phraseCount.
        for (step in 0..chart.phraseCount) {
            if (now < slotEndMs()) {
                if (phase == GamePhase.ARROWS && now > arrowDeadlineAbsMs()) {
                    finalize(arrowsCompleted = false, grade = Grade.MISS)
                }
                return
            }

            when (phase) {
                GamePhase.ARROWS -> finalize(arrowsCompleted = false, grade = Grade.MISS)
                GamePhase.BEAT_SWEEP -> finalize(arrowsCompleted = true, grade = Grade.MISS)
                else -> Unit // PHRASE_RESULT: already graded, just wait for the boundary
            }

            if (phraseIndex + 1 >= chart.phraseCount) {
                phase = GamePhase.FINISHED
                return
            }
            phraseIndex++
            nextArrowIndex = 0
            lastGrade = null
            phase = GamePhase.ARROWS
        }
    }

    /** Freezes everything. The caller re-anchors its clock to [frozenElapsedMs] on resume. */
    fun pause() {
        if (phase == GamePhase.IDLE ||
            phase == GamePhase.PAUSED ||
            phase == GamePhase.FINISHED
        ) {
            return
        }
        phaseBeforePause = phase
        frozenElapsedMs = lastElapsedMs
        phase = GamePhase.PAUSED
    }

    fun resume() {
        if (phase != GamePhase.PAUSED) return
        phase = phaseBeforePause
    }

    /**
     * Media3 `STATE_ENDED`: stop the run early and normalize over the phrases that
     * were actually completed. An in-progress (ungraded) phrase is NOT recorded.
     */
    fun finishEarly() {
        phase = GamePhase.FINISHED
    }

    private fun finalize(arrowsCompleted: Boolean, grade: Grade) {
        val comboBefore = combo
        outcomes.add(PhraseOutcome(arrowsCompleted, grade, comboBefore))

        combo = if (arrowsCompleted && grade.keepsCombo) comboBefore + 1 else 0
        if (combo > maxCombo) maxCombo = combo
        lastGrade = grade
        phase = GamePhase.PHRASE_RESULT
    }

    fun snapshot(): GameSnapshot = GameSnapshot(
        phase = phase,
        phraseIndex = phraseIndex,
        phraseCount = chart.phraseCount,
        arrows = currentPhrase.arrows,
        nextArrowIndex = nextArrowIndex,
        combo = combo,
        maxCombo = maxCombo,
        lastGrade = lastGrade,
        slotMs = slotMs,
        targetOffsetMs = targetOffsetMs,
        arrowDeadlineOffsetMs = arrowDeadlineOffsetMs,
        beatEnabled = beatEnabled,
        completedPhrases = outcomes.size
    )
}
