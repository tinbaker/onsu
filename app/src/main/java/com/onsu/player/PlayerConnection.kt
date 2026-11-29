package com.onsu.player

import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.onsu.data.download.DownloadStore
import com.onsu.data.models.Track
import com.onsu.data.models.TrackSource
import com.onsu.i18n.tr
import com.onsu.scoring.QueueManager
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PlayerConnection(
    private val context: Context,
    private val queueManager: QueueManager,
    private val scope: CoroutineScope,
    /**
     * Giải URL phát cho bài cần resolve trước khi vào queue.
     *
     * Bài YouTube lúc tìm kiếm **chưa có URL phát**: URL đó chỉ lấy được từ
     * `/player` và sống chừng 6 giờ. Không resolve trước thì media item mang
     * URI rỗng và player báo lỗi ngay khi bấm phát.
     */
    private val trackResolver: (suspend (Track) -> Track)? = null,
    /**
     * Gọi mỗi khi một bài kết thúc (chuyển bài hoặc hết hàng đợi).
     *
     * Tách khỏi việc ghi DB: lớp này chỉ biết "bài nào, đã phát bao nhiêu", còn việc
     * lưu thuộc về repository. Nhờ vậy tầng player không phụ thuộc Room, và test
     * `QueueReconcilerTest`/`YouTubeDataSourceTest` không phải dựng database.
     *
     * Được gọi trên main thread — người nhận phải tự chuyển sang IO.
     */
    private val onPlayRecorded: ((Track, Float) -> Unit)? = null
) {
    private var controllerFuture: ListenableFuture<MediaController>? = null
    var controller: MediaController? = null
        private set

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _currentPositionMs = MutableStateFlow(0L)
    val currentPositionMs: StateFlow<Long> = _currentPositionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _playbackError = MutableStateFlow<String?>(null)
    val playbackError: StateFlow<String?> = _playbackError.asStateFlow()

    /**
     * Media3 `STATE_ENDED` for the current media item list.
     *
     * The rhythm game uses this to finish a run early instead of guessing from the
     * 250 ms position ticker (which would be both late and ambiguous after a pause).
     * It is reset whenever a new queue is installed or playback starts again.
     */
    private val _playbackEnded = MutableStateFlow(false)
    val playbackEnded: StateFlow<Boolean> = _playbackEnded.asStateFlow()

    private var positionTickerJob: Job? = null
    private var queueObserverJob: Job? = null

    /** Lần chuẩn bị URL gần nhất; huỷ khi queue đổi để không resolve URL đã lỗi thời. */
    private var preWarmJob: Job? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _isPlaying.value = isPlaying
            if (isPlaying) {
                startPositionTicker()
            } else {
                // Đóng băng mốc nội suy: sau pause, interpolatedPositionMs phải trả về
                // đúng vị trí tick cuối chứ không cộng thêm thời gian trôi tiếp.
                tickerRunning = false
                tickerAnchorPositionMs = controller?.currentPosition?.coerceAtLeast(0L)
                    ?: tickerAnchorPositionMs
                positionTickerJob?.cancel()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val player = controller ?: return
            _durationMs.value = player.duration.coerceAtLeast(0L)
            _currentPositionMs.value = player.currentPosition.coerceAtLeast(0L)
            _playbackEnded.value = playbackState == Player.STATE_ENDED
            // Chỉ ghi "nghe hết" khi hết cả hàng đợi. Hết *một bài* thì đi qua
            // `onMediaItemTransition`, nơi vị trí đã được đo trước khi bài bị thay.
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            android.util.Log.e(
                "PlayerConnection",
                "Playback error: ${error.errorCodeName} - ${error.message}",
                error
            )
            _isPlaying.value = false
            // Lỗi phát không phải "người dùng bỏ qua": chấm 0 sẽ dạy mô hình rằng gu
            // của họ không hợp bài này, trong khi thật ra mạng hỏng. Không ghi gì cả.
            val track = queueManager.currentTrack
            val reason = when (error.errorCode) {
                androidx.media3.common.PlaybackException.ERROR_CODE_IO_NO_PERMISSION ->
                    tr(
                        "No permission to read audio. Grant it in app settings.",
                        "Chưa có quyền đọc âm thanh. Hãy cấp quyền trong Cài đặt ứng dụng."
                    )
                androidx.media3.common.PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
                    tr(
                        "This file is no longer on the device. Rescan your library.",
                        "Tệp không còn trên máy. Hãy quét lại thư viện."
                    )
                else -> tr(
                    "Couldn't read the file, or this audio format isn't supported.",
                    "Không đọc được tệp hoặc định dạng âm thanh chưa được hỗ trợ."
                )
            }
            _playbackError.value = "${track?.title ?: tr("Track", "Bài hát")}: $reason"
            // PlaybackService alone owns recovery; two listeners skipping the
            // same error could otherwise jump past the user's selected song.
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val player = controller ?: return

            // Ghi nhận bài VỪA kết thúc TRƯỚC khi index của queue đổi.
            //
            // Đây là chỗ hai bug của bản cũ được sửa:
            //
            // 1. `recordComplete` trước đây chỉ chạy khi `STATE_ENDED`, tức khi hết
            //    *cả* hàng đợi — nên gần như không bao giờ chạy. Hết một bài là
            //    chuyển bài, mà chuyển bài thì không đi qua nhánh đó.
            // 2. `recordSkip` trước đây chỉ nhận id, không có vị trí. "Bỏ ở giây 8" và
            //    "bỏ ở 90%" vì thế bị chấm giống nhau.
            //
            // Giờ mỗi lần chuyển bài đều chấm theo tỉ lệ đã phát thật.
            recordOutgoingPlay()

            _playbackError.value = null
            _playbackEnded.value = false
            _currentPositionMs.value = 0L
            _durationMs.value = player.duration.coerceAtLeast(0L)

            // Bài cũ đã được ghi nhận ở trên nên việc chuyển index không cần ghi nữa.
            playedPositionMs = 0L
            playedDurationMs = 0L

            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                // Chuyển bài tự động: queue tự tiến và có thể nạp thêm đuôi.
                queueManager.moveToNextTrack()
            } else {
                // Người dùng bấm next/prev hoặc seek sang bài khác: player là nguồn sự thật,
                // kéo index của queue theo để hai bên không lệch.
                queueManager.selectTrackIndex(player.currentMediaItemIndex)
            }

            // Vừa đổi bài là lúc phải lo cho bài **kế tiếp**: chuẩn bị URL cho hai bài
            // sắp tới để lần bấm next sau không phải chờ, và để media item không còn
            // URI rỗng khi player tự nhảy sang.
            refreshPreWarm()

            // Nếu bài vừa nhảy tới vẫn chưa có URL (ví dụ người dùng bấm next trước khi
            // pre-warm kịp xong), resolve ngay tại đây. Không có bước này thì player đã
            // ở bài mới với URI rỗng và sẽ ném `FILE_NOT_FOUND` — thấy thật trên máy ảo
            // khi bấm next. Thà khựng một nhịp còn hơn báo lỗi.
            resolveCurrentIfMissing(player)
        }
    }

    /** Áp pre-warm theo trạng thái hiện tại của player (bài nào đang phát). */
    private fun refreshPreWarm() {
        val player = controller ?: return
        val queue = queueManager.queueState.value
        if (queue.isEmpty()) return
        val currentId = player.currentMediaItem?.mediaId ?: return
        val index = queue.indexOfFirst { it.id == currentId }
        if (index < 0) return
        schedulePreWarm(player, queue, index)
    }

    /**
     * Resolve URL cho **bài đang phát** nếu nó còn rỗng, rồi thay tại chỗ.
     *
     * Bài đang phát không thể "vá" bằng `replaceMediaItem` mà không làm player nạp
     * lại — nhưng nạp lại đúng bài đó vẫn tốt hơn nhiều so với dừng hẳn vì lỗi nguồn.
     */
    private fun resolveCurrentIfMissing(player: MediaController) {
        val resolver = trackResolver ?: return
        val index = player.currentMediaItemIndex
        if (index !in 0 until player.mediaItemCount) return
        val item = player.getMediaItemAt(index)
        if (item.localConfiguration?.uri?.toString()?.isNotBlank() == true) return

        val track = queueManager.queueState.value.firstOrNull { it.id == item.mediaId } ?: return
        if (track.source != TrackSource.YOUTUBE || track.audioUrl.isNotBlank()) return

        scope.launch {
            val resolved = resolveTrackSafe(track) ?: return@launch
            if (resolved.audioUrl.isBlank()) return@launch
            // Ghi URL về queue trước khi vá player: PreWarmPolicy đọc queue, không đọc
            // media item — không ghi lại thì bài này vẫn bị coi là "chưa chuẩn bị".
            queueManager.updateResolvedTrack(resolved)
            withContext(Dispatchers.Main) {
                // Người dùng có thể đã chuyển sang bài khác trong lúc chờ. So cả index
                // lẫn mediaId: queue đổi bài là index vẫn có thể trùng số cũ nhưng item
                // tại đó đã là bài khác — vá bằng index trần là gán nhầm URL cho bài
                // khác và player phát sai bài so với giao diện.
                if (player.currentMediaItemIndex != index) return@withContext
                if (player.getMediaItemAt(index).mediaId != resolved.id) return@withContext
                player.replaceMediaItem(index, mediaItemFor(resolved))
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                // Chỉ tiếp tục khi player ĐANG có ý phát (playWhenReady). Hàm này chạy
                // trong cả hai tình huống: người dùng nhảy sang bài chưa resolve (ý
                // phát đã có — play() giữ nhịp), và lúc mới dựng queue sau onboarding
                // (không autoplay — play() trần ở đây chính là lỗi "nhạc tự vang lên
                // ngay sau onboard dù chưa ai bấm bài nào").
                if (player.playWhenReady) player.play()
                refreshPreWarm()
            }
        }
    }

    /**
     * Vị trí/phần dài của bài đang phát, cập nhật theo ticker.
     *
     * Cần giữ lại vì lúc `onMediaItemTransition` bắn ra thì player **đã** ở bài mới:
     * đọc `player.currentPosition` lúc đó sẽ ra 0, và mọi lần nghe đều bị chấm là
     * "bỏ ngay". Phải lấy giá trị của bài cũ trước khi nó bị thay.
     */
    private var playedPositionMs: Long = 0L
    private var playedDurationMs: Long = 0L

    /**
     * Chấm điểm lần nghe vừa kết thúc theo tỉ lệ hoàn thành.
     *
     * Dùng tỉ lệ chứ không dùng mốc thời gian tuyệt đối: bài 30 giây nghe 25 giây là
     * gần hết, còn bài 5 phút nghe 25 giây là bỏ ngang — hai chuyện hoàn toàn khác
     * nhau, mà bản cũ chấm cùng một cờ.
     */
    private fun recordOutgoingPlay() {
        val track = queueManager.currentTrack ?: return
        val duration = playedDurationMs.takeIf { it > 0L } ?: return
        val position = playedPositionMs.coerceIn(0L, duration)
        val ratio = position.toFloat() / duration.toFloat()

        // Mô hình gu học ngay trong RAM (rẻ, đồng bộ).
        queueManager.recordPlay(track, ratio)
        // Lưu xuống đĩa để lần mở app sau không mất — người nhận tự chuyển sang IO.
        onPlayRecorded?.invoke(track, ratio)
    }

    fun connectAsync(onConnected: (() -> Unit)? = null) {
        if (controller != null) {
            onConnected?.invoke()
            return
        }

        val sessionToken = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture = future

        future.addListener(
            {
                try {
                    val mediaController = future.get()
                    controller = mediaController
                    mediaController.addListener(playerListener)
                    _isConnected.value = true
                    _isPlaying.value = mediaController.isPlaying
                    _currentPositionMs.value = mediaController.currentPosition.coerceAtLeast(0L)
                    _durationMs.value = mediaController.duration.coerceAtLeast(0L)

                    onConnected?.invoke()
                } catch (_: Exception) {
                    _isConnected.value = false
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    /**
     * Gắn queue vào player: mọi thay đổi của [QueueManager] được phản chiếu sang
     * danh sách media item của ExoPlayer bằng add/remove — không dùng setMediaItems
     * nên không làm gián đoạn bài đang phát.
     *
     * Đây chính là chỗ trước kia bị thiếu: queue có nạp thêm bài nhưng player
     * không bao giờ được báo, nên app dừng ở bài thứ 20.
     */
    fun attachQueue() {
        if (queueObserverJob != null) return

        queueObserverJob = scope.launch(Dispatchers.Main) {
            combine(queueManager.queueState, queueManager.currentIndex) { queue, index ->
                queue to index
            }.collect { (queue, index) ->
                applyReconcile(queue, index)
            }
        }
    }

    private fun applyReconcile(queue: List<Track>, queueIndex: Int) {
        val player = controller ?: return

        val playerIds = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
        val ops = QueueReconciler.computeOps(
            playerIds = playerIds,
            playerCurrentIndex = player.currentMediaItemIndex,
            queue = queue,
            queueCurrentIndex = queueIndex
        )
        if (ops.isEmpty()) {
            // Không có gì để vá, nhưng vẫn có thể có việc phải làm: pre-warm. Trước đây
            // hàm này `return` ngay ở đây, nên pre-warm **gần như không bao giờ chạy** —
            // queue chỉ đổi lúc mở app, còn trong lúc nghe thì ops luôn rỗng. Đó là lý
            // do bấm next vẫn rơi vào bài chưa có URL.
            refreshPreWarm()
            return
        }

        for (op in ops) {
            when (op) {
                is QueueOp.FullReset -> {
                    player.setMediaItems(
                        queue.map { mediaItemFor(it) },
                        op.startIndex,
                        0L
                    )
                    prepareWhenResolvable(player, op.startIndex)
                }

                is QueueOp.TrimHead -> player.removeMediaItems(0, op.count)

                is QueueOp.TrimTail ->
                    player.removeMediaItems(op.fromIndex, player.mediaItemCount)

                is QueueOp.AppendTail -> player.addMediaItems(
                    op.fromIndex,
                    op.tracks.map { mediaItemFor(it) }
                )
            }
        }

        // Sau khi player đã khớp queue, chuẩn bị URL cho vài bài sắp tới. Dùng
        // `refreshPreWarm` (đọc index từ player) thay vì `queueIndex` của queue: sau
        // `TrimHead`, hai chỉ số này chỉ bằng nhau khi mọi op đã áp xong đúng thứ tự —
        // player mới là nguồn sự thật về "đang ở bài nào".
        refreshPreWarm()
    }

    /**
     * `prepare()` một danh sách vừa cài vào player, nhưng **chỉ khi bài bắt đầu đã có
     * URI**. Bài YouTube chưa resolve mà prepare ngay là ném
     * `ERROR_CODE_IO_FILE_NOT_FOUND` trước khi kịp resolve — lỗi đúng như bản trước
     * đã né trong `setQueue` mà nhánh `FullReset` bỏ sót, và đó là đường bấm-phát
     * chính của Discover (chọn bài → queue dựng lại toàn bộ → prepare).
     *
     * Bài chưa có URI thì resolve xong mới prepare. Không tự `play()`: reconciler chỉ
     * dựng lại danh sách, còn phát hay dừng thuộc về lệnh của UI (`play*()`) — giữ
     * nguyên `playWhenReady` là đúng ý người dùng.
     */
    private fun prepareWhenResolvable(player: MediaController, startIndex: Int) {
        if (startIndex !in 0 until player.mediaItemCount) return
        val item = player.getMediaItemAt(startIndex)
        if (item.localConfiguration?.uri?.toString()?.isNotBlank() == true) {
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            return
        }

        val track = queueManager.queueState.value.firstOrNull { it.id == item.mediaId }
            ?: return
        if (track.source != TrackSource.YOUTUBE) {
            // Bài local thiếu URI là lỗi dữ liệu — không có gì resolve được, giữ IDLE
            // và để lệnh phát kế tiếp của UI báo lỗi rõ ràng.
            return
        }
        val resolver = trackResolver ?: return

        scope.launch {
            val resolved = resolveTrackSafe(track)
            if (resolved == null) {
                Log.w("PlayerConnection", "resolve on reconcile failed")
                _playbackError.value = track.unplayableReason
                    ?: tr("Couldn't play this track right now.", "Không phát được bài này lúc này.")
                return@launch
            }
            if (resolved.audioUrl.isBlank()) {
                _playbackError.value = resolved.unplayableReason
                    ?: tr("Couldn't play this track right now.", "Không phát được bài này lúc này.")
                return@launch
            }
            queueManager.updateResolvedTrack(resolved)
            withContext(Dispatchers.Main) {
                // Queue có thể đã đổi trong lúc chờ resolve: chỉ vá khi item vẫn nằm
                // đúng chỗ, nếu không sẽ thay nhầm bài khác.
                if (startIndex >= player.mediaItemCount) return@withContext
                if (player.getMediaItemAt(startIndex).mediaId != resolved.id) return@withContext
                player.replaceMediaItem(startIndex, mediaItemFor(resolved))
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                refreshPreWarm()
            }
        }
    }

    /**
     * Chuẩn bị trước URL phát cho [PRE_WARM_COUNT] bài kế tiếp.
     *
     * Bài trong queue được dựng với `audioUrl` rỗng — URL chỉ lấy được từ `/player`
     * và sống khoảng 6 giờ. Nếu không chuẩn bị trước thì mỗi lần chuyển bài đều phải
     * chờ một round trip, và tệ hơn: media item đã nằm trong player với URI rỗng nên
     * Media3 báo lỗi *trước khi* kịp resolve.
     *
     * Chỉ làm cho [PRE_WARM_COUNT] bài gần nhất: resolve cả queue 20 bài là 20 request
     * ngay lúc mở app, trong khi phần lớn sẽ không bao giờ được phát tới.
     */
    private fun schedulePreWarm(player: MediaController, queue: List<Track>, currentIndex: Int) {
        val resolver = trackResolver ?: return
        val upcoming = PreWarmPolicy.targets(queue, currentIndex, PRE_WARM_COUNT)
        if (upcoming.isEmpty()) return

        preWarmJob?.cancel()
        preWarmJob = scope.launch {
            upcoming.forEach { track ->
                // Tuần tự, không song song: pre-warm là việc nền, không được tranh
                // băng thông với bài đang phát. Resolve xong thì vá URL vào media item
                // đang có trong player, để lúc chuyển bài không còn khoảng trống.
                val resolved = resolveTrackSafe(track) ?: return@forEach
                if (resolved.audioUrl.isBlank()) return@forEach
                withContext(Dispatchers.Main) {
                    patchMediaItemUri(player, resolved)
                    // Ghi URL về queue SAU khi vá: chính việc ghi này bắn ra một biến
                    // cố `queueState` khiến reconcile chạy `refreshPreWarm` và huỷ
                    // preWarmJob — nếu ghi TRƯỚC khi vá, lệnh huỷ về đích trước lệnh
                    // vá đã được xếp hàng trên Main và phép vá không bao giờ chạy
                    // (toàn bộ pre-warm thành resolve-để-bỏ, mỗi lần chuyển bài đều
                    // rơi vào đường cứu lỗi của service).
                }
                queueManager.updateResolvedTrack(resolved)
            }
        }
    }

    /**
     * Thay URI rỗng của một media item bằng URL thật, giữ nguyên vị trí.
     *
     * Không dùng `replaceMediaItem`: thao tác đó làm player coi như có media item mới
     * và có thể ngắt buffer của bài đang phát. Ở đây bài được vá **chưa** phải bài
     * đang phát (nó nằm sau `currentIndex`), nên `replaceMediaItem` an toàn và đơn
     * giản hơn nhiều so với dựng lại cả danh sách.
     */
    private fun patchMediaItemUri(player: MediaController, track: Track) {
        val index = (0 until player.mediaItemCount)
            .firstOrNull { player.getMediaItemAt(it).mediaId == track.id }
            ?: return
        // Bài đã phát qua rồi thì thôi: URL mới sẽ hết hạn trước khi quay lại tới nó.
        if (index <= player.currentMediaItemIndex) return
        val existing = player.getMediaItemAt(index)
        if (existing.localConfiguration?.uri?.toString()?.isNotBlank() == true) return
        player.replaceMediaItem(index, mediaItemFor(track))
    }

    /** Reopening the Activity must not reset a queue still owned by the service. */
    fun adoptExistingQueue(pool: List<Track>): Boolean {
        val player = controller ?: return false
        if (player.mediaItemCount == 0) return false
        val byId = pool.associateBy { it.id }
        val tracks = (0 until player.mediaItemCount).map { index ->
            val item = player.getMediaItemAt(index)
            byId[item.mediaId] ?: run {
                val metadata = item.mediaMetadata
                val uri = item.localConfiguration?.uri
                Track(
                    id = item.mediaId,
                    title = metadata.title?.toString() ?: tr("Unknown title", "Không rõ tên bài"),
                    artist = metadata.artist?.toString() ?: tr("Unknown artist", "Không rõ nghệ sĩ"),
                    album = metadata.albumTitle?.toString() ?: "Single",
                    artworkUrl = metadata.artworkUri?.toString(),
                    durationMs = if (index == player.currentMediaItemIndex) player.duration.coerceAtLeast(0L) else 0L,
                    genre = metadata.genre?.toString() ?: "Local Audio",
                    source = when {
                        item.mediaId.startsWith("local_") || uri?.scheme in listOf("content", "file") ->
                            TrackSource.LOCAL
                        // Onsu chỉ còn YouTube là nguồn online. `adoptExistingQueue` có thể
                        // gặp media item của phiên cũ (nguồn đã gỡ), và khi đó mặc định
                        // YouTube là lựa chọn an toàn: URL sẽ được resolve lại và lỗi sẽ
                        // hiện ra rõ ràng thay vì âm thầm giữ nhãn nguồn đã chết.
                        else -> TrackSource.YOUTUBE
                    },
                    audioUrl = uri?.toString().orEmpty()
                )
            }
        }
        queueManager.replaceQueue(tracks, player.currentMediaItemIndex)
        return true
    }

    fun setQueue(
        tracks: List<Track>,
        startIndex: Int = 0,
        initialPositionMs: Long = 0L,
        autoPlay: Boolean = false
    ) {
        val player = controller ?: return
        // Danh sách rỗng là trạng thái có thật khi đang offline (không có gợi ý nào):
        // dừng player và xoá media item thay vì setMediaItems với index không hợp lệ.
        if (tracks.isEmpty()) {
            player.stop()
            player.clearMediaItems()
            return
        }

        _playbackError.value = null
        _playbackEnded.value = false
        val mediaItems = tracks.map { mediaItemFor(it) }
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        player.setMediaItems(mediaItems, safeIndex, initialPositionMs)

        // `prepare()` trên một media item có URI rỗng sẽ ném
        // `ERROR_CODE_IO_FILE_NOT_FOUND` (Media3 chọn FileDataSource cho URI rỗng rồi
        // mở thất bại). Đó đúng là lỗi thấy trong log lúc mở app: queue được dựng lại
        // từ phiên trước, bài đầu chưa có URL, và `autoPlay = false` **không** cứu
        // được vì `prepare()` mới là thứ bắt đầu đọc nguồn.
        //
        // Nên khi bài bắt đầu chưa có URL thì hoãn `prepare()` lại cho tới khi resolve
        // xong. Chỉ áp cho bài YouTube: bài local/đã tải đã có URI thật.
        val start = tracks[safeIndex]
        val needsResolve = start.source == TrackSource.YOUTUBE &&
            start.audioUrl.isBlank() &&
            trackResolver != null
        if (!needsResolve) {
            player.prepare()
            if (autoPlay) player.play() else player.pause()
            return
        }

        val resolver = trackResolver ?: return
        scope.launch {
            val resolved = resolveTrackSafe(start)
            if (resolved == null) {
                Log.w("PlayerConnection", "resolve on setQueue failed")
                // resolve hỏng mà im lặng thì player đứng ở STATE_IDLE vĩnh viễn
                // và app trông như "bấm không có gì xảy ra" — phải báo cho UI.
                _playbackError.value = start.unplayableReason
                    ?: tr("Couldn't play this track right now.", "Không phát được bài này lúc này.")
                return@launch
            }
            withContext(Dispatchers.Main) {
                if (resolved.audioUrl.isBlank()) {
                    _playbackError.value = resolved.unplayableReason
                        ?: tr("Couldn't play this track right now.", "Không phát được bài này lúc này.")
                    return@withContext
                }
                // Queue có thể đã đổi trong lúc chờ resolve (bấm bài khác, đổi tài
                // khoản): chốt bằng mediaId trước khi vá, nếu không URL của bài cũ
                // bị gán nhầm cho item khác và player phát sai bài so với UI.
                if (safeIndex >= player.mediaItemCount) return@withContext
                if (player.getMediaItemAt(safeIndex).mediaId != resolved.id) return@withContext
                queueManager.updateResolvedTrack(resolved)
                player.replaceMediaItem(safeIndex, mediaItemFor(resolved))
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                refreshPreWarm()
                // Chỉ `play()` khi được yêu cầu. **Không** gọi `pause()` ở đây:
                // `prepare()` tự nó không phát, còn lệnh pause đến muộn (sau khi
                // resolve xong) có thể rơi đúng vào lúc người dùng vừa bấm phát một
                // bài khác — và huỷ luôn thao tác của họ. Đúng lỗi thấy trên máy ảo:
                // bài được chọn, metadata đã tải (02:42) nhưng đứng ở 00:00.
                if (autoPlay) player.play()
            }
        }
    }

    /**
     * Resolve một bài nhưng **tôn trọng việc huỷ coroutine**.
     *
     * `runCatching` nuốt cả `CancellationException` — job bị huỷ (pre-warm bị thay
     * bởi job mới, app scope đóng khi Activity chết) sẽ bỏ qua lệnh huỷ, chạy tiếp
     * phần cleanup và còn chạm player sau khi release. Huỷ là huỷ: ném lại, còn lỗi
     * thường thì trả `null` cho nơi gọi xử lý.
     */
    private suspend fun resolveTrackSafe(track: Track): Track? = try {
        trackResolver?.invoke(track)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Log.w("PlayerConnection", "resolve failed: " + error.message)
        null
    }

    /**
     * Mọi media item đều đi qua đây: nếu bài đã tải về máy thì dùng `content://` của
     * tệp trong thư mục `Music/Onsu` thay cho URL stream, nhờ vậy phát được khi mất
     * mạng mà không phải sửa queue hay session.
     */
    private fun mediaItemFor(track: Track): MediaItem =
        MediaItemBuilder.fromTrack(track, DownloadStore.uriFor(track.id))

    fun setQueueAndPlay(tracks: List<Track>, startIndex: Int = 0, initialPositionMs: Long = 0L) {
        setQueue(tracks, startIndex, initialPositionMs, autoPlay = true)
    }

    /**
     * Phát một danh sách bài rời (playlist, kết quả tìm kiếm, nhạc local).
     * Queue phải được thay trước, nếu không cầu nối sẽ kéo player về queue cũ.
     *
     * Chỉ resolve **bài được bấm** rồi phát ngay; phần còn lại vào queue với URL rỗng
     * và được pre-warm lấp dần. Bản trước resolve **toàn bộ** danh sách (mỗi bài một
     * round trip `/player` cộng một probe dò đuôi file) **trước** khi phát — bấm một
     * kết quả search phải chờ cả chục request; người dùng bấm thêm 2-3 lần thì được
     * là vì lần sau trúng cache của lần trước. Giờ độ trễ bấm-phát đúng bằng một
     * round trip, như đường phát ở Discover.
     */
    fun playTracks(tracks: List<Track>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        // Scope có thể là scope nền (IO): mọi lệnh của player phải về Main.
        scope.launch {
            withContext(Dispatchers.Main) {
                queueManager.replaceQueue(tracks, safeIndex)
                setQueueAndPlay(tracks, safeIndex, 0L)
            }
        }
    }

    /**
     * Phát bài ở vị trí [index] trong queue mà player đang giữ.
     *
     * **Phải resolve URL nếu bài chưa có.** Bài YouTube nằm trong queue với `audioUrl`
     * rỗng (URL chỉ lấy được từ `/player`, sống ~6 giờ), và `setMediaItems` đã dựng
     * media item với URI rỗng. `seekTo` tới một item như vậy không lỗi ngay, nhưng
     * ExoPlayer ném `ERROR_CODE_IO_FILE_NOT_FOUND - Source error` khi bắt đầu đọc —
     * đúng lỗi thấy trên máy ảo khi bấm một bài trong danh sách Discover.
     *
     * Trước đây đường này không lộ lỗi vì pool còn bài của nguồn cũ có `audioUrl` sẵn.
     * Khi YouTube là nguồn duy nhất, mọi bài trong gợi ý đều rỗng URL, nên đây là
     * đường phát **chính** chứ không còn là trường hợp biên.
     */
    fun playTrackAtIndex(index: Int) {
        val player = controller ?: return
        if (index !in 0 until player.mediaItemCount) return

        val existingUri = player.getMediaItemAt(index)
            .localConfiguration?.uri?.toString().orEmpty()
        if (existingUri.isNotBlank()) {
            player.seekTo(index, 0L)
            play()
            return
        }

        val mediaId = player.getMediaItemAt(index).mediaId
        val track = queueManager.queueState.value.firstOrNull { it.id == mediaId }
        val resolver = trackResolver
        if (track == null || resolver == null) return

        scope.launch {
            val resolved = resolveTrackSafe(track)
            if (resolved == null || resolved.audioUrl.isBlank()) {
                if (resolved != null) {
                    _playbackError.value = resolved.unplayableReason
                        ?: tr("Couldn't play this track right now.", "Không phát được bài này lúc này.")
                }
                return@launch
            }
            withContext(Dispatchers.Main) {
                // Chốt bằng mediaId trước khi vá: trong lúc resolve, queue có thể đã
                // đổi hoàn toàn (bấm nhanh bài khác, playTracks thay cả danh sách) —
                // index cũ khi đó trỏ sang bài khác hoặc nằm ngoài danh sách mới.
                // Vá bằng index trần là gán nhầm URL và player phát sai bài so với UI.
                if (index >= player.mediaItemCount) return@withContext
                if (player.getMediaItemAt(index).mediaId != resolved.id) return@withContext
                queueManager.updateResolvedTrack(resolved)
                player.replaceMediaItem(index, mediaItemFor(resolved))
                player.seekTo(index, 0L)
                play()
                // Bài hiện tại đã có URL ⇒ đây là lúc pre-warm dùng được. Không gọi ở
                // đây thì pre-warm chỉ chạy khi *chuyển* bài, tức là sau khi người
                // dùng đã bấm next — quá muộn, và cú next đó rơi vào bài chưa có URL.
                refreshPreWarm()
            }
        }
    }

    fun play() {
        val player = controller ?: return
        _playbackError.value = null
        _playbackEnded.value = false
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play()
    }

    fun pause() {
        controller?.pause()
    }

    /**
     * Dừng phát và bỏ toàn bộ media item — dùng khi đổi/đăng xuất tài khoản để người
     * tiếp theo không nghe tiếp hàng đợi của người trước.
     */
    fun stopAndClear() {
        val player = controller ?: return
        player.stop()
        player.clearMediaItems()
        _isPlaying.value = false
        _playbackEnded.value = false
        _currentPositionMs.value = 0L
        _durationMs.value = 0L
    }

    fun togglePlayPause() {
        val player = controller ?: return
        if (player.isPlaying) player.pause() else play()
    }

    fun seekTo(positionMs: Long) {
        val player = controller ?: return
        player.seekTo(positionMs)
        _currentPositionMs.value = positionMs
    }

    /**
     * Chỉ điều khiển player. Index của queue được kéo theo trong
     * [playerListener.onMediaItemTransition], tránh việc cả hai bên cùng tăng
     * một lúc dẫn tới nhảy 2 bài.
     */
    fun skipNext() {
        val player = controller ?: return
        if (player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
            play()
        }
    }

    fun skipPrevious() {
        val player = controller ?: return
        if (player.currentPosition > 3000L) {
            // Đang nghe giữa bài: "previous" = về đầu bài này (đúng ngôn ngữ player).
            player.seekTo(0L)
            return
        }
        if (player.hasPreviousMediaItem()) {
            player.seekToPreviousMediaItem()
            play()
        } else {
            // Bài đầu tiên mà bấm previous trước giây 3: không có bài trước để quay —
            // một nút bấm mà không có gì xảy ra cũng là lỗi UI; về đầu bài rồi phát.
            player.seekTo(0L)
            play()
        }
    }

    /**
     * Vị trí phát nội suy giữa các tick của position ticker (250 ms/lần là đủ cho
     * thanh seek, nhưng quá thô cho hiệu ứng karaoke chạy chữ): lấy vị trí của tick
     * gần nhất cộng khoảng thời gian thực đã trôi kể từ tick đó. Đang pause thì đóng
     * băng ở giá trị tick cuối.
     */
    val interpolatedPositionMs: Long
        get() {
            val base = tickerAnchorPositionMs
            return if (tickerRunning && tickerAnchorRealtimeMs > 0L) {
                base + (android.os.SystemClock.elapsedRealtime() - tickerAnchorRealtimeMs)
            } else base
        }

    @Volatile
    private var tickerAnchorRealtimeMs: Long = 0L

    @Volatile
    private var tickerAnchorPositionMs: Long = 0L

    @Volatile
    private var tickerRunning: Boolean = false

    private fun startPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = scope.launch(Dispatchers.Main) {
            while (isActive && _isPlaying.value) {
                delay(250)
                controller?.let { player ->
                    val position = player.currentPosition.coerceAtLeast(0L)
                    val duration = player.duration.coerceAtLeast(0L)
                    _currentPositionMs.value = position
                    _durationMs.value = duration
                    tickerAnchorPositionMs = position
                    tickerAnchorRealtimeMs = android.os.SystemClock.elapsedRealtime()
                    tickerRunning = true
                    // Giữ lại vị trí của bài ĐANG phát: lúc chuyển bài, player đã ở bài
                    // mới nên không đọc lại được giá trị của bài cũ nữa.
                    playedPositionMs = position
                    if (duration > 0L) playedDurationMs = duration
                }
            }
        }
    }

    fun release() {
        queueObserverJob?.cancel()
        queueObserverJob = null
        preWarmJob?.cancel()
        preWarmJob = null
        positionTickerJob?.cancel()
        controller?.removeListener(playerListener)
        controller?.release()
        controller = null
        _isConnected.value = false
    }

    private companion object {
        /**
         * Số bài kế tiếp được chuẩn bị URL trước.
         *
         * Hai là đủ để "next" luôn tức thì mà không đốt 20 request lúc mở app; mỗi
         * lần chuyển bài lại chuẩn bị thêm hai bài nữa nên luôn giữ được độ sâu này.
         */
        const val PRE_WARM_COUNT = 2
    }
}
