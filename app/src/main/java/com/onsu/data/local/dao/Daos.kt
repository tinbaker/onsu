package com.onsu.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.onsu.data.local.entities.DownloadedTrackEntity
import com.onsu.data.local.entities.GameChartEntity
import com.onsu.data.local.entities.GameScoreEntity
import com.onsu.data.local.entities.LikedTrackEntity
import com.onsu.data.local.entities.LyricsEntity
import com.onsu.data.local.entities.PlayEventEntity
import com.onsu.data.local.entities.PlaybackSessionEntity
import com.onsu.data.local.entities.PlaylistEntity
import com.onsu.data.local.entities.PlaylistItemEntity
import com.onsu.data.local.entities.TasteProfileEntity
import com.onsu.data.local.entities.UserEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SessionDao {
    @Query("SELECT * FROM playback_session WHERE ownerId = :ownerId LIMIT 1")
    suspend fun getSession(ownerId: String): PlaybackSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSession(session: PlaybackSessionEntity)
}

@Dao
interface LikedTrackDao {
    @Query("SELECT * FROM liked_tracks WHERE ownerId = :ownerId ORDER BY likedAt DESC")
    fun getAllLikedTracks(ownerId: String): Flow<List<LikedTrackEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLikedTrack(track: LikedTrackEntity)

    @Query("DELETE FROM liked_tracks WHERE ownerId = :ownerId AND trackId = :trackId")
    suspend fun deleteLikedTrack(ownerId: String, trackId: String)

    @Query("SELECT EXISTS(SELECT 1 FROM liked_tracks WHERE ownerId = :ownerId AND trackId = :trackId)")
    suspend fun isLiked(ownerId: String, trackId: String): Boolean
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists WHERE ownerId = :ownerId ORDER BY createdAt DESC")
    fun getAllPlaylists(ownerId: String): Flow<List<PlaylistEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity)

    @Query("DELETE FROM playlists WHERE id = :playlistId AND ownerId = :ownerId")
    suspend fun deletePlaylist(ownerId: String, playlistId: String)

    /**
     * Xoá items của playlist đã bị xoá. Schema không có FK cascade, nên nếu chỉ xoá
     * dòng `playlists` thì `playlist_items` ở lại vĩnh viễn — không ai nhìn thấy vì
     * mọi query đọc items đều join qua `playlists`, chúng chỉ âm thầm phình file DB.
     */
    @Query("DELETE FROM playlist_items WHERE playlistId = :playlistId")
    suspend fun deleteAllItemsOfPlaylist(playlistId: String)

    /**
     * Join sang `playlists` để id playlist của tài khoản khác (dù đoán được) cũng không
     * đọc ra được bài hát.
     */
    @Query(
        "SELECT items.* FROM playlist_items AS items " +
            "INNER JOIN playlists AS p ON p.id = items.playlistId " +
            "WHERE items.playlistId = :playlistId AND p.ownerId = :ownerId " +
            "ORDER BY items.position ASC"
    )
    fun getItemsForPlaylist(playlistId: String, ownerId: String): Flow<List<PlaylistItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistItem(item: PlaylistItemEntity)

    @Query("DELETE FROM playlist_items WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeItemFromPlaylist(playlistId: String, trackId: String)

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_items WHERE playlistId = :playlistId")
    suspend fun getNextPosition(playlistId: String): Int

    @Query("SELECT EXISTS(SELECT 1 FROM playlist_items WHERE playlistId = :playlistId AND trackId = :trackId)")
    suspend fun containsTrack(playlistId: String, trackId: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM playlists WHERE id = :playlistId AND ownerId = :ownerId)")
    suspend fun isOwnedBy(playlistId: String, ownerId: String): Boolean
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloaded_tracks ORDER BY downloadedAt DESC")
    fun getAllDownloads(): Flow<List<DownloadedTrackEntity>>

    @Query("SELECT * FROM downloaded_tracks ORDER BY downloadedAt DESC")
    suspend fun getAllDownloadsOnce(): List<DownloadedTrackEntity>

    @Query("SELECT * FROM downloaded_tracks WHERE trackId = :trackId LIMIT 1")
    suspend fun getDownload(trackId: String): DownloadedTrackEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveDownload(track: DownloadedTrackEntity)

    @Query("DELETE FROM downloaded_tracks WHERE trackId = :trackId")
    suspend fun deleteDownload(trackId: String)
}

@Dao
interface TasteProfileDao {
    @Query("SELECT * FROM taste_profile WHERE ownerId = :ownerId LIMIT 1")
    suspend fun getTasteProfile(ownerId: String): TasteProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveTasteProfile(profile: TasteProfileEntity)
}

@Dao
interface UserDao {
    @Query("SELECT * FROM users LIMIT 1")
    fun getCurrentUserFlow(): Flow<UserEntity?>

    @Query("SELECT * FROM users LIMIT 1")
    suspend fun getCurrentUser(): UserEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveUser(user: UserEntity)

    @Query("DELETE FROM users")
    suspend fun clearUser()
}

/**
 * Log lần nghe, dùng để dựng lại gu khi mở app.
 *
 * Cố ý **không** có `update`/`delete` theo từng dòng: đây là log chỉ-ghi-thêm. Xoá chỉ
 * xảy ra theo tài khoản (đăng xuất / reset), để không ai vô tình làm mất lịch sử bằng
 * một lệnh sửa.
 */
@Dao
interface PlayEventDao {
    @Insert
    suspend fun insert(event: PlayEventEntity): Long

    /**
     * Các lần nghe **kể từ** một mốc thời gian.
     *
     * Có mốc vì bằng chứng cũ hơn vài half-life (21 ngày) đóng góp không đáng kể, và
     * nạp cả năm lịch sử vào RAM chỉ để nhân với một số gần 0 là lãng phí — trên máy
     * thật người dùng nghe vài nghìn bài.
     */
    @Query(
        "SELECT * FROM play_events WHERE ownerId = :ownerId AND playedAtMs >= :sinceMs " +
            "ORDER BY playedAtMs ASC"
    )
    suspend fun recent(ownerId: String, sinceMs: Long): List<PlayEventEntity>

    @Query("SELECT COUNT(*) FROM play_events WHERE ownerId = :ownerId")
    suspend fun countFor(ownerId: String): Int

    /** Xoá lịch sử của một tài khoản (đăng xuất, hoặc người dùng xoá gu đã học). */
    @Query("DELETE FROM play_events WHERE ownerId = :ownerId")
    suspend fun clearFor(ownerId: String)

    /**
     * Dọn log quá cũ.
     *
     * Log vô hạn sẽ phình theo thời gian dù mỗi dòng chỉ vài chục byte. 180 ngày ≈ 8,5
     * half-life, tức đóng góp còn lại dưới 0,3% — không ảnh hưởng kết quả chấm điểm.
     */
    @Query("DELETE FROM play_events WHERE ownerId = :ownerId AND playedAtMs < :beforeMs")
    suspend fun pruneBefore(ownerId: String, beforeMs: Long)
}

/**
 * Immutable chart store. `IGNORE` makes `getOrCreate()` race-safe: if two coroutines
 * generate the same key at once, both produce a byte-identical chart (the generator
 * is pinned/deterministic) and the loser's insert is simply discarded.
 */
@Dao
interface GameChartDao {
    @Query(
        "SELECT * FROM game_charts " +
            "WHERE songId = :songId AND difficulty = :difficulty AND chartVersion = :chartVersion " +
            "LIMIT 1"
    )
    suspend fun getChart(
        songId: String,
        difficulty: String,
        chartVersion: Int
    ): GameChartEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertChart(chart: GameChartEntity): Long
}

@Dao
interface GameScoreDao {
    @Insert
    suspend fun insertScore(score: GameScoreEntity): Long

    /** Top 10 for one song + difficulty, restricted to the current chart version. */
    @Query(
        "SELECT * FROM game_scores " +
            "WHERE songId = :songId AND difficulty = :difficulty AND chartVersion = :chartVersion " +
            "ORDER BY score DESC, playedAt ASC LIMIT 10"
    )
    fun topScores(
        songId: String,
        difficulty: String,
        chartVersion: Int
    ): Flow<List<GameScoreEntity>>

    /** Same ranking, once, for results screens and tests that do not need a Flow. */
    @Query(
        "SELECT * FROM game_scores " +
            "WHERE songId = :songId AND difficulty = :difficulty AND chartVersion = :chartVersion " +
            "ORDER BY score DESC, playedAt ASC LIMIT 10"
    )
    suspend fun topScoresOnce(
        songId: String,
        difficulty: String,
        chartVersion: Int
    ): List<GameScoreEntity>

    @Query("SELECT COUNT(*) FROM game_scores")
    suspend fun countAll(): Int
}

@Dao
interface LyricsDao {
    @Query("SELECT * FROM lyrics WHERE videoId = :videoId")
    suspend fun get(videoId: String): LyricsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: LyricsEntity)
}
