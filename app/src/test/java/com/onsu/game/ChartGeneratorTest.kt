package com.onsu.game

import com.onsu.game.chart.Arrow
import com.onsu.game.chart.ChartGenerator
import com.onsu.game.chart.Difficulty
import com.onsu.game.chart.GameChart
import com.onsu.game.chart.Phrase
import com.onsu.game.chart.spec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

/** SHA-256 goldens come from an independent Python implementation of the generator. */
private data class ChartGolden(val sha256: String, val firstThree: List<String>, val count: Int)

class ChartGeneratorTest {

    // Recomputed with the SAME independent Python generator (FNV-1a 64 + pinned
    // xorshift32 + Float32 target range) that reproduced all v1/v2/v3 goldens
    // byte-for-byte. v4: slotMs 5000/5000/4000/4000, reverseChance 0/0/0.10/0.30.
    // The version is part of the seed, so even EASY/NORMAL (whose specs did not
    // change) get new charts. v1/v2/v3 charts and scores are NOT compatible.
    private val goldens = mapOf(
        Difficulty.EASY to ChartGolden(
            "e333e104f2aeab34e89e2f14121ea9f948e82791fd36adeaa52cfb2061da48b6",
            listOf("4,2,0,0@4055", "6,0,2,4@4031", "2,4,0,4@4273"),
            40
        ),
        Difficulty.NORMAL to ChartGolden(
            "6319a21fe47d36e2fb9bd2947b65f09832aa41dd46fb3998c2600560dd90949c",
            listOf("2,0,6,6,2@4327", "6,2,6,6,4@4085", "0,2,4,4,0@4078"),
            40
        ),
        Difficulty.EXPERT to ChartGolden(
            "d72015757f98bb20e1ab973032068c343cc05a70d62042ab079f4eaf1d1c17bc",
            listOf("6,4,2,2,6,6,6@3596", "6,4,4,0,2R,4,0@3436", "2R,0R,0,6,2,2,4@3390"),
            50
        ),
        Difficulty.ASIAN to ChartGolden(
            "7f8cee6548e97435d33760802f6f20682f3487bd099a139a687f68758f6f097a",
            listOf("4R,4,0,7,3R,7,3@3513", "0,6R,0,5,0,0,1@3263", "5,1R,7R,0,3,0,6@3409"),
            50
        )
    )

    private fun sha256(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    @Test
    fun encodedChartsMatchIndependentGoldenVectors() {
        for ((difficulty, golden) in goldens) {
            val chart = ChartGenerator.generate("golden_song", 200_000L, difficulty)
            val encoded = chart.encode()
            assertEquals("phrase count for $difficulty", golden.count, chart.phraseCount)
            assertEquals("first 3 phrases for $difficulty", golden.firstThree, encoded.split(';').subList(3, 6))
            assertEquals("chart sha256 for $difficulty", golden.sha256, sha256(encoded))
        }
    }

    @Test
    fun sameKeyProducesByteIdenticalChartOver100Regenerations() {
        val first = ChartGenerator.generate("song_a", 200_000L, Difficulty.ASIAN).encode()
        repeat(100) {
            assertEquals(first, ChartGenerator.generate("song_a", 200_000L, Difficulty.ASIAN).encode())
        }
    }

    @Test
    fun chartIsIndependentOfDurationWithinTheSameSlotCount() {
        // Phrase count comes from duration, but the first phrases depend only on the seed.
        val long = ChartGenerator.generate("song_a", 200_000L, Difficulty.EXPERT)
        val longer = ChartGenerator.generate("song_a", 200_100L, Difficulty.EXPERT)
        assertEquals(long.encode().split(';').subList(0, 6), longer.encode().split(';').subList(0, 6))
    }

    @Test
    fun differentSongDifficultyOrVersionProduceDifferentSeeds() {
        val base = ChartGenerator.seedFor("song_a", Difficulty.EXPERT)
        assertNotEquals(base, ChartGenerator.seedFor("song_b", Difficulty.EXPERT))
        assertNotEquals(base, ChartGenerator.seedFor("song_a", Difficulty.ASIAN))
        assertNotEquals(
            base,
            ChartGenerator.seedFor(
                "song_a", Difficulty.EXPERT, version = ChartGenerator.CHART_VERSION + 1
            )
        )
        assertEquals(
            base,
            ChartGenerator.seedFor("song_a", Difficulty.EXPERT, ChartGenerator.CHART_VERSION)
        )
    }

    @Test
    fun differentKeysProduceDifferentCharts() {
        val expert = ChartGenerator.generate("song_a", 200_000L, Difficulty.EXPERT)
        assertNotEquals(expert.encode(), ChartGenerator.generate("song_b", 200_000L, Difficulty.EXPERT).encode())
        assertNotEquals(expert.encode(), ChartGenerator.generate("song_a", 200_000L, Difficulty.ASIAN).encode())
    }

    @Test
    fun encodeDecodeRoundTripIsLosslessForEveryDifficulty() {
        for (difficulty in Difficulty.entries) {
            val chart = ChartGenerator.generate("roundtrip", 180_000L, difficulty)
            assertEquals("round-trip for $difficulty", chart, GameChart.decode(chart.encode()))
            assertEquals(chart.encode(), GameChart.decode(chart.encode()).encode())
        }
    }

    @Test
    fun generatedChartsConformToTheirDifficultySpec() {
        for (difficulty in Difficulty.entries) {
            val spec = difficulty.spec
            val chart = ChartGenerator.generate("spec", 120_000L, difficulty)
            assertEquals(ChartGenerator.CHART_VERSION, chart.version)
            assertEquals(spec.slotMs, chart.slotMs)

            val minTarget = (spec.slotMs * 0.75f).toInt()
            val maxTarget = (spec.slotMs * 0.90f).toInt()
            val pool = spec.directionPool.toSet()

            for (phrase in chart.phrases) {
                assertEquals("arrow count for $difficulty", spec.arrowsPerPhrase, phrase.arrows.size)
                assertTrue(
                    "direction outside pool for $difficulty",
                    phrase.arrows.all { it.direction in pool }
                )
                assertTrue(
                    "target ${phrase.targetOffsetMs} outside [$minTarget,$maxTarget] for $difficulty",
                    phrase.targetOffsetMs in minTarget..maxTarget
                )
                assertTrue(phrase.targetOffsetMs <= chart.slotMs)
            }

            val hasReverse = chart.phrases.any { p -> p.arrows.any { it.reverse } }
            assertEquals("reverse arrows for $difficulty", spec.reverseChance > 0f, hasReverse)
        }
    }

    @Test
    fun reverseRateTracksEachDifficultySpec() {
        // 4 s slots mean fewer phrases for a normal-length song, so use a long
        // (clamped) duration to keep a statistically meaningful arrow sample.
        for ((difficulty, expected) in listOf(
            Difficulty.EXPERT to 0.10,
            Difficulty.ASIAN to 0.30
        )) {
            val chart = ChartGenerator.generate("reverse_rate", 10_000_000L, difficulty)
            val total = chart.phrases.sumOf { it.arrows.size }
            val reversed = chart.phrases.sumOf { p -> p.arrows.count { it.reverse } }
            val ratio = reversed.toDouble() / total
            assertTrue(
                "$difficulty reverse ratio was $ratio, expected ~$expected",
                ratio in (expected - 0.06)..(expected + 0.06)
            )
            assertTrue(total > 1000)
        }
    }

    @Test
    fun expertReverseArrowsStayAnswerableOnAFourDirectionPad() {
        val chart = ChartGenerator.generate("expert_reverse", 120_000L, Difficulty.EXPERT)
        val reversed = chart.phrases.flatMap { it.arrows }.filter { it.reverse }
        assertTrue(reversed.isNotEmpty())
        // (direction + 4) % 8 of a cardinal is always another cardinal.
        assertTrue(
            reversed.all { it.requiredDirection in Difficulty.EXPERT.spec.directionPool.toSet() }
        )
    }

    @Test
    fun asianIsHardestThroughMechanicsNotTimingOrPace() {
        val expert = Difficulty.EXPERT.spec
        val asian = Difficulty.ASIAN.spec
        // v4: expert and asian share the SAME 4000 ms pace and the SAME windows.
        // Asian is harder purely through 8 directions + a higher reverse rate.
        assertEquals(expert.slotMs, asian.slotMs)
        assertEquals(expert.arrowsPerPhrase, asian.arrowsPerPhrase)
        assertEquals(8, asian.directions)
        assertEquals(4, expert.directions)
        assertEquals(0.30f, asian.reverseChance, 0.0001f)
        assertEquals(0.10f, expert.reverseChance, 0.0001f)
        assertTrue(asian.reverseChance > expert.reverseChance)
        assertEquals(expert.perfectWindowMs, asian.perfectWindowMs)
        assertEquals(expert.greatWindowMs, asian.greatWindowMs)
        assertEquals(expert.coolWindowMs, asian.coolWindowMs)
        assertEquals(
            ChartGenerator.phraseCountFor(210_000L, expert.slotMs),
            ChartGenerator.phraseCountFor(210_000L, asian.slotMs)
        )
    }

    @Test
    fun asianUsesAllEightDirectionsWhileOthersUseCardinalsOnly() {
        val asian = ChartGenerator.generate("directions", 200_000L, Difficulty.ASIAN)
        val dirs = asian.phrases.flatMap { it.arrows }.map { it.direction }.toSet()
        assertEquals((0..7).toSet(), dirs)

        for (difficulty in listOf(Difficulty.EASY, Difficulty.NORMAL, Difficulty.EXPERT)) {
            val chart = ChartGenerator.generate("directions", 200_000L, difficulty)
            val seen = chart.phrases.flatMap { it.arrows }.map { it.direction }.toSet()
            assertEquals(setOf(0, 2, 4, 6), seen)
        }
    }

    /** Regression guard for the 2026-11-13 v4 difficulty retune requested by the user. */
    @Test
    fun allDifficultiesUseTheV4SlotTimingsAndSharedWindows() {
        // Bumped so Room does not keep serving v3 charts: slotMs AND the PRNG draw
        // sequence changed when EXPERT gained reverse arrows.
        assertEquals(4, ChartGenerator.CHART_VERSION)
        assertEquals(5000, Difficulty.EASY.spec.slotMs)
        assertEquals(5000, Difficulty.NORMAL.spec.slotMs)
        assertEquals(4000, Difficulty.EXPERT.spec.slotMs)
        assertEquals(4000, Difficulty.ASIAN.spec.slotMs)
        assertEquals(0f, Difficulty.EASY.spec.reverseChance, 0.0001f)
        assertEquals(0f, Difficulty.NORMAL.spec.reverseChance, 0.0001f)
        assertEquals(0.10f, Difficulty.EXPERT.spec.reverseChance, 0.0001f)
        assertEquals(0.30f, Difficulty.ASIAN.spec.reverseChance, 0.0001f)

        for (difficulty in Difficulty.entries) {
            val spec = difficulty.spec
            assertEquals("perfect window for $difficulty", 45, spec.perfectWindowMs)
            assertEquals("great window for $difficulty", 100, spec.greatWindowMs)
            assertEquals("cool window for $difficulty", 170, spec.coolWindowMs)
        }

        // A 3:20 song now yields 40-50 phrases.
        assertEquals(40, ChartGenerator.phraseCountFor(200_000L, Difficulty.EASY.spec.slotMs))
        assertEquals(40, ChartGenerator.phraseCountFor(200_000L, Difficulty.NORMAL.spec.slotMs))
        assertEquals(50, ChartGenerator.phraseCountFor(200_000L, Difficulty.EXPERT.spec.slotMs))
        assertEquals(50, ChartGenerator.phraseCountFor(200_000L, Difficulty.ASIAN.spec.slotMs))
    }

    @Test
    fun phraseCountFillsDurationAndIsClamped() {
        assertEquals(24, ChartGenerator.phraseCountFor(0L, 1100))
        assertEquals(24, ChartGenerator.phraseCountFor(-1L, 1100))
        assertEquals(12, ChartGenerator.phraseCountFor(1_000L, 1100))
        assertEquals(181, ChartGenerator.phraseCountFor(200_000L, 1100))
        assertEquals(125, ChartGenerator.phraseCountFor(200_000L, 1600))
        assertEquals(240, ChartGenerator.phraseCountFor(10_000_000L, 1100))
        assertThrows(IllegalArgumentException::class.java) { ChartGenerator.phraseCountFor(1000L, 0) }
    }

    @Test
    fun zeroDurationFallsBackTo24Phrases() {
        val chart = ChartGenerator.generate("no_duration", 0L, Difficulty.NORMAL)
        assertEquals(ChartGenerator.FALLBACK_PHRASES, chart.phraseCount)
        assertEquals(ChartGenerator.generate("no_duration", 0L, Difficulty.NORMAL), chart)
    }

    @Test
    fun reverseArrowRequiresOppositeDirection() {
        assertEquals(4, Arrow(0, reverse = true).requiredDirection)
        assertEquals(0, Arrow(4, reverse = true).requiredDirection)
        assertEquals(7, Arrow(3, reverse = true).requiredDirection)
        assertEquals(2, Arrow(2).requiredDirection)
        assertThrows(IllegalArgumentException::class.java) { Arrow(8) }
    }

    @Test
    fun chartModelsRejectInvalidInput() {
        assertThrows(IllegalArgumentException::class.java) { Phrase(emptyList(), 100) }
        assertThrows(IllegalArgumentException::class.java) { Phrase(listOf(Arrow(0)), -1) }
        assertThrows(IllegalArgumentException::class.java) {
            GameChart(1, 1000, listOf(Phrase(listOf(Arrow(0)), 1001)))
        }
        assertThrows(IllegalArgumentException::class.java) { GameChart(1, 1000, emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { GameChart.decode("v1;1100;1;") }
        assertThrows(IllegalArgumentException::class.java) { GameChart.decode("v1;1100;2;0@900") }
        assertFalse(GameChart.decode("v1;1100;1;0@900").phrases.isEmpty())
    }
}
