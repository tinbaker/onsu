package com.onsu

import com.onsu.data.models.TasteLevel
import com.onsu.data.models.Track
import com.onsu.data.models.TrackSource
import com.onsu.scoring.AffinityModel
import com.onsu.scoring.QueueManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Khôi phục gu từ log đã lưu.
 *
 * Đây là phần dễ sai âm thầm nhất của P5: nếu `restoreHistory` không nạp đúng thứ tự
 * hoặc không dùng lại đúng khoá, app vẫn chạy — chỉ là mỗi lần mở lại quên sạch gu,
 * và người dùng cảm thấy "app không hiểu mình" mà không biết vì sao. Test này khoá
 * hành vi đó lại.
 */
class HistoryRestoreTest {

    private val NOW = 1_000_000_000_000L

    private fun track(id: String, artist: String, genre: String = "pop") = Track(
        id = id,
        title = "Song $id",
        artist = artist,
        durationMs = 200_000L,
        genre = genre,
        source = TrackSource.YOUTUBE,
        sourceId = "vid_$id"
    )

    private fun entry(
        trackId: String,
        artistKey: String,
        genreKey: String = "pop",
        completion: Float = 1f,
        liked: Boolean = false,
        atMs: Long
    ) = QueueManager.HistoryEntry(
        trackId = trackId,
        artistKey = artistKey,
        artistName = artistKey,
        genreKey = genreKey,
        completionRatio = completion,
        liked = liked,
        playedAtMs = atMs
    )

    @Test
    fun `restored history changes the first recommendation of the next launch`() {
        val manager = QueueManager(
            AffinityModel(sampler = { a, b -> a / (a + b) }, clock = { NOW })
        )
        // Ba lần nghe trọn "Loved", cách đây vài giờ.
        manager.restoreHistory(
            listOf(
                entry("a1", "loved", atMs = NOW - 3_600_000L),
                entry("a2", "loved", atMs = NOW - 3_500_000L),
                entry("a3", "loved", atMs = NOW - 3_400_000L)
            )
        )

        val pool = listOf(track("x", "Loved"), track("y", "Unknown"))
        val batch = manager.buildBatch(pool, TasteLevel.BALANCED, 2, emptySet())

        assertEquals("Loved", batch.first().artist)
    }

    @Test
    fun `restored history keeps the repeat signal intact`() {
        // Repeat trong 24h là tín hiệu mạnh. Nó chỉ hoạt động nếu log được nạp theo
        // đúng thứ tự thời gian tăng dần.
        val manager = QueueManager(
            AffinityModel(sampler = { a, b -> a / (a + b) }, clock = { NOW })
        )
        manager.restoreHistory(
            listOf(
                entry("r1", "repeat-artist", completion = 0.2f, atMs = NOW - 7_200_000L),
                entry("r2", "repeat-artist", completion = 0.2f, atMs = NOW - 3_600_000L)
            )
        )

        val batch = manager.buildBatch(
            listOf(track("r", "Repeat Artist"), track("z", "Nobody")),
            TasteLevel.BALANCED,
            2,
            emptySet()
        )

        assertEquals("Repeat Artist", batch.first().artist)
    }

    @Test
    fun `restoring nothing leaves the model untouched`() {
        val manager = QueueManager(
            AffinityModel(sampler = { a, b -> a / (a + b) }, clock = { NOW })
        )
        manager.restoreHistory(emptyList())

        val batch = manager.buildBatch(
            listOf(track("x", "A"), track("y", "B")),
            TasteLevel.BALANCED,
            2,
            emptySet()
        )
        assertEquals(2, batch.size)
    }

    @Test
    fun `genres restored from history also steer the order`() {
        val manager = QueueManager(
            AffinityModel(sampler = { a, b -> a / (a + b) }, clock = { NOW })
        )
        // Nghệ sĩ khác nhau nhưng cùng thể loại "lofi": chỉ tín hiệu thể loại mới
        // phân biệt được hai bài dưới đây.
        repeat(4) { index ->
            manager.restoreHistory(
                listOf(entry("g$index", "artist-$index", genreKey = "lofi", atMs = NOW - index * 1000L))
            )
        }

        val batch = manager.buildBatch(
            listOf(track("p", "Pop Artist", genre = "pop"), track("l", "Lofi Artist", genre = "lofi")),
            TasteLevel.BALANCED,
            2,
            emptySet()
        )

        assertEquals("lofi", batch.first().genre)
    }

    @Test
    fun `clearing the queue also forgets the restored history`() {
        val manager = QueueManager(
            AffinityModel(sampler = { a, b -> a / (a + b) }, clock = { NOW })
        )
        manager.restoreHistory(listOf(entry("a1", "loved", atMs = NOW - 1000L)))
        manager.clearQueue()

        // Sau khi đổi tài khoản, gu của người trước không được ảnh hưởng người mới.
        val reasons = manager.reasons.value
        assertTrue(reasons.isEmpty())

        val batch = manager.buildBatch(
            listOf(track("x", "Loved"), track("y", "Other")),
            TasteLevel.BALANCED,
            2,
            emptySet()
        )
        // Không còn bằng chứng nào: mọi lý do phải quay về "mới cho bạn".
        assertTrue(
            batch.all { manager.reasons.value[it.id] == AffinityModel.Reason.NewForYou }
        )
    }
}
