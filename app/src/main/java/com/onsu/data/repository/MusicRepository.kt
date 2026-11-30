package com.onsu.data.repository

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.room.withTransaction
import com.onsu.data.download.DownloadOutcome
import com.onsu.data.download.DownloadPublisher
import com.onsu.data.download.DownloadStore
import com.onsu.data.download.MediaStorePublisher
import com.onsu.data.download.PublishRequest
import com.onsu.data.download.TrackDownloader
import com.onsu.data.local.AppDatabase
import com.onsu.data.local.entities.DownloadedTrackEntity
import com.onsu.data.local.entities.GUEST_OWNER_ID
import com.onsu.data.local.entities.LikedTrackEntity
import com.onsu.data.local.entities.PlayEventEntity
import com.onsu.data.local.entities.PlaybackSessionEntity
import com.onsu.data.local.entities.PlaylistEntity
import com.onsu.data.local.entities.PlaylistItemEntity
import com.onsu.data.local.entities.TasteProfileEntity
import com.onsu.data.local.entities.UserEntity
import com.onsu.data.models.PlaybackSession
import com.onsu.data.models.Playlist
import com.onsu.data.models.TasteLevel
import com.onsu.data.models.Track
import com.onsu.data.models.TrackSource
import com.onsu.data.models.UserProfile
import com.onsu.data.remote.RemoteMusicCatalog
import com.onsu.data.remote.LyricLine
import com.onsu.data.remote.LyricWord
import com.onsu.data.remote.Lyrics
import com.onsu.data.remote.LyricsSource
import com.onsu.data.local.entities.LyricsEntity
import com.onsu.data.remote.YouTubeMusicSource
import com.onsu.i18n.tr
import com.onsu.data.scanner.LocalMusicScanner
import com.onsu.scoring.artistKey
import com.onsu.scoring.genreKey
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Nguồn dữ liệu duy nhất của app.
 *
 * Thư viện (bài thích, playlist, gu nhạc, phiên nghe dở) được khoá theo `ownerId`.
 * Repository tự xác định chủ sở hữu hiện tại — Activity không phải truyền vào — nên
 * đổi tài khoản là mọi luồng dữ liệu tự chuyển sang thư viện của người mới.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MusicRepository(
    private val context: Context,
    private val fetchRemoteCatalog: suspend (Set<String>, Boolean) -> List<Track> = { genres, rotate ->
        YouTubeMusicSource.seededPool(genres, rotate)
    },
    private val publisher: DownloadPublisher = MediaStorePublisher(context),
    private val downloader: TrackDownloader = TrackDownloader(context, publisher = publisher)
) {
    private val db = AppDatabase.getInstance(context)

    // Separate locks: a slow network fetch must never block a device scan.
    private val remoteMutex = Mutex()
    private val localMutex = Mutex()

    private var cachedRemotePool: List<Track>? = null
    private var cachedLocalTracks: List<Track>? = null
    private var cachedLocalPermission: Boolean? = null

    /**
     * Xoá pool online đã cache.
     *
     * Cache này là **một** slot chung của cả app: khi đổi người (đăng nhập, đăng xuất,
     * về Khách) phải gọi để chủ mới không kế thừa danh sách gợi ý dựng theo gu của
     * chủ cũ. `saveTasteSeeds` tự xoá cache khi người dùng *cùng một người* đổi gu;
     * còn đổi *người* thì chỉ [com.onsu.MainActivity.resetAccountSessionState] biết.
     */
    fun invalidateRemotePool() {
        cachedRemotePool = null
    }

    /**
     * Thể loại người dùng đã chọn, giữ trong bộ nhớ.
     *
     * **Vì sao không đọc thẳng từ Room mỗi lần lấy pool?** Vì đường lấy nhạc mạng không
     * được phụ thuộc vào DB: `loadCandidatePool` từng chạy được cả khi Room chưa mở, và
     * gọi `getTasteSeeds()` ở đó biến một thao tác mạng thành một thao tác DB — kéo theo
     * cả những lần quét nhạc trong máy phải chờ DB. Giá trị này được nạp một lần ở
     * [primeSeedGenres] và cập nhật mỗi khi người dùng đổi gu.
     */
    private var cachedSeedGenres: Set<String> = emptySet()

    /** Id tài khoản đang đăng nhập; chưa đăng nhập thì là thư viện khách. */
    private suspend fun currentOwnerId(): String =
        db.userDao().getCurrentUser()?.id ?: GUEST_OWNER_ID

    /**
     * Id chủ sở hữu hiện tại, để nơi gọi giữ nguyên thư viện khi cập nhật hồ sơ.
     *
     * Dùng khi đăng nhập từ Settings trong lúc đang là khách: nếu lưu hồ sơ với id mới
     * thì `ownerId` đổi theo, và người dùng mất sạch bài thích / playlist vừa thấy trên
     * màn hình — chỉ vì bấm "kết nối YouTube" để gợi ý tốt hơn.
     */
    suspend fun currentOwnerIdForProfile(): String = currentOwnerId()

    private fun currentOwnerFlow(): Flow<String> =
        db.userDao().getCurrentUserFlow()
            .map { it?.id ?: GUEST_OWNER_ID }
            .distinctUntilChanged()

    val likedTracksFlow: Flow<List<Track>> = currentOwnerFlow()
        .flatMapLatest { owner -> db.likedTrackDao().getAllLikedTracks(owner) }
        .map { list ->
            list.map { entity ->
                Track(
                    id = entity.trackId,
                    title = entity.title,
                    artist = entity.artist,
                    album = entity.album,
                    artworkUrl = entity.artworkUrl,
                    durationMs = entity.durationMs,
                    genre = entity.genre,
                    source = safeSource(entity.source),
                    sourceId = entity.sourceId,
                    audioUrl = entity.streamUrl,
                    isLiked = true
                )
            }
        }

    val playlistsFlow: Flow<List<Playlist>> = currentOwnerFlow()
        .flatMapLatest { owner -> db.playlistDao().getAllPlaylists(owner) }
        .map { list ->
            list.map { entity ->
                Playlist(
                    id = entity.id,
                    title = entity.title,
                    isPrivate = entity.isPrivate,
                    createdAt = entity.createdAt
                )
            }
        }

    val userProfileFlow: Flow<UserProfile?> = db.userDao().getCurrentUserFlow().map { entity ->
        entity?.let {
            UserProfile(
                id = it.id,
                email = it.email,
                displayName = it.displayName,
                photoUrl = it.photoUrl,
                isLoggedIn = it.isLoggedIn,
                isGuest = false
            )
        }
    }

    suspend fun saveLikedTrack(track: Track) {
        db.likedTrackDao().insertLikedTrack(
            LikedTrackEntity(
                ownerId = currentOwnerId(),
                trackId = track.id,
                title = track.title,
                artist = track.artist,
                album = track.album,
                artworkUrl = track.artworkUrl,
                streamUrl = track.audioUrl,
                source = track.source.name,
                sourceId = track.sourceId,
                durationMs = track.durationMs,
                genre = track.genre
            )
        )
    }

    suspend fun removeLikedTrack(trackId: String) {
        db.likedTrackDao().deleteLikedTrack(currentOwnerId(), trackId)
    }

    suspend fun isTrackLiked(trackId: String): Boolean {
        return db.likedTrackDao().isLiked(currentOwnerId(), trackId)
    }

    suspend fun createPlaylist(title: String): String {
        val id = java.util.UUID.randomUUID().toString()
        db.playlistDao().insertPlaylist(
            PlaylistEntity(
                id = id,
                ownerId = currentOwnerId(),
                title = title,
                isPrivate = true
            )
        )
        return id
    }

    suspend fun deletePlaylist(playlistId: String) {
        db.playlistDao().deletePlaylist(currentOwnerId(), playlistId)
        // Xoá cả items: không có FK cascade, bỏ bước này là các dòng `playlist_items`
        // ở lại vĩnh viễn dưới dạng dữ liệu ma (mọi query đọc items đều join qua
        // `playlists`, nên không ai thấy chúng — chúng chỉ phình file DB).
        db.playlistDao().deleteAllItemsOfPlaylist(playlistId)
    }

    fun getTracksForPlaylist(playlistId: String): Flow<List<Track>> {
        return currentOwnerFlow()
            .flatMapLatest { owner -> db.playlistDao().getItemsForPlaylist(playlistId, owner) }
            .map { items ->
                items.map { entity ->
                    Track(
                        id = entity.trackId,
                        title = entity.title,
                        artist = entity.artist,
                        album = entity.album,
                        artworkUrl = entity.artworkUrl,
                        durationMs = entity.durationMs,
                        genre = entity.genre,
                        source = safeSource(entity.source),
                        sourceId = entity.sourceId,
                        audioUrl = entity.streamUrl
                    )
                }
            }
    }

    /**
     * Thêm track vào playlist.
     *
     * `position` để null nghĩa là "nối vào cuối" — repository tự lấy vị trí kế tiếp.
     * Bắt buộc phải tự tính vì `playlist_items` có khóa chính tổ hợp (playlistId, position)
     * và insert dùng REPLACE: truyền cứng position = 0 sẽ ghi đè bài trước đó.
     */
    suspend fun addTrackToPlaylist(playlistId: String, track: Track, position: Int? = null) {
        val dao = db.playlistDao()
        if (!dao.isOwnedBy(playlistId, currentOwnerId())) return
        if (dao.containsTrack(playlistId, track.id)) return
        val targetPosition = position ?: dao.getNextPosition(playlistId)

        dao.insertPlaylistItem(
            PlaylistItemEntity(
                playlistId = playlistId,
                position = targetPosition,
                trackId = track.id,
                title = track.title,
                artist = track.artist,
                album = track.album,
                artworkUrl = track.artworkUrl,
                streamUrl = track.audioUrl,
                source = track.source.name,
                sourceId = track.sourceId,
                durationMs = track.durationMs,
                genre = track.genre
            )
        )
    }

    suspend fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        val dao = db.playlistDao()
        if (!dao.isOwnedBy(playlistId, currentOwnerId())) return
        dao.removeItemFromPlaylist(playlistId, trackId)
    }

    // ---- Tải nhạc online về máy ----

    /**
     * Danh sách bài đã tải, dùng cho tab "Đã tải" trong Thư viện.
     *
     * `onStart` nạp lại bảng tra cứu tệp trong RAM trước lần phát đầu tiên, nên chỉ
     * cần mở thư viện là bài tải sẵn sàng phát ngoại tuyến — kể cả khi Activity được
     * tạo lại sau khi tiến trình bị hệ thống thu hồi.
     */
    val downloadedTracksFlow: Flow<List<Track>> = db.downloadDao().getAllDownloads()
        .onStart { refreshDownloadRegistry() }
        .map { rows -> rows.map { it.toTrack() } }

    /**
     * Đối chiếu bảng `downloaded_tracks` với bộ nhớ máy: tệp còn thì đăng ký để phát
     * ngoại tuyến, tệp mất (người dùng xoá bằng ứng dụng khác, dọn bộ nhớ) thì bỏ luôn
     * bản ghi để danh sách không hiện bài "đã tải" mà bấm vào lại phát từ mạng.
     *
     * Bản ghi tạo từ v3 chưa có `contentUri` (tệp còn nằm trong bộ nhớ riêng của app):
     * được chuyển sang `Music/Onsu` ngay tại đây, nên bài đã tải trước khi cập nhật
     * cũng xuất hiện trong thư mục nhạc của máy. Nếu chưa chuyển được (thiếu quyền ghi
     * trên Android 9 trở xuống) thì vẫn phát bằng tệp cũ và thử lại lần mở app sau.
     */
    suspend fun refreshDownloadRegistry() = withContext(Dispatchers.IO) {
        val rows = db.downloadDao().getAllDownloadsOnce()
        DownloadStore.clear()
        val missing = mutableListOf<String>()

        for (row in rows) {
            val stored = row.contentUri
            if (stored.isNotBlank()) {
                val uri = Uri.parse(stored)
                if (publisher.exists(uri)) DownloadStore.register(row.trackId, stored)
                else missing.add(row.trackId)
                continue
            }

            val legacy = DownloadStore.legacyFile(context, row.fileName)
            if (legacy == null || !legacy.exists() || legacy.length() <= 0L) {
                missing.add(row.trackId)
                continue
            }
            val migrated = runCatching { migrateLegacyDownload(row, legacy) }.getOrNull()
            DownloadStore.register(
                row.trackId,
                migrated ?: Uri.fromFile(legacy).toString()
            )
        }

        for (trackId in missing) db.downloadDao().deleteDownload(trackId)
    }

    /**
     * Đưa tệp của bản ghi v3 sang thư mục nhạc dùng chung; trả về `Uri` mới.
     *
     * Trả `null` khi đuôi tệp không phải container mà MediaStore nhận (`weba`/`webm`
     * là trường hợp thường gặp của bản cũ). Giữ tệp ở bộ nhớ riêng của app còn hơn
     * ghi vào MediaStore rồi nhận `IllegalArgumentException` — bài vẫn phát được, chỉ
     * là không hiện trong ứng dụng quản lý tệp.
     */
    private suspend fun migrateLegacyDownload(
        row: DownloadedTrackEntity,
        legacy: java.io.File
    ): String? {
        val extension = legacy.name.substringAfterLast('.', "mp3").lowercase().ifBlank { "mp3" }
        val mime = DownloadStore.containerMime(null, "file." + extension) ?: return null
        val published = publisher.publish(
            legacy,
            PublishRequest(
                displayName = DownloadStore.fileName(row.artist, row.title, extension),
                mimeType = mime,
                title = row.title,
                artist = row.artist,
                album = row.album
            )
        )
        db.downloadDao().saveDownload(
            row.copy(
                contentUri = published.uri.toString(),
                displayName = published.displayName,
                fileName = published.displayName,
                fileSizeBytes = published.fileSizeBytes
            )
        )
        legacy.delete()
        return published.uri.toString()
    }

    /**
     * Tải một bài online về máy.
     *
     * Chỉ ghi vào Room sau khi tệp đã nằm trong thư mục nhạc của máy, nên danh sách
     * "Đã tải" không bao giờ chứa một bản ghi trỏ tới tệp dở dang.
     */
    suspend fun downloadTrack(
        track: Track,
        onProgress: (Float) -> Unit = {}
    ): DownloadOutcome {
        val outcome = downloader.download(track, onProgress)
        if (outcome is DownloadOutcome.Success) {
            db.downloadDao().saveDownload(
                DownloadedTrackEntity(
                    trackId = track.id,
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                    artworkUrl = track.artworkUrl,
                    streamUrl = track.audioUrl,
                    source = track.source.name,
                    sourceId = track.sourceId,
                    durationMs = track.durationMs,
                    genre = track.genre,
                    fileName = outcome.displayName,
                    fileSizeBytes = outcome.fileSizeBytes,
                    contentUri = outcome.uri.toString(),
                    displayName = outcome.displayName
                )
            )
        }
        return outcome
    }

    /** Xoá bản tải về (tệp trong thư mục nhạc + bản ghi). False khi không có gì để xoá. */
    suspend fun deleteDownload(trackId: String): Boolean {
        val row = db.downloadDao().getDownload(trackId) ?: return false
        val target = row.contentUri.ifBlank {
            DownloadStore.legacyFile(context, row.fileName)?.let { Uri.fromFile(it).toString() }.orEmpty()
        }
        val deleted = target.isBlank() || publisher.delete(Uri.parse(target))
        DownloadStore.unregister(trackId)
        db.downloadDao().deleteDownload(trackId)
        return deleted
    }

    suspend fun downloadedTrackIds(): Set<String> =
        db.downloadDao().getAllDownloadsOnce().mapTo(HashSet()) { it.trackId }

    /**
     * Bản ghi trong Room không giữ đường dẫn tuyệt đối (thư mục dữ liệu app đổi theo
     * máy và theo lần cài), nên `audioUrl` vẫn là URL stream. Việc phát ngoại tuyến do
     * [DownloadStore] quyết định ở tầng player.
     */
    private fun DownloadedTrackEntity.toTrack(): Track = Track(
        id = trackId,
        title = title,
        artist = artist,
        album = album,
        artworkUrl = artworkUrl,
        durationMs = durationMs,
        genre = genre,
        source = safeSource(source),
        sourceId = sourceId,
        audioUrl = streamUrl,
        isDownloaded = true,
        fileSizeBytes = fileSizeBytes
    )

    // ---- Gu nhạc: ghi và khôi phục lịch sử nghe ----

    /**
     * Ghi một lần nghe.
     *
     * Ghi cả khi `completionRatio` rất thấp: "bỏ ngay" là tín hiệu âm có giá trị, và
     * bỏ nó đi thì mô hình chỉ học được từ những bài người dùng đã chịu nghe — đúng
     * kiểu thiên lệch khiến gợi ý ngày càng an toàn mà nhàm.
     */
    suspend fun recordPlayEvent(
        track: Track,
        completionRatio: Float,
        liked: Boolean,
        playedAtMs: Long = System.currentTimeMillis()
    ) {
        db.playEventDao().insert(
            PlayEventEntity(
                ownerId = currentOwnerId(),
                trackId = track.id,
                artistKey = track.artistKey,
                artistName = track.artist,
                genreKey = track.genreKey,
                completionRatio = completionRatio.coerceIn(0f, 1f),
                liked = liked,
                playedAtMs = playedAtMs
            )
        )
    }

    /**
     * Nạp lại gu từ lịch sử nghe khi mở app.
     *
     * Chỉ đọc những lần nghe trong [PLAY_EVENT_RETENTION_DAYS] ngày: bằng chứng cũ hơn
     * vài half-life đóng góp dưới 0.3%, nạp thêm chỉ tốn RAM.
     *
     * Phát lại theo đúng thứ tự thời gian — mô hình dùng mốc `playedAt` để nhận biết
     * "nghe lại trong 24h", nên thứ tự sai sẽ làm mất tín hiệu repeat.
     */
    suspend fun restorePlayHistory(sinceDays: Int = PLAY_EVENT_RETENTION_DAYS): List<PlayEventEntity> {
        val since = System.currentTimeMillis() - sinceDays * 24L * 60 * 60 * 1000
        return db.playEventDao().recent(currentOwnerId(), since)
    }

    /** Số lần nghe đã ghi của tài khoản hiện tại — dùng cho màn "gu của bạn". */
    suspend fun playEventCount(): Int = db.playEventDao().countFor(currentOwnerId())

    /**
     * Dọn log cũ và (tuỳ chọn) xoá sạch lịch sử của tài khoản này.
     *
     * Gọi lúc khởi động, không gọi trên đường phát: `DELETE` trên bảng lớn trong lúc
     * người dùng bấm play sẽ làm giật.
     */
    suspend fun prunePlayHistory(clearAll: Boolean = false) {
        val owner = currentOwnerId()
        if (clearAll) {
            db.playEventDao().clearFor(owner)
            return
        }
        val cutoff = System.currentTimeMillis() - PLAY_EVENT_RETENTION_DAYS * 24L * 60 * 60 * 1000
        db.playEventDao().pruneBefore(owner, cutoff)
    }

    // Playback session save & restore
    suspend fun savePlaybackSession(session: PlaybackSession) {
        db.sessionDao().saveSession(
            PlaybackSessionEntity(
                ownerId = currentOwnerId(),
                trackId = session.trackId,
                title = session.title,
                artist = session.artist,
                album = session.album,
                artworkUrl = session.artworkUrl,
                streamUrl = session.streamUrl,
                source = session.source.name,
                sourceId = session.sourceId,
                durationMs = session.durationMs,
                genre = session.genre,
                positionMs = session.positionMs,
                playlistMode = session.playlistMode.name
            )
        )
    }

    suspend fun restorePlaybackSession(): PlaybackSession? {
        val entity = db.sessionDao().getSession(currentOwnerId()) ?: return null
        val source = safeSource(entity.source)
        val resolvedUrl = RemoteMusicCatalog.resolveStreamUrl(source, entity.sourceId, entity.streamUrl)

        return PlaybackSession(
            trackId = entity.trackId,
            title = entity.title,
            artist = entity.artist,
            album = entity.album,
            artworkUrl = entity.artworkUrl,
            streamUrl = resolvedUrl,
            source = source,
            sourceId = entity.sourceId,
            durationMs = entity.durationMs,
            genre = entity.genre,
            positionMs = entity.positionMs,
            playlistMode = TasteLevel.valueOf(entity.playlistMode)
        )
    }

    // Taste vector persistence
    /**
     * Nạp thể loại đã chọn vào bộ nhớ.
     *
     * Phải gọi trước [loadRecommendationPool] ở mọi chỗ mở app (xem `MainActivity`),
     * nếu không pool sẽ được dựng bằng danh sách seed mặc định thay vì gu thật.
     */
    suspend fun primeSeedGenres() {
        cachedSeedGenres = getTasteSeeds().second
    }

    suspend fun saveTasteSeeds(artists: Set<String>, genres: Set<String>) {
        // Cập nhật bộ nhớ trước khi ghi DB: nếu làm mới pool ngay sau khi lưu gu, pool
        // phải dùng gu mới, không phải gu cũ còn trong cache.
        cachedSeedGenres = genres
        cachedRemotePool = null
        db.tasteProfileDao().saveTasteProfile(
            TasteProfileEntity(
                ownerId = currentOwnerId(),
                selectedArtists = artists.joinToString(","),
                selectedGenres = genres.joinToString(",")
            )
        )
    }

    suspend fun getTasteSeeds(): Pair<Set<String>, Set<String>> {
        val profile = db.tasteProfileDao().getTasteProfile(currentOwnerId())
            ?: return Pair(emptySet(), emptySet())
        val artists = profile.selectedArtists.split(",").filter { it.isNotBlank() }.toSet()
        val genres = profile.selectedGenres.split(",").filter { it.isNotBlank() }.toSet()
        return Pair(artists, genres)
    }

    /**
     * Lưu hồ sơ người dùng đang đăng nhập.
     *
     * Bảng `users` được đọc bằng `SELECT * FROM users LIMIT 1`, nên nó phải luôn chỉ có
     * **tối đa một dòng** — đây là "tài khoản đang dùng trên máy", không phải danh bạ.
     * Xoá và ghi nằm trong cùng một transaction để observer không thấy trạng thái trung
     * gian (nếu không, UI sẽ loé lên thư viện khách giữa lúc đổi tài khoản).
     *
     * Thư viện của từng người không bị xoá: chúng nằm ở các bảng khác, khoá theo ownerId.
     */
    suspend fun saveUserProfile(user: UserProfile) {
        db.withTransaction {
            db.userDao().clearUser()
            db.userDao().saveUser(
                UserEntity(
                    id = user.id,
                    email = user.email,
                    displayName = user.displayName,
                    photoUrl = user.photoUrl,
                    isLoggedIn = user.isLoggedIn
                )
            )
        }
    }

    suspend fun clearUser() {
        db.userDao().clearUser()
    }

    /**
     * Kho nhạc online dùng cho gợi ý.
     *
     * Cố ý **không gồm** nhạc trong máy: danh sách tự động là tính năng khám phá
     * online, và bài nằm trên máy không bao giờ được gợi ý ở đó. Kết quả mạng được
     * cache riêng để lần tải lại không phải quét lại bộ nhớ máy.
     *
     * @param forceRefresh bỏ cache và lấy lại từ YouTube (kéo-để-làm-mới).
     */
    suspend fun loadRecommendationPool(forceRefresh: Boolean = false): List<Track> = remoteMutex.withLock {
        val cached = cachedRemotePool
        if (cached != null && !forceRefresh) return@withLock cached

        val fetched = try {
            buildRemotePool(forceRefresh)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            emptyList()
        }
        if (fetched.isNotEmpty()) {
            cachedRemotePool = fetched
            fetched
        } else {
            cached ?: emptyList()
        }
    }

    /**
     * Device audio for the local library screen only.
     *
     * The cache is keyed on the audio permission so granting or revoking access always
     * produces a fresh scan, while repeated visits to the screen reuse the last result.
     */
    suspend fun loadLocalTracks(forceRefresh: Boolean = false): List<Track> = localMutex.withLock {
        val granted = LocalMusicScanner.hasAudioPermission(context)
        val cached = cachedLocalTracks
        if (cached != null && !forceRefresh && cachedLocalPermission == granted) {
            return@withLock cached
        }

        val scanned = if (granted) LocalMusicScanner.scanMusic(context) else emptyList()
        // A permission change during the scan would publish a stale list.
        val permissionAtPublish = LocalMusicScanner.hasAudioPermission(context)
        val result = if (permissionAtPublish) scanned else emptyList()

        cachedLocalTracks = result
        cachedLocalPermission = if (permissionAtPublish == granted) granted else null
        result
    }

    /**
     * Combined pool (device + online) used by search and by queue restoration, where a
     * local file the user is already playing still has to be resolvable by id.
     */
    suspend fun loadCandidatePool(forceRefresh: Boolean = false): List<Track> {
        val local = loadLocalTracks(forceRefresh)
        val remote = loadRecommendationPool(forceRefresh = false)
        return mergeCandidatePool(local, remote)
    }

    /**
     * Tìm bài trên YouTube.
     *
     * YouTube giờ là **nguồn duy nhất** — cả kho gợi ý lẫn tìm kiếm đều đi qua đây.
     * Kết quả chưa có URL phát; URL được resolve lúc bấm phát
     * ([prepareForPlayback]).
     */
    suspend fun searchYouTube(
        query: String,
        limit: Int = 12,
        filter: YouTubeMusicSource.SearchFilter = YouTubeMusicSource.SearchFilter.SONG
    ): List<Track> = YouTubeMusicSource.search(query, limit, filter)

    /**
     * Một trang kết quả tìm kiếm, kèm token để lấy trang kế.
     *
     * YouTube trả cố định 20 dòng mỗi trang, nên `limit` ở đây chỉ để cắt bớt chứ
     * không xin được thêm. Muốn có thêm kết quả thì gọi lại với `continuation`.
     */
    suspend fun searchYouTubePage(
        query: String,
        filter: YouTubeMusicSource.SearchFilter = YouTubeMusicSource.SearchFilter.SONG,
        continuation: String? = null,
        limit: Int = Int.MAX_VALUE
    ): YouTubeMusicSource.SearchPage =
        YouTubeMusicSource.searchPage(query, filter, continuation, limit)

    /** Gợi ý cụm từ khi đang gõ trong ô search. Rỗng nếu mất mạng. */
    suspend fun searchSuggestions(input: String, limit: Int = 8): List<String> =
        try {
            YouTubeMusicSource.suggestions(input, limit)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // Typeahead là tiện ích: hỏng thì im lặng bỏ qua, không được làm phiền
            // người dùng bằng lỗi khi họ chỉ đang gõ dở một chữ.
            Log.w("MusicRepository", "searchSuggestions failed", error)
            emptyList()
        }

    /**
     * Lịch sử nghe của tài khoản YouTube đã kết nối, hoặc rỗng nếu chưa kết nối.
     *
     * Đây là tín hiệu gu **có sẵn từ trước khi cài app**, khác với [restorePlayHistory]
     * (chỉ có từ lần cài). Nhờ nó người dùng mới cài đã thấy gợi ý đúng gu ngay thay vì
     * phải nghe vài chục bài để mô hình học.
     */
    suspend fun loadAccountHistory(limit: Int = 100): List<Track> =
        try {
            YouTubeMusicSource.history(limit)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // Lịch sử là phần thêm: mất nó thì gợi ý vẫn chạy bằng dữ liệu trên máy,
            // nên không được để lỗi mạng ở đây chặn cả luồng khởi động.
            Log.w("MusicRepository", "loadAccountHistory failed", error)
            emptyList()
        }

    /**
     * Chuẩn bị một bài để phát.
     *
     * Bài YouTube lúc tìm kiếm **chưa có URL phát**: URL đó chỉ lấy được từ
     * `/player`, và sống chừng 6 giờ. Vì vậy URL phải lấy lại **mỗi lần phát**,
     * kể cả khi bài đã có `audioUrl` trong DB (playlist/liked lưu URL của lần
     * nghe trước — phát lại URL đó chỉ nhận 403). [YouTubeMusicSource] cache
     * trong bộ nhớ nên lần phát trong cùng phiên không tốn thêm request.
     *
     * Kết quả probe đuôi file đã có sẵn trong [YouTubeMusicSource.YouTubeStream]
     * (resolve đã dò để chọn client), nên không dò lại lần nữa.
     */
    suspend fun prepareForPlayback(track: Track): Track {
        if (track.source != TrackSource.YOUTUBE) return track
        // Bài đã tải về máy thì player đọc tệp cục bộ (`mediaItemFor` ưu tiên URI của
        // DownloadStore). Phải điền audioUrl = URI cục bộ chứ không trả nguyên trạng:
        // bài trong queue lúc tìm kiếm vốn có `audioUrl` rỗng, mà mọi đường phát đều
        // coi "resolve xong mà audioUrl vẫn rỗng" là KHÔNG PHÁT ĐƯỢC — hệ quả là bài
        // đã tải về lại bị báo lỗi "Không phát được bài này lúc này" ngay khi offline,
        // dù file nằm nguyên trong máy.
        val localUri = DownloadStore.uriFor(track.id)
        if (localUri != null) return track.copy(audioUrl = localUri.toString())

        val stream = try {
            YouTubeMusicSource.resolveStream(track.sourceId)
        } catch (error: Exception) {
            Log.w("MusicRepository", "resolve YouTube stream failed", error)
            null
        }

        if (stream == null) {
            // Không resolve được nhưng đang có URL cũ: vẫn thử phát, biết đâu URL
            // còn sống — thà thử rồi báo lỗi của player còn hơn chặn luôn.
            if (track.audioUrl.isNotBlank()) return track
            return track.copy(
                isPlayable = false,
                unplayableReason = tr(
                    "YouTube wouldn't serve this track right now.",
                    "YouTube không phục vụ bài này lúc này."
                )
            )
        }

        return track.copy(
            audioUrl = stream.url,
            mimeType = YouTubeMusicSource.normalizeMimeType(stream.mimeType),
            durationMs = if (stream.durationMs > 0L) stream.durationMs else track.durationMs,
            streamWarning = if (stream.capped) {
                tr(
                    "YouTube is only serving the beginning of this track right now.",
                    "YouTube hiện chỉ phát được phần đầu của bài này."
                )
            } else {
                null
            }
        )
    }

    /**
     * Lời bài hát cho một bài, ưu tiên cache rồi mới gọi mạng.
     *
     * Hai nguồn theo thứ tự: YouTube Music (lời đồng bộ có mốc thời gian từng dòng,
     * client IOS_MUSIC) rồi LRCLIB (nguồn mở, plain + synced). Kết quả cache trong
     * Room (`lyrics`, v7) — lời cũ hơn 30 ngày được lấy lại vì nguồn có thể bổ sung.
     * Bài không phải YouTube (nhạc trong máy) chưa hỗ trợ vì không có videoId.
     */
    suspend fun lyricsFor(track: Track): Lyrics? {
        if (track.source != TrackSource.YOUTUBE || track.sourceId.isBlank()) return null

        val cacheKey = "${track.sourceId}$LYRICS_CACHE_SUFFIX"
        db.lyricsDao().get(cacheKey)?.let { cached ->
            // Kết quả rỗng ("none") hết hạn nhanh hơn (24h thay vì 30 ngày): nguồn có
            // thể được đăng bổ sung, và không nên kẹt ở "không có lời" quá lâu. Đúng
            // hướng này limusic cũng cache miss ngắn hạn (`lyrics_cache`).
            val ttl = if (cached.source == "none") LYRICS_MISS_TTL_MS else LYRICS_CACHE_TTL_MS
            val age = System.currentTimeMillis() - cached.fetchedAt
            if (age < ttl) return decodeLyrics(cached)
            // Hết hạn: xoá bản cũ rồi mạng lấy lại; mạng hỏng thì trả bản cũ vẫn hơn không.
        }

        val fetched = try {
            // Chạy 9 nguồn theo thứ tự ưu tiên của limusic (2 đợt song song): YouTube
            // timed → limusic → LRCLIB → lyricsplus → unison → boidu → netease → qq →
            // kugou → plain. Bài hiếm có thể chỉ tồn tại ở đúng một nguồn.
            LyricsSource.fetch(
                videoId = track.sourceId,
                title = track.title,
                artist = track.artist,
                album = track.album.takeIf { it.isNotBlank() && it != "Single" },
                durationMs = track.durationMs
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w("MusicRepository", "lyrics fetch failed", error)
            null
        } ?: run {
            // Cache cả KẾT QUẢ RỖNG (ngắn hạn): không vậy thì mỗi lần mở Now Playing
            // của một bài không có lời lại quét cả 9 nguồn (tối ưu worst case ~40s).
            try {
                db.lyricsDao().insert(
                    LyricsEntity(
                        videoId = cacheKey,
                        synced = false,
                        source = "none",
                        linesJson = "[]",
                        fetchedAt = System.currentTimeMillis()
                    )
                )
            } catch (error: Exception) {
                Log.w("MusicRepository", "lyrics miss cache write failed", error)
            }
            return null
        }

        val entity = LyricsEntity(
            videoId = cacheKey,
            synced = fetched.synced,
            source = fetched.source,
            linesJson = encodeLyrics(fetched),
            fetchedAt = System.currentTimeMillis()
        )
        try {
            db.lyricsDao().insert(entity)
        } catch (error: Exception) {
            Log.w("MusicRepository", "lyrics cache write failed", error)
        }
        return fetched
    }

    private fun encodeLyrics(lyrics: Lyrics): String {
        val array = JSONArray()
        for (line in lyrics.lines) {
            val obj = JSONObject()
                .put("t", line.timeMs ?: -1L)
                .put("s", line.text)
            // Mốc kết thúc dòng (nguồn cấp) quyết định vệt chạy chữ khớp nhạc; rơi mất
            // nó qua cache thì lần mở sau vệt lại bò tới đầu dòng kế.
            line.endTimeMs?.let { obj.put("e", it) }
            // Mốc từng từ cũng phải sống qua cache; nếu không, lần mở sau bài hát
            // quay lại kiểu tô đều cả câu dù nguồn đã có timing từng chữ.
            if (line.words.isNotEmpty()) {
                val words = JSONArray()
                for (word in line.words) {
                    val wordObj = JSONObject()
                        .put("t", word.timeMs)
                        .put("s", word.text)
                    word.endTimeMs?.let { wordObj.put("e", it) }
                    words.put(wordObj)
                }
                obj.put("w", words)
            }
            array.put(obj)
        }
        return array.toString()
    }

    private fun decodeLyrics(entity: LyricsEntity): Lyrics {
        val lines = mutableListOf<LyricLine>()
        val array = JSONArray(entity.linesJson)
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val time = item.optLong("t", -1L)
            val end = item.optLong("e", -1L)
            val text = item.optString("s")
            if (text.isNotBlank()) {
                val words = mutableListOf<LyricWord>()
                item.optJSONArray("w")?.let { wordArray ->
                    for (j in 0 until wordArray.length()) {
                        val word = wordArray.optJSONObject(j) ?: continue
                        val wordTime = word.optLong("t", -1L)
                        if (wordTime < 0) continue
                        val wordEnd = word.optLong("e", -1L)
                        words += LyricWord(
                            timeMs = wordTime,
                            endTimeMs = if (wordEnd > wordTime) wordEnd else null,
                            text = word.optString("s")
                        )
                    }
                }
                lines += LyricLine(
                    timeMs = if (time >= 0) time else null,
                    text = text,
                    endTimeMs = if (end > time) end else null,
                    words = words
                )
            }
        }
        return Lyrics(
            source = entity.source,
            synced = entity.synced && lines.isNotEmpty(),
            lines = lines,
            plainText = if (lines.isEmpty()) "" else lines.joinToString("\n") { it.text }
        )
    }

    /**
     * Kho ứng viên lấy từ mạng.
     *
     * Không còn bước "đệm" bằng kho Creative Commons: trước đây khi nguồn chính trả về
     * ít hơn 80 bài, hàm này tự thêm 16 bài SoundHelix giả để đủ số. Đó chính là những
     * gợi ý vô nghĩa người dùng thấy khi mạng chập chờn. Giờ pool ngắn thì để ngắn —
     * UI nói rõ "chưa đủ bài" thay vì lấp bằng thứ không ai muốn nghe.
     *
     * @param rotate khi true, lấy một lát cắt khác của cùng gu — có vậy kéo-để-làm-mới
     *   mới thật sự cho ra danh sách khác thay vì cùng một kết quả.
     *
     * Trả rỗng nghĩa là đang offline (hoặc YouTube không phục vụ): UI hiện thông báo
     * offline, không dựng gợi ý rác.
     */
    private suspend fun buildRemotePool(rotate: Boolean): List<Track> {
        // Đã kết nối YouTube thì đề xuất lấy TRỰC TIẾP từ trang chủ YouTube Music
        // (FEmusic_home — "Nghe lại", "Kết hợp cho bạn"...): đó là collaborative
        // filtering của Google trên lịch sử nghe thật của người dùng, không phải seed
        // thể loại tự dựng. Chưa kết nối thì giữ pool seed theo thể loại như cũ.
        // Home trả quá ít bài (bố cục đổi / tài khoản mới) thì rơi về pool seed.
        if (YouTubeMusicSource.hasAuthCookie()) {
            val home = try {
                YouTubeMusicSource.home(HOME_POOL_SIZE)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w("MusicRepository", "home feed failed, fallback to seeded pool", error)
                emptyList()
            }
            val ready = home.filter { it.isPlayable && it.isResolvable() }.distinctBy { it.id }
            if (ready.size >= HOME_POOL_MIN) {
                return ready
            }
        }
        val pool = fetchRemoteCatalog(cachedSeedGenres, rotate)
            // Bài chưa có URL phát là chuyện bình thường với YouTube: URL chỉ lấy được
            // lúc bấm phát. Nên chỉ loại bài mà nguồn đánh dấu là không phát được.
            .filter { it.isPlayable && it.isResolvable() }
            .distinctBy { it.id }
        return pool
    }

    /**
     * Đọc tên nguồn từ DB mà không làm sập app.
     *
     * Tên nguồn do app tự ghi, nên bình thường luôn hợp lệ — nhưng `valueOf` ném
     * `IllegalArgumentException` khi gặp tên lạ, và một dòng dữ liệu hỏng đủ
     * làm màn hình thư viện trắng.
     *
     * Dòng cũ ghi "AUDIUS"/"JAMENDO" vẫn đọc được (enum còn giữ hai hằng số đó),
     * nhưng nguồn mặc định cho dòng hỏng giờ là **YouTube** — nguồn duy nhất còn lại.
     * Đổi sang YouTube không làm bài cũ phát được (URL Audius đã chết), nhưng giữ cho
     * nhãn nguồn và đường resolve nhất quán với phần còn lại của app.
     */
    private fun safeSource(name: String): TrackSource =
        runCatching { TrackSource.valueOf(name) }.getOrDefault(TrackSource.YOUTUBE)

    companion object {
        /**
         * Hạn mức riêng cho từng nguồn trong kho ứng viên.
         *
         * Onsu chỉ còn YouTube là nguồn online, nên hạn mức giờ là "bao nhiêu bài YouTube
         * được giữ lại trong pool gợi ý". 120 đủ cho ~6 trang 20 bài mà vẫn không giữ
         * metadata thừa trong bộ nhớ.
         */
        private const val REMOTE_QUOTA = 120

        /**
         * Home feed (FEmusic_home) được tính là pool dùng được khi trả về ít nhất
         * [HOME_POOL_MIN] bài phát được; ít hơn nghĩa là YouTube trả bố cục lạ hoặc
         * tài khoản quá mới — rơi về pool seed theo thể loại như chưa đăng nhập.
         */
        private const val HOME_POOL_MIN = 8
        private const val HOME_POOL_SIZE = 30

        /**
         * Lời bài hát cache lâu bao nhiêu thì lấy lại từ nguồn (nguồn có thể được
         * người khác đăng bổ sung). 30 ngày đủ hiếm để không tốn request nhưng vẫn
         * "tự lành" khi nguồn bổ sung lời.
         */
        private const val LYRICS_CACHE_TTL_MS = 30L * 24L * 60L * 60L * 1000L

        /** Kết quả rỗng (không tìm thấy lời) được thử lại sau 24 giờ. */
        private const val LYRICS_MISS_TTL_MS = 24L * 60L * 60L * 1000L

        /**
         * Phiên bản khoá cache lời.
         *
         * 1.0.6 thêm mốc **từng từ** vào [Lyrics] và giữ khoảng trắng giữa các âm
         * tiết. Cache cũ chỉ có mốc dòng (hoặc từ đã bị trim mất dấu cách), nếu đọc
         * lại sẽ tiếp tục hiển thị vệt chạy đều / chữ bị tách sai. Đổi hậu tố khoá
         * là cách rẻ nhất để bỏ qua cache cũ mà không phải migration Room.
         */
        private const val LYRICS_CACHE_SUFFIX = "#w3"

        /**
         * Log lần nghe được giữ bao nhiêu ngày.
         *
         * 180 ngày ≈ 8,5 half-life của mô hình (21 ngày), tức đóng góp còn lại dưới
         * 0.3% — dưới ngưỡng làm thay đổi thứ tự. Giữ lâu hơn chỉ tốn dung lượng.
         */
        const val PLAY_EVENT_RETENTION_DAYS = 180

        /**
         * Gộp nhạc trong máy với nhạc mạng thành kho ứng viên.
         *
         * **Bài YouTube hợp lệ dù `audioUrl` rỗng.** URL phát của YouTube chỉ lấy được từ
         * `/player` vào đúng lúc bấm phát, nên kết quả tìm kiếm/lấy từ radio luôn có
         * `audioUrl = ""`. Bản trước lọc `audioUrl.isNotBlank()` cho mọi nguồn, nên bài
         * YouTube **không bao giờ** vào được pool gợi ý — đó là lý do YouTube chỉ dùng
         * được cho tìm kiếm. Điều kiện đúng là "nguồn này có cần URL sẵn hay không".
         */
        internal fun mergeCandidatePool(local: List<Track>, remote: List<Track>): List<Track> {
            val cappedRemote = remote
                .filter { it.isResolvable() }
                .distinctBy { it.id }
                .groupBy { it.source }
                .flatMap { (_, tracks) -> tracks.take(REMOTE_QUOTA) }

            return (local + cappedRemote)
                .filter { it.isResolvable() }
                .distinctBy { it.id }
        }

        /**
         * Bài này có phát được không?
         *
         * Bài trong máy phải có URI. Bài mạng phải có **hoặc** URL sẵn (nguồn cũ) **hoặc**
         * `sourceId` để resolve sau (YouTube) — thiếu cả hai thì mới là bài hỏng.
         */
        private fun Track.isResolvable(): Boolean = when (source) {
            TrackSource.LOCAL -> audioUrl.isNotBlank()
            TrackSource.YOUTUBE -> sourceId.isNotBlank() || audioUrl.isNotBlank()
            TrackSource.AUDIUS, TrackSource.JAMENDO -> audioUrl.isNotBlank()
        }
    }
}
