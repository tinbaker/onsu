package com.onsu.player

import org.junit.Assert.assertEquals
import org.junit.Test

class KaraokeAudioProcessorTest {

    @Test
    fun `centre vocal cancels when both channels are equal`() {
        assertEquals(0, centreRemovedSample(1234, 1234).toInt())
    }

    @Test
    fun `side content survives`() {
        // Kênh trái dương, phải âm: nhạc cụ lệch kênh được giữ.
        assertEquals(2000, centreRemovedSample(1000, -1000).toInt())
    }

    @Test
    fun `result is clamped to 16 bit`() {
        assertEquals(Short.MAX_VALUE.toInt(), centreRemovedSample(30_000, -30_000).toInt())
        assertEquals(Short.MIN_VALUE.toInt(), centreRemovedSample(-30_000, 30_000).toInt())
    }
}
