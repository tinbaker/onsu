package com.onsu.game

import com.onsu.game.chart.PinnedRandom
import com.onsu.game.chart.SeedHash
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Golden vectors here were produced by an INDEPENDENT Python implementation of
 * FNV-1a 64 + xorshift32, not by running this Kotlin code. If any of them change,
 * every persisted chart / local leaderboard would silently re-roll — so updating
 * one of these constants is a deliberate, reviewed chart-version bump.
 */
class PinnedRandomTest {

    private val trackSeed: Long = SeedHash.fnv1a64("track_001|ASIAN|1")

    @Test
    fun fnv1a64MatchesGoldenVectors() {
        assertEquals(-3750763034362895579L, SeedHash.fnv1a64(""))
        assertEquals(-5808556873153909620L, SeedHash.fnv1a64("a"))
        assertEquals(4234039380001231227L, trackSeed)
        assertEquals(8975836537252915511L, SeedHash.fnv1a64("song|difficulty|2"))
    }

    @Test
    fun fnv1a64HandlesNonAsciiAsUtf8Bytes() {
        // Pins UTF-8 byte iteration rather than Char iteration (a surrogate pair
        // must contribute 4 bytes, not 2 Chars).
        assertEquals(3349089963440991265L, SeedHash.fnv1a64("nhac Viet"))
        assertEquals(-4261231219319734370L, SeedHash.fnv1a64("nhạc Việt"))
        assertEquals(-51052281415405059L, SeedHash.fnv1a64("🎵"))
        assertTrue(SeedHash.fnv1a64("nhạc Việt") != SeedHash.fnv1a64("nhac Viet"))
    }

    @Test
    fun rawSequenceMatchesGoldenForSeedOne() {
        val expected = intArrayOf(
            270369, 67634689, -1647531835, 307599695, -1896278063,
            745495504, 632435482, 435756210, 2005365029, -1378868364
        )
        val random = PinnedRandom(1L)
        assertArrayEquals(expected, IntArray(10) { random.nextInt() })
    }

    @Test
    fun rawSequenceMatchesGoldenForTrackSeed() {
        val expected = intArrayOf(
            -1206117833, 1342575834, -1052856556, -1890022854, 1575953301,
            -1977207749, -661700853, -760850628, 276478108, -1437958616
        )
        val random = PinnedRandom(trackSeed)
        assertArrayEquals(expected, IntArray(10) { random.nextInt() })
    }

    @Test
    fun zeroStateFallbackIsPinnedAndStable() {
        // xorshift32 cannot evolve from state 0; seeds 0 and -1 both fold to 0
        // and must produce the same non-degenerate sequence.
        val expected = intArrayOf(
            1085196063, -1847587815, -1676680920, 1701901981, 265159372,
            1030440423, -282694004, 2080899351, -110018750, 230363598
        )
        val rZero = PinnedRandom(0L)
        assertArrayEquals(expected, IntArray(10) { rZero.nextInt() })
        val rNeg = PinnedRandom(-1L)
        assertArrayEquals(expected, IntArray(10) { rNeg.nextInt() })
        assertFalse(expected[0] == 0)
    }

    @Test
    fun boundedSequenceMatchesGoldenForSeedOne() {
        val seed = 1L
        val b4 = intArrayOf(1, 1, 1, 3, 1, 0, 2, 2, 1, 0, 3, 3)
        val b8 = intArrayOf(1, 1, 5, 7, 1, 0, 2, 2, 5, 4, 3, 7)
        val b10000 = intArrayOf(369, 4689, 5461, 9695, 9233, 5504, 5482, 6210, 5029, 8932, 2299, 5943)

        val r4 = PinnedRandom(seed)
        assertArrayEquals(b4, IntArray(12) { r4.nextInt(4) })
        val r8 = PinnedRandom(seed)
        assertArrayEquals(b8, IntArray(12) { r8.nextInt(8) })
        val rBig = PinnedRandom(seed)
        assertArrayEquals(b10000, IntArray(12) { rBig.nextInt(10_000) })
    }

    @Test
    fun boundedSequenceMatchesGoldenForTrackSeed() {
        val b4 = intArrayOf(3, 2, 0, 2, 1, 3, 3, 0, 0, 0, 3, 0)
        val b8 = intArrayOf(7, 2, 4, 2, 5, 3, 3, 4, 4, 0, 7, 0)
        val b10000 = intArrayOf(9463, 5834, 740, 4442, 3301, 9547, 6443, 6668, 8108, 8680, 2239, 6152)

        val r4 = PinnedRandom(trackSeed)
        assertArrayEquals(b4, IntArray(12) { r4.nextInt(4) })
        val r8 = PinnedRandom(trackSeed)
        assertArrayEquals(b8, IntArray(12) { r8.nextInt(8) })
        val rBig = PinnedRandom(trackSeed)
        assertArrayEquals(b10000, IntArray(12) { rBig.nextInt(10_000) })
    }

    @Test
    fun boundedDrawsStayInRangeAndAreUnsigned() {
        val random = PinnedRandom(trackSeed)
        repeat(20_000) {
            val v = random.nextInt(7)
            assertTrue("draw out of range: $v", v in 0 until 7)
        }
    }

    @Test
    fun inclusiveRangeRespectsBothEnds() {
        val random = PinnedRandom(42L)
        var sawMin = false
        var sawMax = false
        repeat(20_000) {
            val v = random.nextIntInRange(-3, 3)
            assertTrue("draw out of range: $v", v in -3..3)
            if (v == -3) sawMin = true
            if (v == 3) sawMax = true
        }
        assertTrue(sawMin)
        assertTrue(sawMax)
    }

    @Test
    fun chanceIsIntegerOnlyAndMatchesRate() {
        val always = PinnedRandom(1L)
        repeat(100) { assertFalse(always.chance(0f)) }
        val never = PinnedRandom(1L)
        repeat(100) { assertTrue(never.chance(1f)) }

        val random = PinnedRandom(trackSeed)
        var hits = 0
        repeat(10_000) { if (random.chance(0.20f)) hits++ }
        assertTrue("expected ~2000 hits, got $hits", hits in 1800..2200)
    }

    @Test
    fun invalidArgumentsThrow() {
        assertThrows(IllegalArgumentException::class.java) { PinnedRandom(1L).nextInt(0) }
        assertThrows(IllegalArgumentException::class.java) { PinnedRandom(1L).nextInt(-1) }
        assertThrows(IllegalArgumentException::class.java) { PinnedRandom(1L).nextIntInRange(5, 1) }
        assertThrows(IllegalArgumentException::class.java) { PinnedRandom(1L).chance(1.5f) }
    }
}
