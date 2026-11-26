package com.onsu.game.engine

import com.onsu.game.chart.DifficultySpec
import kotlin.math.abs

enum class Grade(val weight: Double) {
    PERFECT(1.0),
    GREAT(0.8),
    COOL(0.6),
    BAD(0.4),
    MISS(0.0);

    /** BAD and MISS break the combo. */
    val keepsCombo: Boolean
        get() = this == PERFECT || this == GREAT || this == COOL
}

object Judgment {
    /** Extra allowance beyond the COOL window that still scores a BAD. */
    const val BAD_EXTRA_MS = 80

    /** Calibrated offset in milliseconds, keeping sub-millisecond precision. */
    fun deltaMs(tapNs: Long, targetNs: Long, inputOffsetMs: Int = 0): Double =
        (tapNs - targetNs) / 1_000_000.0 - inputOffsetMs

    fun grade(deltaMs: Double, spec: DifficultySpec): Grade {
        val distance = abs(deltaMs)
        return when {
            distance <= spec.perfectWindowMs -> Grade.PERFECT
            distance <= spec.greatWindowMs -> Grade.GREAT
            distance <= spec.coolWindowMs -> Grade.COOL
            distance <= spec.coolWindowMs + BAD_EXTRA_MS -> Grade.BAD
            else -> Grade.MISS
        }
    }

    fun grade(
        tapNs: Long,
        targetNs: Long,
        spec: DifficultySpec,
        inputOffsetMs: Int = 0
    ): Grade = grade(deltaMs(tapNs, targetNs, inputOffsetMs), spec)
}
