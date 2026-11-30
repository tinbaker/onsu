package com.onsu.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Lời bài hát quyết định vệt chạy chữ có khớp nhạc hay không, nên phần parse được
 * khoá lại ở đây. Thuần chuỗi — không Android, không mạng.
 */
class LyricsParsingTest {

    // ---- LRC ----

    @Test
    fun `lrc lines keep their timestamps in order`() {
        val lines = Lrc.parse(
            """
            [00:12.34] Dòng thứ hai
            [00:01.50] Dòng thứ nhất
            """.trimIndent()
        )

        assertEquals(2, lines.size)
        assertEquals(1500L, lines[0].timeMs)
        assertEquals("Dòng thứ nhất", lines[0].text)
        assertEquals(12340L, lines[1].timeMs)
    }

    @Test
    fun `one lrc line may carry several timestamps`() {
        val lines = Lrc.parse("[00:10.00][01:20.00] Điệp khúc")

        assertEquals(2, lines.size)
        assertEquals(10_000L, lines[0].timeMs)
        assertEquals(80_000L, lines[1].timeMs)
        assertEquals("Điệp khúc", lines[0].text)
        assertEquals("Điệp khúc", lines[1].text)
    }

    @Test
    fun `lrc without timestamps yields nothing`() {
        assertTrue(Lrc.parse("Just a plain line\nAnother one").isEmpty())
    }

    @Test
    fun `timestamp-only lrc line is skipped`() {
        // Dòng chỉ có mốc giờ (khoảng lặng) không phải lời để hiển thị.
        assertTrue(Lrc.parse("[00:05.00]").isEmpty())
    }

    // ---- chọn nhánh parse ----

    @Test
    fun `lrc text is reported as synced`() {
        val lyrics = LyricsSource.parseLyricsText("[00:01.00] Hello", "lrclib")

        assertEquals(true, lyrics?.synced)
        assertEquals("lrclib", lyrics?.source)
    }

    @Test
    fun `plain text is reported as unsynced with full body`() {
        val lyrics = LyricsSource.parseLyricsText("line one\nline two", "youtube")

        assertEquals(false, lyrics?.synced)
        assertTrue(lyrics?.lines?.isEmpty() == true)
        assertEquals("line one\nline two", lyrics?.plainText)
    }

    @Test
    fun `blank input yields null`() {
        assertNull(LyricsSource.parseLyricsText("   \n  ", "x"))
    }

    // ---- TTML: mốc kết thúc dòng ----

    @Test
    fun `ttml paragraph end time is captured`() {
        val ttml = """
            <tt><body><div>
              <p begin="1.500" end="3.250">Hello <span>world</span></p>
              <p begin="4.000">No end attribute</p>
            </div></body></tt>
        """.trimIndent()

        val lyrics = LyricsSource.parseLyricsText(ttml, "unison")

        assertEquals(true, lyrics?.synced)
        val lines = lyrics!!.lines
        assertEquals(2, lines.size)
        assertEquals(1500L, lines[0].timeMs)
        assertEquals(3250L, lines[0].endTimeMs)
        assertEquals("Hello world", lines[0].text)
        // Thiếu end= thì để null, UI tự ước lượng — không được bịa mốc.
        assertEquals(4000L, lines[1].timeMs)
        assertNull(lines[1].endTimeMs)
    }

    // ---- TTML: mốc từng từ cho karaoke ----

    @Test
    fun `ttml word spans keep per-word timing`() {
        val ttml = """
            <tt><body><div>
              <p begin="10.000" end="12.000">
                <span begin="10.000" end="10.400">Hello </span>
                <span begin="10.400" end="10.900">world</span>
              </p>
            </div></body></tt>
        """.trimIndent()

        val line = LyricsSource.parseLyricsText(ttml, "boidu")!!.lines.single()

        assertEquals("Hello world", line.text)
        assertEquals(2, line.words.size)
        assertEquals(10_000L, line.words[0].timeMs)
        assertEquals(10_400L, line.words[0].endTimeMs)
        assertEquals("Hello", line.words[0].text.trim())
        assertEquals(10_400L, line.words[1].timeMs)
        assertEquals("world", line.words[1].text.trim())
        // Mốc dòng vẫn lấy từ <p>, không bị mốc từ đầu tiên ghi đè.
        assertEquals(10_000L, line.timeMs)
        assertEquals(12_000L, line.endTimeMs)
    }

    @Test
    fun `ttml without word spans leaves words empty`() {
        val ttml = """<tt><body><p begin="1.000" end="2.000">Just a line</p></body></tt>"""

        val line = LyricsSource.parseLyricsText(ttml, "unison")!!.lines.single()

        assertEquals("Just a line", line.text)
        assertTrue(line.words.isEmpty())
    }

    @Test
    fun `unsynced ttml becomes plain text without tags`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" itunes:timing="None">
              <body><div>
                <p>Dòng một</p>
                <p>Dòng hai &amp; ba</p>
              </div></body>
            </tt>
        """.trimIndent()

        val lyrics = LyricsSource.parseLyricsText(ttml, "boidu")!!

        assertEquals(false, lyrics.synced)
        assertEquals("Dòng một\nDòng hai & ba", lyrics.plainText)
        assertTrue(lyrics.plainText.none { it == '<' })
    }

    // ---- parse thời gian ----

    @Test
    fun `time parsing accepts the formats the providers actually send`() {
        assertEquals(1500L, LyricsSource.parseTimeToMs("1.5"))
        assertEquals(83_000L, LyricsSource.parseTimeToMs("1:23"))
        assertEquals(83_500L, LyricsSource.parseTimeToMs("1:23.5"))
        assertEquals(3_723_000L, LyricsSource.parseTimeToMs("1:02:03"))
        assertEquals(600L, LyricsSource.parseTimeToMs("600"))
        assertEquals(0L, LyricsSource.parseTimeToMs(""))
    }

    @Test
    fun `lyric line without end time defaults to null`() {
        val line = LyricLine(1000L, "text")

        assertNull(line.endTimeMs)
    }
}
