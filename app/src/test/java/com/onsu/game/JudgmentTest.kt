package com.onsu.game

import com.onsu.game.chart.Difficulty
import com.onsu.game.chart.spec
import com.onsu.game.engine.Grade
import com.onsu.game.engine.Judgment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JudgmentTest {

    @Test
    fun easyWindowBoundariesAreInclusiveOnTheInnerEdge() {
        val spec = Difficulty.EASY.spec
        assertEquals(Grade.PERFECT, Judgment.grade(0.0, spec))
        assertEquals(Grade.PERFECT, Judgment.grade(45.0, spec))
        assertEquals(Grade.GREAT, Judgment.grade(45.001, spec))
        assertEquals(Grade.GREAT, Judgment.grade(100.0, spec))
        assertEquals(Grade.COOL, Judgment.grade(100.001, spec))
        assertEquals(Grade.COOL, Judgment.grade(170.0, spec))
        assertEquals(Grade.BAD, Judgment.grade(170.001, spec))
        assertEquals(Grade.BAD, Judgment.grade(250.0, spec)) // cool + BAD_EXTRA_MS
        assertEquals(Grade.MISS, Judgment.grade(250.001, spec))
        assertEquals(Grade.MISS, Judgment.grade(10_000.0, spec))
    }

    @Test
    fun gradingIsSymmetricForEarlyAndLateTaps() {
        val spec = Difficulty.EXPERT.spec
        // Straddle each v3 boundary: 45 / 100 / 170 / 170+80.
        for (delta in listOf(10.0, 45.0, 46.0, 100.0, 101.0, 170.0, 171.0, 250.0, 500.0)) {
            assertEquals("delta $delta", Judgment.grade(delta, spec), Judgment.grade(-delta, spec))
        }
    }

    @Test
    fun allTiersShareTheSameJudgmentWindows() {
        // v3: ±45/100/170 ms on EVERY tier. Asian is now harder only through
        // 8 directions, reverse arrows and 7 arrows/phrase — not tighter timing.
        for (difficulty in Difficulty.entries) {
            val spec = difficulty.spec
            assertEquals("$difficulty perfect", Grade.PERFECT, Judgment.grade(45.0, spec))
            assertEquals("$difficulty great", Grade.GREAT, Judgment.grade(45.001, spec))
            assertEquals("$difficulty great", Grade.GREAT, Judgment.grade(100.0, spec))
            assertEquals("$difficulty cool", Grade.COOL, Judgment.grade(100.001, spec))
            assertEquals("$difficulty cool", Grade.COOL, Judgment.grade(170.0, spec))
            assertEquals("$difficulty bad", Grade.BAD, Judgment.grade(170.001, spec))
            assertEquals("$difficulty bad", Grade.BAD, Judgment.grade(250.0, spec))
            assertEquals("$difficulty miss", Grade.MISS, Judgment.grade(250.001, spec))
        }
        // A 30 ms tap is PERFECT on easy AND asian now.
        assertEquals(Grade.PERFECT, Judgment.grade(30.0, Difficulty.EASY.spec))
        assertEquals(Grade.PERFECT, Judgment.grade(30.0, Difficulty.ASIAN.spec))
    }

    @Test
    fun deltaMsConvertsNanosecondsAndAppliesCalibration() {
        val targetNs = 1_000_000_000L
        val tapNs = 1_030_000_000L
        assertEquals(30.0, Judgment.deltaMs(tapNs, targetNs), 1e-9)
        assertEquals(-30.0, Judgment.deltaMs(targetNs, tapNs), 1e-9)
        assertEquals(25.0, Judgment.deltaMs(tapNs, targetNs, inputOffsetMs = 5), 1e-9)
        assertEquals(0.0, Judgment.deltaMs(tapNs, targetNs, inputOffsetMs = 30), 1e-9)
        // Sub-millisecond precision is preserved.
        assertEquals(0.5, Judgment.deltaMs(targetNs + 500_000L, targetNs), 1e-9)
    }

    @Test
    fun nanosecondOverloadUsesSpecAndCalibration() {
        val spec = Difficulty.ASIAN.spec
        val targetNs = 1_000_000_000L
        assertEquals(Grade.PERFECT, Judgment.grade(targetNs + 10_000_000L, targetNs, spec))
        assertEquals(Grade.PERFECT, Judgment.grade(targetNs + 30_000_000L, targetNs, spec))
        assertEquals(Grade.GREAT, Judgment.grade(targetNs + 60_000_000L, targetNs, spec))
        // 60 ms minus 50 ms of input calibration lands back inside ±45 ms.
        assertEquals(Grade.PERFECT, Judgment.grade(targetNs + 60_000_000L, targetNs, spec, 50))
        assertEquals(Grade.COOL, Judgment.grade(targetNs - 120_000_000L, targetNs, spec))
    }

    @Test
    fun gradeWeightsAndComboBehaviourArePinned() {
        assertEquals(1.0, Grade.PERFECT.weight, 0.0)
        assertEquals(0.8, Grade.GREAT.weight, 0.0)
        assertEquals(0.6, Grade.COOL.weight, 0.0)
        assertEquals(0.4, Grade.BAD.weight, 0.0)
        assertEquals(0.0, Grade.MISS.weight, 0.0)
        assertTrue(Grade.PERFECT.keepsCombo)
        assertTrue(Grade.GREAT.keepsCombo)
        assertTrue(Grade.COOL.keepsCombo)
        assertFalse(Grade.BAD.keepsCombo)
        assertFalse(Grade.MISS.keepsCombo)
        assertEquals(80, Judgment.BAD_EXTRA_MS)
    }
}
