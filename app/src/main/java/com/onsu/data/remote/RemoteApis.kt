package com.onsu.data.remote

import com.onsu.data.models.TrackSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Chỗ duy nhất quyết định "URL phát hiện tại của một bài là gì".
 *
 * Onsu chỉ còn **một** nguồn online là YouTube. Audius và kho nhạc SoundHelix dự phòng
 * đã bị gỡ: chúng cho ra một danh sách "trending" không liên quan gì tới người nghe,
 * và chính chúng là nguồn của những gợi ý vô nghĩa mà bản trước hay gặp.
 *
 * Nhạc trong máy (`TrackSource.LOCAL`) và bài đã tải đi theo đường khác: player đọc
 * thẳng `content://` từ MediaStore, không bao giờ tới đây.
 */
object RemoteMusicCatalog {

    /**
     * URL phát hiện tại cho một bài.
     *
     * YouTube: URL mà `/player` trả về sống khoảng 6 giờ, nên URL cũ trong DB (playlist,
     * bài đã thích, phiên nghe dở) **phải** được resolve lại. Phát lại URL đã hết hạn
     * chỉ nhận 403.
     */
    suspend fun resolveStreamUrl(source: TrackSource, sourceId: String, currentUrl: String): String =
        withContext(Dispatchers.IO) {
            when (source) {
                TrackSource.YOUTUBE -> {
                    val stream = YouTubeMusicSource.resolveStream(sourceId)
                    stream?.url ?: currentUrl
                }
                // Bài trong máy đọc bằng content://, không cần mạng.
                TrackSource.LOCAL -> currentUrl
                // Nguồn đã gỡ. Dòng DB cũ vẫn đọc được (xem `safeSource`), nhưng không
                // resolve lại được nữa: trả URL cũ để player tự báo lỗi thay vì im lặng.
                TrackSource.AUDIUS, TrackSource.JAMENDO -> currentUrl
            }
        }
}
