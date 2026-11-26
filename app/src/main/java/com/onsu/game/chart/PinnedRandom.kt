package com.onsu.game.chart

/** FNV-1a 64-bit. Pure integer math, so it is identical on every JVM and Kotlin version. */
object SeedHash {
    private const val OFFSET_BASIS = -3750763034362895579L // 0xcbf29ce484222325
    private const val PRIME = 1099511628211L               // 0x100000001b3

    fun fnv1a64(input: String): Long {
        var hash = OFFSET_BASIS
        for (byte in input.toByteArray(Charsets.UTF_8)) {
            hash = hash xor (byte.toLong() and 0xFFL)
            hash *= PRIME // Long overflow wraps on the JVM, matching unsigned 64-bit math
        }
        return hash
    }
}

/**
 * xorshift32 PRNG pinned inside this repository.
 *
 * Do NOT replace this with kotlin.random.Random: its default implementation and
 * seeding are not guaranteed stable across Kotlin versions. A silent change would
 * re-roll every chart and invalidate the immutable local leaderboards.
 * `PinnedRandomTest` holds golden vectors that must be updated deliberately.
 */
class PinnedRandom(seed: Long) {
    private var state: Int = foldSeed(seed)

    private fun foldSeed(seed: Long): Int {
        var folded = (seed xor (seed ushr 32)).toInt()
        if (folded == 0) folded = 0x6D2B79F5 // xorshift32 cannot evolve from state 0
        return folded
    }

    /** Raw signed 32-bit output. Public so the golden-vector test can pin the algorithm. */
    fun nextInt(): Int {
        var x = state
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        state = x
        return x
    }

    /** Uniform in [0, bound). Reinterprets the raw output as unsigned to avoid negatives. */
    fun nextInt(bound: Int): Int {
        require(bound > 0) { "bound must be positive" }
        val unsigned = nextInt().toLong() and 0xFFFF_FFFFL
        return (unsigned % bound.toLong()).toInt()
    }

    /** Inclusive range. */
    fun nextIntInRange(min: Int, max: Int): Int {
        require(max >= min) { "max must be >= min" }
        return min + nextInt(max - min + 1)
    }

    /** Integer-only probability check, avoiding float rounding drift. */
    fun chance(probability: Float): Boolean {
        require(probability in 0f..1f) { "probability must be within 0..1" }
        return nextInt(10_000) < (probability * 10_000f).toInt()
    }
}
