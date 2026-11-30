package com.onsu.data.remote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Fixture lấy đúng hình dạng API lyricsplus v2 đo ngày 2026-11-30: `lyrics` nằm ở
 * gốc (không phải `data.lyrics`), mỗi dòng có `syllabus[]` với `time`/`duration`
 * riêng cho từng từ. Parser cũ đọc `data.lyrics` nên nguồn im lặng trả null.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LyricsPlusParsingTest {

    private fun response(): JSONObject = JSONObject(
        """
        {
          "type": "lyrics",
          "metadata": {"totalDuration": "0:04.000"},
          "lyrics": [
            {
              "time": 1000,
              "duration": 1000,
              "text": "Hello world",
              "syllabus": [
                {"time": 1000, "duration": 300, "text": "Hello "},
                {"time": 1300, "duration": 400, "text": "world"}
              ]
            },
            {
              "time": 3000,
              "duration": 800,
              "text": "Second line"
            }
          ]
        }
        """.trimIndent()
    )

    @Test
    fun `top level lyrics are read and syllabus becomes words`() {
        val lyrics = LyricsSource.parseLyricsPlus(response(), durationMs = 4000L)

        assertNotNull(lyrics)
        assertEquals(true, lyrics?.synced)
        assertEquals("lyricsplus", lyrics?.source)
        val lines = lyrics!!.lines
        assertEquals(2, lines.size)
        assertEquals("Hello world", lines[0].text)
        assertEquals(2, lines[0].words.size)
        assertEquals(1000L, lines[0].words[0].timeMs)
        assertEquals(1300L, lines[0].words[1].timeMs)
        assertEquals(1700L, lines[0].words[1].endTimeMs)
        assertEquals("Hello", lines[0].words[0].text.trim())
        // Giữ dấu cách cuối từ để UI ghép "Hello world" đúng; nếu trim hết thì
        // "conver" + "sation" sẽ thành "conver sation".
        assertTrue(lines[0].words[0].text.endsWith(" "))
        assertEquals(1000L, lines[0].timeMs)
        assertEquals(2000L, lines[0].endTimeMs)
        // Dòng không có syllabus vẫn giữ mốc dòng và không bịa từ.
        assertEquals("Second line", lines[1].text)
        assertTrue(lines[1].words.isEmpty())
    }

    @Test
    fun `old data wrapper is still accepted`() {
        val wrapped = JSONObject()
            .put("data", response())

        val lyrics = LyricsSource.parseLyricsPlus(wrapped, durationMs = 4000L)

        assertEquals(2, lyrics?.lines?.size)
    }

    @Test
    fun `duration mismatch rejects the match`() {
        val lyrics = LyricsSource.parseLyricsPlus(response(), durationMs = 240_000L)

        assertEquals(null, lyrics)
    }
}
