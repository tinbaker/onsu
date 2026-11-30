package com.onsu.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class KaraokeAudioProcessorTest {

    private val format = AudioProcessor.AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT)

    @After
    fun tearDown() {
        KaraokeMode.setEnabled(false)
    }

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

    @Test
    fun `disabled processor passes the samples through unchanged`() {
        val processor = KaraokeAudioProcessor()
        KaraokeMode.setEnabled(false)
        processor.configure(format)
        assertTrue(processor.isActive())

        processor.queueInput(stereoBuffer(1000, 2000, 3000, 4000))
        val output = processor.getOutput()

        assertEquals(listOf(1000, 2000, 3000, 4000), readShorts(output))
        // Mỗi buffer chỉ được lấy ra một lần; lần sau phải rỗng.
        assertEquals(0, processor.getOutput().remaining())
    }

    @Test
    fun `enabled processor removes the centre and keeps the sides`() {
        val processor = KaraokeAudioProcessor()
        KaraokeMode.setEnabled(true)
        processor.configure(format)

        processor.queueInput(stereoBuffer(1000, 1000, 1000, -1000))
        val output = processor.getOutput()

        // Frame 1 giống nhau ở hai kênh → mất; frame 2 lệch kênh → còn.
        assertEquals(listOf(0, 0, 2000, 2000), readShorts(output))
    }

    @Test
    fun `mono input bypasses the processor`() {
        val processor = KaraokeAudioProcessor()
        val mono = AudioProcessor.AudioFormat(44_100, 1, C.ENCODING_PCM_16BIT)

        processor.configure(mono)

        assertFalse(processor.isActive())
    }

    @Test
    fun `end of stream is reported only after the last output is drained`() {
        val processor = KaraokeAudioProcessor()
        processor.configure(format)
        processor.queueInput(stereoBuffer(1, 2))
        processor.queueEndOfStream()

        assertFalse(processor.isEnded())
        processor.getOutput()
        assertTrue(processor.isEnded())
    }

    private fun stereoBuffer(vararg samples: Int): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(samples.size * Short.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
        for (sample in samples) buffer.putShort(sample.toShort())
        buffer.flip()
        return buffer
    }

    private fun readShorts(buffer: ByteBuffer): List<Int> {
        val shorts = buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
        return buildList {
            while (shorts.hasRemaining()) add(shorts.get().toInt())
        }
    }
}
