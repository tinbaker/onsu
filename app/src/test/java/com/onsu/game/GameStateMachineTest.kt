package com.onsu.game

import com.onsu.game.chart.Arrow
import com.onsu.game.chart.Difficulty
import com.onsu.game.chart.GameChart
import com.onsu.game.chart.Phrase
import com.onsu.game.chart.spec
import com.onsu.game.engine.ArrowResult
import com.onsu.game.engine.GamePhase
import com.onsu.game.engine.GameStateMachine
import com.onsu.game.engine.Grade
import com.onsu.game.engine.ScoreCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameStateMachineTest {

    /** Judgment windows only; slot timing is defined by the chart itself. */
    private val spec = Difficulty.EASY.spec

    private fun chart(
        vararg phraseArrows: List<Arrow>,
        slotMs: Int = 1000,
        targetOffsetMs: Int = 800
    ): GameChart = GameChart(
        version = 1,
        slotMs = slotMs,
        phrases = phraseArrows.map { Phrase(it, targetOffsetMs) }
    )

    private fun enterAll(machine: GameStateMachine, elapsedMs: Double): ArrowResult {
        val arrows = machine.snapshot().arrows
        var result = ArrowResult.ACCEPTED
        for (arrow in arrows) {
            result = machine.onArrow(arrow.requiredDirection, elapsedMs)
        }
        return result
    }

    @Test
    fun startBeginsInArrowsPhaseAndSnapshotExposesUiState() {
        val c = chart(listOf(Arrow(0, reverse = true), Arrow(6)), listOf(Arrow(2)))
        val machine = GameStateMachine(c, spec)
        assertEquals(GamePhase.IDLE, machine.phase)
        machine.start()

        val s = machine.snapshot()
        assertEquals(GamePhase.ARROWS, s.phase)
        assertEquals(0, s.phraseIndex)
        assertEquals(2, s.phraseCount)
        assertEquals(2, s.arrows.size)
        assertEquals(0, s.nextArrowIndex)
        assertEquals(0, s.combo)
        assertEquals(0, s.maxCombo)
        assertNull(s.lastGrade)
        assertEquals(1000, s.slotMs)
        assertEquals(800, s.targetOffsetMs)
        assertEquals(600, s.arrowDeadlineOffsetMs) // target - ARROW_LEAD_MS
        assertFalse(s.beatEnabled)
        assertEquals(0, s.completedPhrases)
        assertEquals(4, s.arrows[0].requiredDirection)
        assertEquals(800.0, machine.beatTargetAbsMs(), 0.0)
    }

    @Test
    fun correctArrowsInOrderEnableTheBeatBar() {
        val machine = GameStateMachine(chart(listOf(Arrow(0), Arrow(2), Arrow(4))), spec)
        machine.start()
        assertEquals(ArrowResult.ACCEPTED, machine.onArrow(0, 100.0))
        assertEquals(1, machine.nextArrowIndex)
        assertEquals(ArrowResult.ACCEPTED, machine.onArrow(2, 150.0))
        assertEquals(ArrowResult.COMPLETED, machine.onArrow(4, 200.0))
        assertEquals(GamePhase.BEAT_SWEEP, machine.phase)
        assertTrue(machine.beatEnabled)
        assertTrue(machine.snapshot().beatEnabled)
        assertEquals(ArrowResult.IGNORED, machine.onArrow(6, 250.0)) // no more arrows accepted
    }

    @Test
    fun exactBeatIsPerfectAndAdvancesToTheNextSlot() {
        val machine = GameStateMachine(
            chart(listOf(Arrow(0)), listOf(Arrow(2))),
            spec
        )
        machine.start()
        assertEquals(ArrowResult.COMPLETED, enterAll(machine, 100.0))
        assertEquals(Grade.PERFECT, machine.onBeat(800.0))
        assertEquals(GamePhase.PHRASE_RESULT, machine.phase)
        assertEquals(1, machine.combo)
        assertEquals(1, machine.maxCombo)
        assertEquals(Grade.PERFECT, machine.lastGrade)
        assertEquals(1, machine.outcomesSnapshot.size)

        machine.onTick(1000.0)
        assertEquals(GamePhase.ARROWS, machine.phase)
        assertEquals(1, machine.phraseIndex)
        assertEquals(0, machine.nextArrowIndex)
        assertNull(machine.lastGrade)
        assertEquals(1800.0, machine.beatTargetAbsMs(), 0.0)
    }

    @Test
    fun flawlessFullRunScoresExactlyOneMillion() {
        val c = chart(listOf(Arrow(2)), listOf(Arrow(4)), listOf(Arrow(6)))
        val machine = GameStateMachine(c, spec)
        machine.start()
        repeat(c.phraseCount) { i ->
            val base = i * c.slotMs.toDouble()
            assertEquals(ArrowResult.COMPLETED, enterAll(machine, base + 100.0))
            assertEquals(Grade.PERFECT, machine.onBeat(base + 800.0))
            machine.onTick(base + 1000.0)
        }
        assertTrue(machine.isFinished)
        assertEquals(GamePhase.FINISHED, machine.phase)
        assertEquals(3, machine.outcomesSnapshot.size)
        assertEquals(3, machine.combo)
        assertEquals(3, machine.maxCombo)
        assertEquals(ScoreCalculator.MAX_SCORE, machine.summary().score)
        assertEquals(1.0, machine.summary().accuracy, 0.0)
    }

    @Test
    fun arrowsEnteredOutOfOrderFailThePhrase() {
        val machine = GameStateMachine(chart(listOf(Arrow(0), Arrow(2))), spec)
        machine.start()
        assertEquals(ArrowResult.WRONG, machine.onArrow(2, 100.0))
        assertEquals(0, machine.nextArrowIndex)
        assertEquals(GamePhase.PHRASE_RESULT, machine.phase)
        val outcome = machine.outcomesSnapshot.single()
        assertFalse(outcome.arrowsCompleted)
        assertEquals(Grade.MISS, outcome.grade)
        assertEquals(0, outcome.comboBefore)
        assertNull(machine.onBeat(800.0)) // beat input is forfeited
    }

    @Test
    fun wrongArrowForfeitsPhraseAndResetsCombo() {
        val machine = GameStateMachine(
            chart(listOf(Arrow(0), Arrow(2)), listOf(Arrow(0))),
            spec
        )
        machine.start()
        assertEquals(ArrowResult.COMPLETED, enterAll(machine, 100.0))
        assertEquals(Grade.PERFECT, machine.onBeat(800.0))
        assertEquals(1, machine.combo)
        machine.onTick(1000.0)

        assertEquals(ArrowResult.WRONG, machine.onArrow(4, 1100.0))
        assertEquals(0, machine.combo)
        assertEquals(1, machine.maxCombo)
        assertEquals(GamePhase.PHRASE_RESULT, machine.phase)
        assertEquals(2, machine.outcomesSnapshot.size)
        assertFalse(machine.outcomesSnapshot.last().arrowsCompleted)
        assertEquals(Grade.MISS, machine.outcomesSnapshot.last().grade)
        assertEquals(1, machine.outcomesSnapshot.last().comboBefore)
        assertNull(machine.onBeat(1800.0))
    }

    @Test
    fun reverseArrowRequiresTheOppositeDirection() {
        val machine = GameStateMachine(
            chart(listOf(Arrow(0, reverse = true), Arrow(6))),
            spec
        )
        machine.start()
        assertEquals(ArrowResult.ACCEPTED, machine.onArrow(4, 100.0))
        assertEquals(ArrowResult.COMPLETED, machine.onArrow(6, 120.0))
        assertEquals(GamePhase.BEAT_SWEEP, machine.phase)

        val wrong = GameStateMachine(chart(listOf(Arrow(0, reverse = true))), spec)
        wrong.start()
        assertEquals(ArrowResult.WRONG, wrong.onArrow(0, 100.0))
    }

    @Test
    fun arrowAfterDeadlineExpiresThePhrase() {
        val machine = GameStateMachine(chart(listOf(Arrow(0), Arrow(2))), spec)
        machine.start()
        assertEquals(ArrowResult.ACCEPTED, machine.onArrow(0, 100.0))
        assertEquals(ArrowResult.EXPIRED, machine.onArrow(2, 601.0))
        assertEquals(0, machine.combo)
        assertEquals(Grade.MISS, machine.outcomesSnapshot.single().grade)
        assertNull(machine.onBeat(800.0))
    }

    @Test
    fun onTickExpiresUnfinishedArrows() {
        val machine = GameStateMachine(chart(listOf(Arrow(0), Arrow(2))), spec)
        machine.start()
        machine.onTick(601.0)
        assertEquals(GamePhase.PHRASE_RESULT, machine.phase)
        assertFalse(machine.outcomesSnapshot.single().arrowsCompleted)
        assertEquals(Grade.MISS, machine.outcomesSnapshot.single().grade)
        assertEquals(ArrowResult.IGNORED, machine.onArrow(0, 650.0))
    }

    @Test
    fun missedSpaceIsAMissAndEndsTheRun() {
        val machine = GameStateMachine(chart(listOf(Arrow(0))), spec)
        machine.start()
        assertEquals(ArrowResult.COMPLETED, enterAll(machine, 100.0))
        machine.onTick(1000.0)
        assertTrue(machine.isFinished)
        val outcome = machine.outcomesSnapshot.single()
        assertTrue(outcome.arrowsCompleted)
        assertEquals(Grade.MISS, outcome.grade)
        assertEquals(0, machine.combo)
        assertEquals(0, machine.summary().score)
    }

    @Test
    fun lateTapCanGradeBadOrMiss() {
        val bad = GameStateMachine(chart(listOf(Arrow(0)), slotMs = 1600, targetOffsetMs = 1400), spec)
        bad.start()
        enterAll(bad, 100.0)
        assertEquals(Grade.BAD, bad.onBeat(1580.0)) // +180ms -> BAD (170 + 80)
        assertEquals(0, bad.combo)

        val miss = GameStateMachine(chart(listOf(Arrow(0)), slotMs = 1600, targetOffsetMs = 400), spec)
        miss.start()
        enterAll(miss, 100.0)
        assertEquals(Grade.MISS, miss.onBeat(1000.0)) // +600ms -> MISS
        assertTrue(miss.outcomesSnapshot.single().arrowsCompleted)
        assertEquals(0, miss.combo)
    }

    @Test
    fun inputOffsetMsShiftsBeatJudgment() {
        val c = chart(listOf(Arrow(0)))
        // v3 windows are ±45/100/170 ms on every tier, so a 40 ms delta would no
        // longer be GREAT; use 80 ms to prove the calibration still shifts a grade.
        val calibrated = GameStateMachine(c, Difficulty.ASIAN.spec, inputOffsetMs = 80)
        calibrated.start()
        enterAll(calibrated, 100.0)
        assertEquals(Grade.PERFECT, calibrated.onBeat(880.0)) // delta = 880 - 800 - 80 = 0

        val plain = GameStateMachine(c, Difficulty.ASIAN.spec)
        plain.start()
        enterAll(plain, 100.0)
        assertEquals(Grade.GREAT, plain.onBeat(880.0)) // delta = 80ms -> GREAT (<=100)
    }

    @Test
    fun pauseFreezesInputsAndClockAndResumeRestoresPhase() {
        val machine = GameStateMachine(chart(listOf(Arrow(0), Arrow(2)), listOf(Arrow(4))), spec)
        machine.start()
        assertEquals(ArrowResult.ACCEPTED, machine.onArrow(0, 100.0))
        machine.pause()

        assertEquals(GamePhase.PAUSED, machine.phase)
        assertEquals(100.0, machine.frozenElapsedMs, 0.0)
        assertEquals(ArrowResult.IGNORED, machine.onArrow(2, 200.0))
        assertNull(machine.onBeat(800.0))
        machine.onTick(1500.0) // ignored while paused
        assertEquals(1, machine.nextArrowIndex)
        assertEquals(GamePhase.PAUSED, machine.phase)

        machine.resume()
        assertEquals(GamePhase.ARROWS, machine.phase)
        assertEquals(ArrowResult.COMPLETED, machine.onArrow(2, 200.0))
        assertEquals(Grade.PERFECT, machine.onBeat(800.0))
        machine.pause() // pausing during PHRASE_RESULT is also safe
        assertEquals(GamePhase.PAUSED, machine.phase)
        machine.resume()
        assertEquals(GamePhase.PHRASE_RESULT, machine.phase)
    }

    @Test
    fun finishEarlyNormalizesOverCompletedPhrasesOnly() {
        val machine = GameStateMachine(
            chart(listOf(Arrow(0)), listOf(Arrow(0)), listOf(Arrow(0))),
            spec
        )
        machine.start()
        enterAll(machine, 100.0)
        assertEquals(Grade.PERFECT, machine.onBeat(800.0))
        machine.onTick(1000.0) // advance to phrase 1, which is left unfinished
        assertEquals(GamePhase.ARROWS, machine.phase)

        machine.finishEarly()
        assertTrue(machine.isFinished)
        assertEquals(1, machine.outcomesSnapshot.size)
        assertEquals(ScoreCalculator.MAX_SCORE, machine.summary().score)
        assertEquals(1, machine.summary().phrases)
        assertEquals(ArrowResult.IGNORED, machine.onArrow(0, 1100.0))
    }

    @Test
    fun largeTimeJumpMarksSkippedPhrasesAsMisses() {
        val machine = GameStateMachine(
            chart(listOf(Arrow(0)), listOf(Arrow(0)), listOf(Arrow(0))),
            spec
        )
        machine.start()
        machine.onTick(1_000_000.0)
        assertTrue(machine.isFinished)
        assertEquals(3, machine.outcomesSnapshot.size)
        assertTrue(machine.outcomesSnapshot.all { it.grade == Grade.MISS })
        assertEquals(0, machine.combo)
        assertEquals(0, machine.summary().score)
    }

    @Test
    fun startCanRestartARunFromScratch() {
        val machine = GameStateMachine(chart(listOf(Arrow(0))), spec)
        machine.start()
        assertEquals(ArrowResult.WRONG, machine.onArrow(6, 100.0))
        assertEquals(1, machine.outcomesSnapshot.size)
        machine.start()
        assertEquals(GamePhase.ARROWS, machine.phase)
        assertEquals(0, machine.combo)
        assertEquals(0, machine.maxCombo)
        assertEquals(0, machine.outcomesSnapshot.size)
        assertEquals(0.0, machine.frozenElapsedMs, 0.0)
    }
}
