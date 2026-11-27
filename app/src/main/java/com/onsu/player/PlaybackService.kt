package com.onsu.player

import android.app.PendingIntent
import android.content.Context
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.onsu.data.remote.YouTubeMusicSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    /**
     * Scope riêng cho việc resolve lại URL YouTube khi gặp lỗi giữa chừng.
     *
     * Không dùng main scope của Activity: service sống độc lập với UI, và một
     * lần resolve lại có thể kéo dài hơn vòng đời màn hình.
     */
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * `mediaId` của bài YouTube đã được resolve lại một lần cho lỗi hiện tại.
     *
     * Chỉ resolve lại **đúng một lần** cho mỗi bài: URL sống ~6 giờ nên hết hạn
     * giữa chừng là hợp lý, còn lặp lại vô hạn sẽ thành vòng request vô ích.
     */
    private var refreshedMediaId: String? = null

    companion object {
        private const val TAG = "PlaybackService"
        private const val YOUTUBE_ID_PREFIX = "yt_"

        internal fun createDataSourceFactory(context: Context): DefaultDataSource.Factory {
            val http = DefaultHttpDataSource.Factory()
                .setUserAgent("MixtapeMusic/1.0 (Android; Media3)")
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(15000)
            // YouTube phải đọc bằng bounded range (GET trần bị 403), nên factory
            // chọn nguồn dữ liệu theo host: googlevideo -> đọc theo chunk,
            // host khác -> HTTP client mặc định của Media3 như trước.
            return DefaultDataSource.Factory(context, AdaptiveDataSourceFactory(http))
        }
    }

    override fun onCreate() {
        super.onCreate()

        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .build()

        // Dispatch content:// and file:// to the device resolver; retain the custom
        // HTTP factory for online streams. An HTTP-only factory cannot play local audio.
        val dataSourceFactory = createDataSourceFactory(this)
        val mediaSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(dataSourceFactory)

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, true) // handleAudioBecomingNoisy = true
            .setHandleAudioBecomingNoisy(true)
            .build()

        // Auto recovery on track failure
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // Qua bài khác thì mở lại hạn mức resolve-lại-1-lần cho bài mới.
                // Giữ nguyên khi chính bài đang lỗi được thay media item (chính là
                // bước phục hồi ở dưới), nếu không sẽ thành vòng lặp.
                if (mediaItem?.mediaId != refreshedMediaId) refreshedMediaId = null
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.e(TAG, "ExoPlayer playback error: [${error.errorCodeName}] ${error.message}", error)

                // URL YouTube sống ~6 giờ: gặp lỗi I/O giữa chừng thì resolve lại
                // URL mới rồi seek về đúng chỗ đang nghe, thay vì bỏ bài. Chỉ thử
                // một lần cho mỗi bài — hết hạn thật thì không có gì để cứu.
                if (tryRefreshYouTubeStream(player, error)) return

                // If a source/HTTP error occurs on a track, auto advance to next track so player doesn't stall
                // Do not silently replace a selected local file with another song.
                // The controller exposes the failure so the UI can explain it.
                if (player.currentMediaItem?.localConfiguration?.uri?.scheme in listOf("http", "https") &&
                    player.hasNextMediaItem()
                ) {
                    Log.w(TAG, "Auto-skipping failing track to next available media item")
                    player.seekToNextMediaItem()
                    player.prepare()
                    player.play()
                }
            }
        })

        val sessionActivityPendingIntent = packageManager
            ?.getLaunchIntentForPackage(packageName)
            ?.let { sessionIntent ->
                PendingIntent.getActivity(
                    this,
                    0,
                    sessionIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            }

        mediaSession = MediaSession.Builder(this, player)
            .apply {
                if (sessionActivityPendingIntent != null) {
                    setSessionActivity(sessionActivityPendingIntent)
                }
            }
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    /**
     * Gặp lỗi I/O trên bài YouTube: lấy URL mới rồi phát tiếp từ đúng chỗ đang nghe.
     *
     * Trả `true` khi đã nhận xử lý (kể cả khi đang resolve), để listener không
     * đồng thời nhảy sang bài kế tiếp.
     */
    private fun tryRefreshYouTubeStream(player: ExoPlayer, error: PlaybackException): Boolean {
        val retryable = error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED
        if (!retryable) return false

        val item = player.currentMediaItem ?: return false
        val mediaId = item.mediaId
        if (!mediaId.startsWith(YOUTUBE_ID_PREFIX)) return false
        if (refreshedMediaId == mediaId) return false

        // Đánh dấu TRƯỚC khi gọi mạng để lỗi lặp lại (resolve ra URL cũng hỏng)
        // không tạo vòng lặp.
        refreshedMediaId = mediaId
        val videoId = mediaId.removePrefix(YOUTUBE_ID_PREFIX)
        val index = player.currentMediaItemIndex
        val resumeMs = player.currentPosition.coerceAtLeast(0L)

        serviceScope.launch {
            val stream = try {
                YouTubeMusicSource.refreshStream(videoId)
            } catch (refreshError: Exception) {
                Log.w(TAG, "YouTube re-resolve failed: " + refreshError.message)
                null
            }
            if (stream == null) {
                // Không cứu được: để lượt lỗi kế tiếp (hoặc seek của người dùng)
                // xử lý tiếp, không tự nhảy bài.
                Log.w(TAG, "YouTube re-resolve returned nothing; leaving the track paused")
                return@launch
            }
            val replacement = item.buildUpon()
                .setUri(stream.url)
                .setMimeType(YouTubeMusicSource.normalizeMimeType(stream.mimeType))
                .build()
            player.replaceMediaItem(index, replacement)
            player.seekTo(index, resumeMs)
            player.prepare()
            player.play()
            Log.i(TAG, "YouTube stream refreshed, resuming at " + resumeMs + " ms")
        }
        return true
    }

    override fun onDestroy() {
        serviceScope.cancel()
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }
}
