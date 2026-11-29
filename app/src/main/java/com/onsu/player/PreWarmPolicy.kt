package com.onsu.player

import com.onsu.data.models.Track
import com.onsu.data.models.TrackSource

/**
 * Quyết định bài nào cần chuẩn bị URL phát trước.
 *
 * Tách khỏi [PlayerConnection] vì đây là logic thuần: nó chỉ đọc các trường của
 * [Track], không chạm player, không chạm Android. Nhờ vậy nó test được trên JVM
 * thường — không cần Robolectric, không có native runtime để hỏng.
 *
 * Bài YouTube nằm trong queue với `audioUrl` rỗng (URL chỉ lấy được từ `/player` và
 * sống ~6 giờ), nên nếu không chuẩn bị trước thì mỗi lần chuyển bài đều phải chờ một
 * round trip, và media item đã nằm trong player với URI rỗng nên Media3 báo lỗi
 * trước khi kịp resolve.
 */
object PreWarmPolicy {

    /**
     * Ba điều kiện, mỗi điều kiện chặn một lỗi thật:
     *
     * 1. **Bài hiện tại phải đã có URL.** Nếu chưa, nó đang được resolve ở
     *    `playTracks`/`setQueueAndPlay`, và chuẩn bị ở đây sẽ gọi `/player` lần thứ hai
     *    cho cùng một videoId — vừa chậm vừa dễ bị coi là bất thường.
     * 2. **Chỉ bài YouTube còn thiếu URL.** Bài local hoặc đã tải về đã có URI sẵn;
     *    resolve lại là vô nghĩa.
     * 3. **Chỉ những bài *sau* bài hiện tại.** Bài đã phát qua thì URL mới sẽ hết hạn
     *    trước khi người dùng quay lại tới nó.
     */
    fun targets(queue: List<Track>, currentIndex: Int, count: Int): List<Track> {
        if (count <= 0) return emptyList()
        val current = queue.getOrNull(currentIndex) ?: return emptyList()
        if (current.audioUrl.isBlank()) return emptyList()
        return queue
            .drop(currentIndex + 1)
            .filter { it.source == TrackSource.YOUTUBE && it.audioUrl.isBlank() }
            .take(count)
    }
}
