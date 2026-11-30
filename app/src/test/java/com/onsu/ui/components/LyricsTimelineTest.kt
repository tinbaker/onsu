package com.onsu.ui.components

import androidx.compose.ui.graphics.Color
import com.onsu.data.remote.LyricLine
import com.onsu.data.remote.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Phần quyết định chữ nào đang sáng: chọn dòng theo vị trí phát và tô từng từ.
 * Thuần dữ liệu — không cần Robolectric.
 */
class LyricsTimelineTest {

    private val lines = listOf(
        LyricLine(1_000L, "one"),
        LyricLine(2_000L, "two"),
        LyricLine(3_000L, "three")
    )

    @Test
    fun `line index follows playback position`() {
        assertEquals(-1, activeLyricIndex(lines, 0L))
        assertEquals(-1, activeLyricIndex(lines, 999L))
        assertEquals(0, activeLyricIndex(lines, 1_000L))
        assertEquals(1, activeLyricIndex(lines, 2_500L))
        assertEquals(2, activeLyricIndex(lines, 9_000L))
    }

    @Test
    fun `words light up on their own timestamps`() {
        val line = LyricLine(
            timeMs = 1_000L,
            text = "Hello world",
            endTimeMs = 2_000L,
            words = listOf(
                LyricWord(1_000L, 1_400L, "Hello"),
                LyricWord(1_500L, 1_900L, "world")
            )
        )

        val annotated = annotatedLyricLine(line, 1_200L, Color.Red, Color.Gray)

        assertEquals("Hello world", annotated.text)
        assertEquals(2, annotated.spanStyles.size)
        assertEquals(Color.Red, annotated.spanStyles[0].item.color)
        assertEquals(Color.Gray, annotated.spanStyles[1].item.color)
    }

    @Test
    fun `cjk words are joined without spaces`() {
        val line = LyricLine(
            timeMs = 0L,
            text = "你好世界",
            words = listOf(
                LyricWord(0L, 500L, "你好"),
                LyricWord(500L, 900L, "世界")
            )
        )

        val annotated = annotatedLyricLine(line, 600L, Color.Red, Color.Gray)

        assertEquals("你好世界", annotated.text)
        assertEquals(Color.Red, annotated.spanStyles[0].item.color)
        assertEquals(Color.Red, annotated.spanStyles[1].item.color)
    }

    @Test
    fun `syllables inside one word are not split by a space`() {
        // lyricsplus/KPOE tách "conversation" thành "conver" + "sation" (không cách),
        // còn giữa hai từ có dấu cách ở cuối syllabus. Ghép đúng phải ra
        // "And you conversation", không phải "And you conver sation".
        val line = LyricLine(
            timeMs = 0L,
            text = "And you conversation",
            words = listOf(
                LyricWord(0L, 100L, "And "),
                LyricWord(100L, 200L, "you "),
                LyricWord(200L, 300L, "conver"),
                LyricWord(300L, 400L, "sation")
            )
        )

        val annotated = annotatedLyricLine(line, 350L, Color.Red, Color.Gray)

        assertEquals("And you conversation", annotated.text)
    }

    @Test
    fun `line without word timing falls back to its text`() {
        val line = LyricLine(1_000L, "plain line")

        val annotated = annotatedLyricLine(line, 1_500L, Color.Red, Color.Gray)

        assertEquals("plain line", annotated.text)
        assertEquals(0, annotated.spanStyles.size)
    }
}
