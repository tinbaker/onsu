package com.onsu.scoring

import com.onsu.data.models.TasteLevel
import com.onsu.data.models.Track
import com.onsu.data.models.TrackSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Hàng đợi phát.
 *
 * Việc chấm điểm đã chuyển sang [AffinityModel]; lớp này chỉ lo **thứ tự và vòng đời**
 * của danh sách: nạp lô đầu, nối thêm khi cuộn, đổi chế độ, giữ bài đang phát khi làm mới.
 *
 * Một thay đổi quan trọng so với bản cũ: **không còn chia tier theo phân vị điểm**.
 * Bản cũ sắp xếp toàn bộ pool rồi cắt 30%/40%/30%, nghĩa là "khám phá" chỉ có nghĩa là
 * bốc nhiều hơn từ nhóm điểm thấp — vẫn là những bài đó, cùng một thứ tự. Giờ
 * [TasteLevel] điều khiển trọng số mới-lạ bên trong [AffinityModel], nên ba chế độ thật
 * sự cho ra ba danh sách khác nhau về thành phần.
 */
class QueueManager(
    private val affinity: AffinityModel = AffinityModel()
) {
    private val _queueState = MutableStateFlow<List<Track>>(emptyList())
    val queueState: StateFlow<List<Track>> = _queueState.asStateFlow()

    private val _currentIndex = MutableStateFlow(0)
    val currentIndex: StateFlow<Int> = _currentIndex.asStateFlow()

    private val _activeStyle = MutableStateFlow(TasteLevel.BALANCED)
    val activeStyle: StateFlow<TasteLevel> = _activeStyle.asStateFlow()

    /**
     * Lý do của từng bài trong hàng đợi, để UI hiện "Vì bạn hay nghe X".
     *
     * Tách khỏi [queueState] vì lý do chỉ đổi khi danh sách được dựng lại, không đổi
     * theo từng lần phát — gộp vào `Track` sẽ làm mọi lần so sánh/`copy` phải mang theo
     * một trường chỉ để hiển thị.
     */
    private val _reasons = MutableStateFlow<Map<String, AffinityModel.Reason>>(emptyMap())
    val reasons: StateFlow<Map<String, AffinityModel.Reason>> = _reasons.asStateFlow()

    var candidatePool: List<Track> = emptyList()
        private set
    private var isRecommendationQueue = false

    /** Chế độ nghe có đang lấy từ nguồn online (có thể nối thêm) hay không. */
    val isFromCatalogue: Boolean get() = isRecommendationQueue

    /** Refresh the online catalog after a reload; a manual playlist is left alone. */
    fun updateCandidatePool(pool: List<Track>) {
        candidatePool = pool
        if (isRecommendationQueue) switchTasteStyle(_activeStyle.value)
    }

    val seedArtists = mutableSetOf<String>()
    val seedGenres = mutableSetOf<String>()
    val likedTrackIds = mutableSetOf<String>()

    val currentTrack: Track?
        get() {
            val q = _queueState.value
            val idx = _currentIndex.value
            return if (idx in q.indices) q[idx] else null
        }

    fun initialize(
        pool: List<Track>,
        artists: Set<String>,
        genres: Set<String>,
        style: TasteLevel = TasteLevel.BALANCED,
        restoredTrackId: String? = null
    ) {
        candidatePool = pool
        isRecommendationQueue = true
        seedArtists.clear()
        seedArtists.addAll(artists)
        seedGenres.clear()
        seedGenres.addAll(genres)
        _activeStyle.value = style

        // Gu từ onboarding là prior, không phải quan sát: nó chỉ nghiêng thứ tự ban
        // đầu, và vài lần nghe thật là lấn được.
        affinity.seed(artists, genres)

        val sampled = buildBatch(
            pool = candidatePool,
            style = style,
            targetCount = INITIAL_PAGE_SIZE,
            excludeIds = emptySet()
        )
        // A resumed session may point at a device file that is no longer part of the
        // online catalog. Device audio is never recommended, so in that case we simply
        // start the fresh batch instead of resurrecting a local file into the queue.
        val restored = candidatePool.firstOrNull {
            it.id == restoredTrackId && it.isPlayable && it.source != TrackSource.LOCAL
        }
        val initialQueue = if (restored != null && sampled.none { it.id == restored.id }) {
            listOf(restored.copy(isLiked = restored.id in likedTrackIds)) +
                sampled.take(INITIAL_PAGE_SIZE - 1)
        } else sampled

        _queueState.value = initialQueue
        _currentIndex.value = 0

        if (restoredTrackId != null) {
            val idx = initialQueue.indexOfFirst { it.id == restoredTrackId }
            if (idx >= 0) {
                _currentIndex.value = idx
            }
        }
    }

    /**
     * Immediate Style-Switching via Queue Tail Replacement:
     * Preserves currently playing track and already-played history.
     * Prunes unplayed future tail.
     * Rebuilds upcoming tail immediately with new style quota so next song is audibly shifted!
     */
    fun switchTasteStyle(newStyle: TasteLevel): List<Track> {
        isRecommendationQueue = true
        _activeStyle.value = newStyle
        val currentQueue = _queueState.value
        val currentIdx = _currentIndex.value

        if (currentQueue.isEmpty()) {
            val fresh = buildBatch(candidatePool, newStyle, INITIAL_PAGE_SIZE, emptySet())
            _queueState.value = fresh
            return fresh
        }

        // 1. Preserve played items and current playing track
        val preservedPart = currentQueue.take(currentIdx + 1)
        val excludeIds = preservedPart.map { it.id }.toSet()

        // 2. Rebuild unplayed tail according to new style quota
        val neededNew = (INITIAL_PAGE_SIZE - preservedPart.size).coerceAtLeast(PAGE_SIZE)
        val newTail = buildBatch(candidatePool, newStyle, neededNew, excludeIds)

        // 3. Assemble new queue
        val assembledQueue = preservedPart + newTail
        _queueState.value = assembledQueue
        return assembledQueue
    }

    /**
     * Regenerates the recommendation list (pull-to-refresh on the main screen).
     *
     * The song that is currently playing is kept as the first item so a refresh never
     * stops or restarts the audio: the player only sees its head trimmed and its tail
     * replaced, which keeps the same media item playing at the same position.
     */
    fun refreshRecommendations(): List<Track> {
        isRecommendationQueue = true
        val current = currentTrack
        val excludeIds = current?.let { setOf(it.id) } ?: emptySet()
        val batch = buildBatch(
            pool = candidatePool,
            style = _activeStyle.value,
            targetCount = INITIAL_PAGE_SIZE,
            excludeIds = excludeIds
        )

        if (batch.isEmpty()) return _queueState.value

        val refreshed = if (current != null) {
            listOf(current.copy(isLiked = current.id in likedTrackIds)) +
                batch.take(INITIAL_PAGE_SIZE - 1)
        } else {
            batch
        }
        _queueState.value = refreshed
        _currentIndex.value = 0
        return refreshed
    }

    /**
     * Appends one more page of recommendations when the user reaches the end of the
     * list. Returns how many tracks were actually added (0 means the catalog has been
     * exhausted, so the UI can stop asking for more).
     */
    fun loadMore(count: Int = PAGE_SIZE): Int {
        if (!isRecommendationQueue) return 0
        val q = _queueState.value
        if (q.isEmpty()) return 0

        val excludeIds = q.mapTo(HashSet()) { it.id }
        val batch = buildBatch(candidatePool, _activeStyle.value, count, excludeIds)
        if (batch.isEmpty()) return 0

        _queueState.value = q + batch
        return batch.size
    }

    /**
     * Cập nhật một bài đã resolve URL phát vào lại queue.
     *
     * Bài YouTube nằm trong queue với `audioUrl` rỗng; URL thật được resolve ở tầng
     * player. **Phải ghi ngược về đây**: `PreWarmPolicy` chọn bài cần chuẩn bị bằng
     * `audioUrl` trong queue, mà nếu chỉ vá URI vào media item của player thì queue
     * vẫn thấy rỗng — pre-warm không bao giờ chọn được bài nào, player chuyển bài là
     * gặp URI rỗng và chết bằng `ERROR_CODE_IO_FILE_NOT_FOUND`.
     *
     * Việc này phát ra một biến cố `queueState` mới, nhưng id và thứ tự không đổi nên
     * `QueueReconciler` tính ra "không có gì phải vá" — player không bị chạm vào.
     *
     * @return true nếu bài có trong queue và đã được thay.
     */
    fun updateResolvedTrack(track: Track): Boolean {
        val q = _queueState.value
        val index = q.indexOfFirst { it.id == track.id }
        if (index < 0) return false
        if (q[index] == track) return false
        _queueState.value = q.toMutableList().also { it[index] = track }
        return true
    }

    fun moveToNextTrack(): Track? {
        val q = _queueState.value
        val cur = _currentIndex.value

        if (cur < q.size - 1) {
            _currentIndex.value = cur + 1
            checkAndReplenishSlidingWindow()
            return _queueState.value[_currentIndex.value]
        }
        return null
    }

    fun moveToPreviousTrack(): Track? {
        val cur = _currentIndex.value
        if (cur > 0) {
            _currentIndex.value = cur - 1
            return _queueState.value[_currentIndex.value]
        }
        return currentTrack
    }

    fun selectTrackIndex(index: Int): Track? {
        val q = _queueState.value
        if (index in q.indices) {
            _currentIndex.value = index
            checkAndReplenishSlidingWindow()
            return q[index]
        }
        return null
    }

    /**
     * Thay toàn bộ queue — dùng khi người dùng phát một playlist hoặc một bài lẻ từ thư viện.
     *
     * Phải đi qua đây thay vì set thẳng vào player, nếu không queue và player sẽ lệch nhau
     * ngay từ bài đầu tiên.
     */
    fun replaceQueue(tracks: List<Track>, startIndex: Int) {
        if (tracks.isEmpty()) return
        isRecommendationQueue = false
        _queueState.value = tracks
        _currentIndex.value = startIndex.coerceIn(0, tracks.lastIndex)
    }

    /**
     * Xoá sạch hàng đợi khi đổi tài khoản.
     *
     * Đặt `isRecommendationQueue = false` để lần nạp pool kế tiếp không dựng lại hàng
     * đợi cũ; [initialize] sẽ bật lại cờ này cho tài khoản mới.
     *
     * Gu đã học cũng bị xoá: nó nằm trong RAM, nên không xoá thì tài khoản mới vẫn bị
     * gợi ý theo hành vi của người đăng nhập trước.
     */
    fun clearQueue() {
        isRecommendationQueue = false
        _queueState.value = emptyList()
        _currentIndex.value = 0
        _reasons.value = emptyMap()
        // Pool ứng viên cũng phải vứt: nó là ảnh chụp catalog của phiên người CŨ. Nếu
        // giữ lại, chủ mới đăng nhập xong sẽ nhận hàng đợi dựng từ pool của chủ cũ
        // (applyAccountChange chỉ gọi lại mạng khi pool rỗng) — gợi ý sai gu ngay từ
        // lần mở đầu.
        candidatePool = emptyList()
        affinity.reset()
        seedArtists.clear()
        seedGenres.clear()
    }

    /**
     * Nạp lại gu từ lịch sử nghe đã lưu.
     *
     * Gọi **một lần** lúc mở app, trước [initialize]. Không truyền thẳng cho
     * `AffinityModel` vì nó cần `Track`; ở đây chỉ cần đúng ba thứ mô hình dùng:
     * khoá nghệ sĩ, khoá thể loại, mốc thời gian.
     *
     * @param events các lần nghe theo thứ tự thời gian tăng dần. Thứ tự quan trọng:
     *   mô hình dùng khoảng cách giữa hai lần nghe cùng bài để nhận biết "nghe lại
     *   trong 24h", nên nạp sai thứ tự là mất tín hiệu repeat.
     */
    fun restoreHistory(events: List<HistoryEntry>) {
        events.forEach { entry ->
            affinity.observeKeyed(
                trackId = entry.trackId,
                artistKey = entry.artistKey,
                genreKey = entry.genreKey,
                completionRatio = entry.completionRatio,
                liked = entry.liked,
                playedAtMs = entry.playedAtMs
            )
        }
    }

    /**
     * Nạp gu từ lịch sử nghe của tài khoản YouTube.
     *
     * Gọi **sau** [restoreHistory] để bằng chứng thu trên máy giữ ưu thế: lịch sử chỉ
     * là prior bổ sung, không phải sự thật tuyệt đối. Gọi hai lần cũng vô hại nhưng
     * thừa — người gọi nên kiểm tra đã nạp chưa.
     */
    fun seedFromAccountHistory(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        affinity.seedFromHistory(tracks)
    }

    /**
     * Một dòng trong log lần nghe, đủ để dựng lại gu.
     *
     * Không dùng thẳng `PlayEventEntity` ở đây để tầng scoring không phụ thuộc Room.
     */
    data class HistoryEntry(
        val trackId: String,
        val artistKey: String,
        val artistName: String,
        val genreKey: String,
        val completionRatio: Float,
        val liked: Boolean,
        val playedAtMs: Long
    )

    /**
     * Ghi nhận một lần nghe vào mô hình gu.
     *
     * @param completionRatio phần bài đã phát (0..1). Đây là toàn bộ khác biệt so với bản
     *   cũ: "bỏ ở giây 8" và "bỏ ở phút thứ tư" giờ cho hai reward khác nhau, thay vì
     *   cùng một cờ `recordSkip`.
     */
    fun recordPlay(track: Track, completionRatio: Float) {
        affinity.observe(
            AffinityModel.PlayEvent(
                track = track.copy(isLiked = track.id in likedTrackIds || track.isLiked),
                completionRatio = completionRatio.coerceIn(0f, 1f),
                liked = track.id in likedTrackIds || track.isLiked
            )
        )
    }

    fun recordLike(trackId: String, isLiked: Boolean) {
        if (isLiked) {
            likedTrackIds.add(trackId)
        } else {
            likedTrackIds.remove(trackId)
        }
        _queueState.value = _queueState.value.map {
            if (it.id == trackId) it.copy(isLiked = isLiked) else it
        }
    }

    fun syncLikedTracks(likedIds: Set<String>) {
        likedTrackIds.clear()
        likedTrackIds.addAll(likedIds)
        _queueState.value = _queueState.value.map {
            it.copy(isLiked = likedIds.contains(it.id))
        }
    }

    /**
     * Playback safety net: when fewer than [UPCOMING_BUFFER] songs are left, append a
     * page so continuous playback never hits the end of the list.
     *
     * Played items are no longer trimmed from the head. The main screen is now a
     * scrollable list the user navigates by hand, and dropping the head would yank the
     * scroll position while they read it.
     */
    fun checkAndReplenishSlidingWindow() {
        if (!isRecommendationQueue) return
        val q = _queueState.value
        val cur = _currentIndex.value
        if (q.isEmpty() || cur !in q.indices) return

        val unplayedCount = q.size - 1 - cur
        if (unplayedCount > UPCOMING_BUFFER) return

        val excludeIds = q.mapTo(HashSet()) { it.id }
        val newBatch = buildBatch(candidatePool, _activeStyle.value, PAGE_SIZE, excludeIds)
        if (newBatch.isNotEmpty()) _queueState.value = q + newBatch
    }

    /**
     * Dựng một lô gợi ý: chấm điểm bằng [AffinityModel] rồi sắp lại để không lặp nghệ sĩ.
     *
     * Ba bước, tách bạch:
     *
     * 1. **Lọc** — bỏ bài trong máy (tính năng gợi ý là khám phá online), bỏ bài đã có
     *    trong hàng đợi, bỏ bài không phát được.
     * 2. **Chấm điểm** — [AffinityModel.rank] lo toàn bộ, gồm cả Thompson sampling và
     *    lý do gợi ý.
     * 3. **Sắp lại** — không để hai bài cùng nghệ sĩ đứng liền nhau.
     *
     * Bản cũ làm bước 3 bằng cách chọn "nhóm nghệ sĩ lớn nhất khác nghệ sĩ trước", mà
     * cách đó vẫn để lọt cặp trùng khi nhóm còn lại chỉ có một bài. Ở đây dùng hàng đợi
     * ưu tiên: luôn lấy bài có điểm cao nhất mà nghệ sĩ khác bài trước; nếu bí thì mới
     * chấp nhận trùng.
     */
    fun buildBatch(
        pool: List<Track>,
        style: TasteLevel,
        targetCount: Int,
        excludeIds: Set<String>
    ): List<Track> {
        if (targetCount <= 0) return emptyList()

        val candidates = pool.filter {
            it.isPlayable && it.source != TrackSource.LOCAL && !excludeIds.contains(it.id)
        }.distinctBy { it.id }
        if (candidates.isEmpty()) return emptyList()

        val ranked = affinity.rank(candidates, style).take(targetCount * 3)

        // Chỉ lấy dư 3x rồi sắp lại: lấy toàn bộ pool sẽ khiến bước sắp nghệ sĩ tốn
        // O(n²) mà không cải thiện gì, vì bài ngoài top 3x gần như không bao giờ lọt.
        val ordered = separateArtists(ranked).take(targetCount)

        // Ghi nhận đã hiện, để lần sau "mới" giảm dần cho đúng những bài thật sự được
        // đưa ra. Không ghi cho toàn pool — bài chưa từng hiện vẫn phải là "mới".
        ordered.forEach { affinity.markExposed(it.track.id) }

        _reasons.value = _reasons.value + ordered.associate { it.track.id to it.reason }

        return ordered.map { it.track.copy(isLiked = likedTrackIds.contains(it.track.id)) }
    }

    /**
     * Xếp lại để hai bài cùng nghệ sĩ không đứng liền nhau (RC-36).
     *
     * Giữ nguyên thứ tự điểm trong khả năng có thể: mỗi bước lấy bài điểm cao nhất mà
     * nghệ sĩ khác bài trước. Chỉ khi không còn lựa chọn nào khác mới chấp nhận lặp.
     */
    private fun separateArtists(ranked: List<AffinityModel.Scored>): List<AffinityModel.Scored> {
        val pending = ranked.toMutableList()
        val result = ArrayList<AffinityModel.Scored>(pending.size)

        while (pending.isNotEmpty()) {
            val lastKey = result.lastOrNull()?.track?.artistKey
            val index = pending.indexOfFirst { it.track.artistKey != lastKey }
            // -1 nghĩa là mọi bài còn lại đều cùng nghệ sĩ với bài vừa xếp: chấp nhận
            // lặp còn hơn bỏ bài. Trường hợp này chỉ xảy ra khi pool có rất ít nghệ sĩ.
            val pick = if (index >= 0) pending.removeAt(index) else pending.removeAt(0)
            result.add(pick)
        }
        return result
    }

    companion object {
        /** First page shown when the app opens or the taste style changes. */
        const val INITIAL_PAGE_SIZE = 20

        /** Every scroll-to-bottom load appends this many songs. */
        const val PAGE_SIZE = 10

        /** Append a page while playing when this few songs remain ahead. */
        private const val UPCOMING_BUFFER = 3
    }
}
