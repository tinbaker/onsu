package com.onsu

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.onsu.data.local.AppDatabase
import com.onsu.data.local.entities.PlayEventEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Migration v5 → v6 (thêm `play_events`).
 *
 * Room validate schema khi mở DB đã migrate, nên test này bắt được **cả** SQL sai
 * **và** CREATE lệch so với entity (sai kiểu cột, thiếu NOT NULL, sai thứ tự index).
 * Đó là loại lỗi chỉ nổ trên máy người dùng đã cài bản cũ — tức là loại tệ nhất để
 * phát hiện muộn.
 *
 * Hai đường nâng cấp được phủ: một bản cài v5 thật (chỉ 5→6) và một bản v1 rất cũ
 * (chuỗi 1→6 đầy đủ). `1.json` chưa từng được export nên schema v1 dựng tay, giống
 * `MigrationTest` và `GameMigrationTest`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PlayEventMigrationTest {

    @Test
    fun `v5 to v6 adds the play events table and keeps the library`() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        val dbName = "play_events_v5.db"
        context.deleteDatabase(dbName)
        context.getDatabasePath(dbName).parentFile?.mkdirs()

        val legacy = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(dbName), null)
        legacy.createVersionFiveSchema()
        legacy.insertV5Fixtures()
        legacy.version = 5
        legacy.close()

        val room = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_5_6, AppDatabase.MIGRATION_6_7)
            .build()

        try {
            val sqlite = room.openHelper.writableDatabase
            assertPlayEventSchema(sqlite)

            // Không được mất dữ liệu cũ.
            assertEquals(1, room.likedTrackDao().getAllLikedTracks("acc_v5").first().size)
            assertEquals("track_old", room.likedTrackDao().getAllLikedTracks("acc_v5").first().first().trackId)
            assertEquals(1, room.playlistDao().getAllPlaylists("acc_v5").first().size)
            assertEquals("Pop", room.tasteProfileDao().getTasteProfile("acc_v5")?.selectedGenres)

            // Bảng mới dùng được qua Room (không chỉ tồn tại).
            assertEquals(0, room.playEventDao().countFor("acc_v5"))
            room.playEventDao().insert(
                PlayEventEntity(
                    ownerId = "acc_v5",
                    trackId = "yt_abc",
                    artistKey = "son tung m-tp",
                    artistName = "Sơn Tùng M-TP",
                    genreKey = "pop",
                    completionRatio = 0.92f,
                    liked = true,
                    playedAtMs = 1_700_000_000_000L
                )
            )
            val events = room.playEventDao().recent("acc_v5", 0L)
            assertEquals(1, events.size)
            assertEquals("yt_abc", events.first().trackId)
            assertEquals(0.92f, events.first().completionRatio, 0.0001f)
            assertEquals(1_700_000_000_000L, events.first().playedAtMs)
        } finally {
            room.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `v1 to v6 full chain still adds play events`() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        val dbName = "play_events_v1.db"
        context.deleteDatabase(dbName)
        context.getDatabasePath(dbName).parentFile?.mkdirs()

        val legacy = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(dbName), null)
        legacy.createVersionOneSchema()
        legacy.execSQL(
            "INSERT INTO users (id, email, displayName, photoUrl, isLoggedIn) " +
                "VALUES ('acc_old', 'old@example.com', 'Old', NULL, 1)"
        )
        legacy.version = 1
        legacy.close()

        val room = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(
                AppDatabase.MIGRATION_1_2,
                AppDatabase.MIGRATION_2_3,
                AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5,
                AppDatabase.MIGRATION_5_6,
                AppDatabase.MIGRATION_6_7
            )
            .build()

        try {
            val sqlite = room.openHelper.writableDatabase
            assertPlayEventSchema(sqlite)
            assertEquals(0, room.playEventDao().countFor("acc_old"))
            // Tài khoản cũ không tự nhiên có lịch sử nghe — bảng mới bắt đầu rỗng.
            assertTrue(room.playEventDao().recent("acc_old", 0L).isEmpty())
        } finally {
            room.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `history is scoped per account`() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        val dbName = "play_events_scope.db"
        context.deleteDatabase(dbName)

        val room = Room.databaseBuilder(context, AppDatabase::class.java, dbName).build()
        try {
            listOf("acc_a", "acc_b").forEach { owner ->
                room.playEventDao().insert(
                    PlayEventEntity(
                        ownerId = owner,
                        trackId = "track_$owner",
                        artistKey = "artist",
                        artistName = "Artist",
                        genreKey = "pop",
                        completionRatio = 1f,
                        liked = false,
                        playedAtMs = 1L
                    )
                )
            }

            assertEquals(1, room.playEventDao().countFor("acc_a"))
            assertEquals(1, room.playEventDao().countFor("acc_b"))
            // Xoá của người này không được đụng tới người kia.
            room.playEventDao().clearFor("acc_a")
            assertEquals(0, room.playEventDao().countFor("acc_a"))
            assertEquals(1, room.playEventDao().countFor("acc_b"))
        } finally {
            room.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `pruning drops only events older than the cutoff`() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        val dbName = "play_events_prune.db"
        context.deleteDatabase(dbName)

        val room = Room.databaseBuilder(context, AppDatabase::class.java, dbName).build()
        try {
            listOf(1_000L, 5_000L, 9_000L).forEach { at ->
                room.playEventDao().insert(
                    PlayEventEntity(
                        ownerId = "acc",
                        trackId = "t$at",
                        artistKey = "a",
                        artistName = "A",
                        genreKey = "pop",
                        completionRatio = 1f,
                        liked = false,
                        playedAtMs = at
                    )
                )
            }

            room.playEventDao().pruneBefore("acc", 5_000L)

            val left = room.playEventDao().recent("acc", 0L)
            assertEquals(listOf(5_000L, 9_000L), left.map { it.playedAtMs })
        } finally {
            room.close()
            context.deleteDatabase(dbName)
        }
    }

    private fun assertPlayEventSchema(db: SupportSQLiteDatabase) {
        assertEquals(
            listOf(
                "id", "ownerId", "trackId", "artistKey", "artistName",
                "genreKey", "completionRatio", "liked", "playedAtMs"
            ),
            db.tableColumns("play_events")
        )

        val indexes = db.stringColumn(
            "SELECT name FROM sqlite_master WHERE type = 'index' " +
                "AND tbl_name = 'play_events' AND name LIKE 'index_%' ORDER BY name"
        )
        assertEquals(
            listOf(
                "index_play_events_owner_artist",
                "index_play_events_owner_time",
                "index_play_events_owner_track"
            ),
            indexes
        )
    }

    private fun SupportSQLiteDatabase.stringColumn(sql: String): List<String> =
        query(SimpleSQLiteQuery(sql)).use { cursor ->
            val result = mutableListOf<String>()
            while (cursor.moveToNext()) result.add(cursor.getString(0))
            result
        }

    private fun SupportSQLiteDatabase.tableColumns(table: String): List<String> =
        query(SimpleSQLiteQuery("PRAGMA table_info(`$table`)")).use { cursor ->
            val nameIndex = cursor.getColumnIndexOrThrow("name")
            val result = mutableListOf<String>()
            while (cursor.moveToNext()) result.add(cursor.getString(nameIndex))
            result
        }

    private fun SQLiteDatabase.insertV5Fixtures() {
        execSQL(
            "INSERT INTO users (id, email, displayName, photoUrl, isLoggedIn) " +
                "VALUES ('acc_v5', 'v5@example.com', 'V5', NULL, 1)"
        )
        execSQL(
            "INSERT INTO liked_tracks (ownerId, trackId, title, artist, album, artworkUrl, " +
                "streamUrl, source, sourceId, durationMs, genre, likedAt) " +
                "VALUES ('acc_v5', 'track_old', 'Old song', 'Old artist', 'Old album', NULL, " +
                "'https://example.invalid/old.mp3', 'YOUTUBE', 'old', 180000, 'Pop', 1)"
        )
        execSQL(
            "INSERT INTO playlists (id, ownerId, title, isPrivate, createdAt) " +
                "VALUES ('pl_v5', 'acc_v5', 'V5 playlist', 1, 1)"
        )
        execSQL(
            "INSERT INTO taste_profile (ownerId, selectedArtists, selectedGenres, updatedAt) " +
                "VALUES ('acc_v5', 'Son Tung', 'Pop', 1)"
        )
    }

    /** Schema v5 — đúng như `5.json` đã export. */
    private fun SQLiteDatabase.createVersionFiveSchema() {
        execSQL(
            "CREATE TABLE IF NOT EXISTS `playback_session` (`ownerId` TEXT NOT NULL, " +
                "`trackId` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, " +
                "`album` TEXT NOT NULL, `artworkUrl` TEXT, `streamUrl` TEXT NOT NULL, " +
                "`source` TEXT NOT NULL, `sourceId` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, " +
                "`genre` TEXT NOT NULL, `positionMs` INTEGER NOT NULL, `playlistMode` TEXT NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`ownerId`))"
        )
        execSQL(
            "CREATE TABLE IF NOT EXISTS `liked_tracks` (`ownerId` TEXT NOT NULL, " +
                "`trackId` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, " +
                "`album` TEXT NOT NULL, `artworkUrl` TEXT, `streamUrl` TEXT NOT NULL, " +
                "`source` TEXT NOT NULL, `sourceId` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, " +
                "`genre` TEXT NOT NULL, `likedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`ownerId`, `trackId`))"
        )
        execSQL(
            "CREATE TABLE IF NOT EXISTS `playlists` (`id` TEXT NOT NULL, `ownerId` TEXT NOT NULL, " +
                "`title` TEXT NOT NULL, `isPrivate` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))"
        )
        execSQL(
            "CREATE TABLE IF NOT EXISTS `playlist_items` (`playlistId` TEXT NOT NULL, " +
                "`position` INTEGER NOT NULL, `trackId` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`artist` TEXT NOT NULL, `album` TEXT NOT NULL, `artworkUrl` TEXT, " +
                "`streamUrl` TEXT NOT NULL, `source` TEXT NOT NULL, `sourceId` TEXT NOT NULL, " +
                "`durationMs` INTEGER NOT NULL, `genre` TEXT NOT NULL, " +
                "PRIMARY KEY(`playlistId`, `position`))"
        )
        execSQL(
            "CREATE TABLE IF NOT EXISTS `taste_profile` (`ownerId` TEXT NOT NULL, " +
                "`selectedArtists` TEXT NOT NULL, `selectedGenres` TEXT NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`ownerId`))"
        )
        execSQL(
            "CREATE TABLE IF NOT EXISTS `users` (`id` TEXT NOT NULL, `email` TEXT NOT NULL, " +
                "`displayName` TEXT NOT NULL, `photoUrl` TEXT, `isLoggedIn` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))"
        )
        execSQL(
            "CREATE TABLE IF NOT EXISTS `downloaded_tracks` (`trackId` TEXT NOT NULL, " +
                "`title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, " +
                "`artworkUrl` TEXT, `streamUrl` TEXT NOT NULL, `source` TEXT NOT NULL, " +
                "`sourceId` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `genre` TEXT NOT NULL, " +
                "`fileName` TEXT NOT NULL, `fileSizeBytes` INTEGER NOT NULL, " +
                "`downloadedAt` INTEGER NOT NULL, `contentUri` TEXT NOT NULL, " +
                "`displayName` TEXT NOT NULL, PRIMARY KEY(`trackId`))"
        )
        execSQL(
            "CREATE TABLE IF NOT EXISTS `game_charts` (`songId` TEXT NOT NULL, " +
                "`difficulty` TEXT NOT NULL, `chartVersion` INTEGER NOT NULL, " +
                "`encodedChart` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`songId`, `difficulty`, `chartVersion`))"
        )
        execSQL(
            "CREATE TABLE IF NOT EXISTS `game_scores` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`songId` TEXT NOT NULL, `difficulty` TEXT NOT NULL, " +
                "`chartVersion` INTEGER NOT NULL, `score` INTEGER NOT NULL, " +
                "`accuracy` REAL NOT NULL, `maxCombo` INTEGER NOT NULL, " +
                "`playerName` TEXT NOT NULL, `playedAt` INTEGER NOT NULL)"
        )
        execSQL(
            "CREATE INDEX IF NOT EXISTS `index_game_scores_song_diff_score` " +
                "ON `game_scores` (`songId` ASC, `difficulty` ASC, `score` DESC)"
        )
    }

    /** Schema v1, dựng tay vì `1.json` chưa từng được export. */
    private fun SQLiteDatabase.createVersionOneSchema() {
        execSQL(
            "CREATE TABLE IF NOT EXISTS `playback_session` (`id` INTEGER NOT NULL, " +
                "`trackId` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, " +
                "`album` TEXT NOT NULL, `artworkUrl` TEXT, `streamUrl` TEXT NOT NULL, " +
                "`source` TEXT NOT NULL, `sourceId` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, " +
                "`genre` TEXT NOT NULL, `positionMs` INTEGER NOT NULL, `playlistMode` TEXT NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        execSQL(
            "CREATE TABLE IF NOT EXISTS `liked_tracks` (`trackId` TEXT NOT NULL, " +
                "`title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, " +
                "`artworkUrl` TEXT, `streamUrl` TEXT NOT NULL, `source` TEXT NOT NULL, " +
                "`sourceId` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `genre` TEXT NOT NULL, " +
                "`likedAt` INTEGER NOT NULL, PRIMARY KEY(`trackId`))"
        )
        execSQL(
            "CREATE TABLE IF NOT EXISTS `playlists` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`isPrivate` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        execSQL(
            "CREATE TABLE IF NOT EXISTS `playlist_items` (`playlistId` TEXT NOT NULL, " +
                "`position` INTEGER NOT NULL, `trackId` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`artist` TEXT NOT NULL, `album` TEXT NOT NULL, `artworkUrl` TEXT, " +
                "`streamUrl` TEXT NOT NULL, `source` TEXT NOT NULL, `sourceId` TEXT NOT NULL, " +
                "`durationMs` INTEGER NOT NULL, `genre` TEXT NOT NULL, " +
                "PRIMARY KEY(`playlistId`, `position`))"
        )
        execSQL(
            "CREATE TABLE IF NOT EXISTS `taste_profile` (`id` INTEGER NOT NULL, " +
                "`selectedArtists` TEXT NOT NULL, `selectedGenres` TEXT NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        execSQL(
            "CREATE TABLE IF NOT EXISTS `users` (`id` TEXT NOT NULL, `email` TEXT NOT NULL, " +
                "`displayName` TEXT NOT NULL, `photoUrl` TEXT, `isLoggedIn` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))"
        )
    }
}
