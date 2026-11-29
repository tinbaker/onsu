package com.onsu

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.onsu.data.local.AppDatabase
import com.onsu.data.local.entities.GameChartEntity
import com.onsu.data.local.entities.GameScoreEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Room schema validation runs when the migrated DB is first opened, so these tests
 * catch BOTH bad SQL and a migration whose CREATE statements drift from the entity
 * definitions (wrong column type, missing NOT NULL, wrong PK or index order).
 *
 * Two upgrade paths are covered: a real v4 install (4→5 only) and a very old v1
 * install (the complete 1→5 chain). `1.json` was never exported, so the v1 schema
 * is hand-built here, mirroring `MigrationTest`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GameMigrationTest {

    @Test
    fun `v4 to v5 creates game tables and keeps existing library data`() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        val dbName = "game_migration_v4.db"
        context.deleteDatabase(dbName)
        context.getDatabasePath(dbName).parentFile?.mkdirs()

        val legacy = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(dbName), null)
        legacy.createVersionFourSchema()
        legacy.insertV4Fixtures()
        legacy.version = 4
        legacy.close()

        val room = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6, AppDatabase.MIGRATION_6_7)
            .build()

        try {
            // Forces RoomOpenHelper.onOpen / schema validation for EVERY table.
            val sqlite = room.openHelper.writableDatabase
            assertGameSchema(sqlite)

            // Nothing that existed in v4 may be lost.
            assertEquals(1, room.likedTrackDao().getAllLikedTracks("acc_legacy").first().size)
            assertEquals("track_old", room.likedTrackDao().getAllLikedTracks("acc_legacy").first().first().trackId)
            assertEquals(1, room.playlistDao().getAllPlaylists("acc_legacy").first().size)
            assertEquals("offline.mp3", room.downloadDao().getDownload("track_offline")?.fileName)
            assertEquals("Khách", room.userDao().getCurrentUser()?.displayName)
            assertEquals(0, room.gameScoreDao().countAll())

            // The newly created tables must actually be usable through Room.
            room.gameChartDao().insertChart(
                GameChartEntity("song_x", "ASIAN", 1, "v1;1100;1;0@900")
            )
            assertEquals(
                "v1;1100;1;0@900",
                room.gameChartDao().getChart("song_x", "ASIAN", 1)?.encodedChart
            )
            room.gameScoreDao().insertScore(
                GameScoreEntity(
                    songId = "song_x",
                    difficulty = "ASIAN",
                    chartVersion = 1,
                    score = 1_000_000,
                    accuracy = 1.0,
                    maxCombo = 12,
                    playerName = "Khách",
                    playedAt = 1L
                )
            )
            val top = room.gameScoreDao().topScoresOnce("song_x", "ASIAN", 1)
            assertEquals(1, top.size)
            assertEquals(1_000_000, top.first().score)
        } finally {
            room.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `v1 to v5 full migration chain creates game tables and preserves legacy data`() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        val dbName = "game_migration_v1.db"
        context.deleteDatabase(dbName)
        context.getDatabasePath(dbName).parentFile?.mkdirs()

        val legacy = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(dbName), null)
        legacy.createVersionOneSchema()
        legacy.execSQL(
            "INSERT INTO users (id, email, displayName, photoUrl, isLoggedIn) " +
                "VALUES ('acc_legacy', 'legacy@example.com', 'Legacy', NULL, 1)"
        )
        legacy.execSQL(
            "INSERT INTO liked_tracks (trackId, title, artist, album, artworkUrl, streamUrl, " +
                "source, sourceId, durationMs, genre, likedAt) " +
                "VALUES ('track_old', 'Old song', 'Old artist', 'Old album', NULL, " +
                "'https://example.invalid/old.mp3', 'AUDIUS', 'old', 180000, 'Pop', 1)"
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
            assertGameSchema(sqlite)
            assertEquals(1, room.likedTrackDao().getAllLikedTracks("acc_legacy").first().size)
            assertTrue(room.likedTrackDao().getAllLikedTracks("someone_else").first().isEmpty())
            assertTrue(room.downloadDao().getAllDownloadsOnce().isEmpty())
            assertEquals(0, room.gameScoreDao().countAll())
        } finally {
            room.close()
            context.deleteDatabase(dbName)
        }
    }

    private fun assertGameSchema(db: SupportSQLiteDatabase) {
        val tables = db.stringColumn(
            "SELECT name FROM sqlite_master WHERE type = 'table' " +
                "AND name IN ('game_charts', 'game_scores') ORDER BY name"
        )
        assertEquals(listOf("game_charts", "game_scores"), tables)

        assertEquals(
            listOf("songId", "difficulty", "chartVersion", "encodedChart", "createdAt"),
            db.tableColumns("game_charts")
        )
        assertEquals(
            listOf(
                "id", "songId", "difficulty", "chartVersion", "score",
                "accuracy", "maxCombo", "playerName", "playedAt"
            ),
            db.tableColumns("game_scores")
        )

        val indexes = db.stringColumn(
            "SELECT sql FROM sqlite_master WHERE type = 'index' " +
                "AND name = 'index_game_scores_song_diff_score'"
        )
        assertEquals(1, indexes.size)
        assertTrue(
            "leaderboard index must be (songId, difficulty, score DESC): ${indexes.single()}",
            indexes.single().contains("`songId`") &&
                indexes.single().contains("`difficulty`") &&
                indexes.single().contains("`score` DESC")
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

    private fun SQLiteDatabase.insertV4Fixtures() {
        execSQL(
            "INSERT INTO users (id, email, displayName, photoUrl, isLoggedIn) " +
                "VALUES ('acc_legacy', 'legacy@example.com', 'Khách', NULL, 0)"
        )
        execSQL(
            "INSERT INTO liked_tracks (ownerId, trackId, title, artist, album, artworkUrl, " +
                "streamUrl, source, sourceId, durationMs, genre, likedAt) " +
                "VALUES ('acc_legacy', 'track_old', 'Old song', 'Old artist', 'Old album', NULL, " +
                "'https://example.invalid/old.mp3', 'AUDIUS', 'old', 180000, 'Pop', 1)"
        )
        execSQL(
            "INSERT INTO playlists (id, ownerId, title, isPrivate, createdAt) " +
                "VALUES ('pl_old', 'acc_legacy', 'Old playlist', 1, 1)"
        )
        execSQL(
            "INSERT INTO downloaded_tracks (trackId, title, artist, album, artworkUrl, streamUrl, " +
                "source, sourceId, durationMs, genre, fileName, fileSizeBytes, downloadedAt, " +
                "contentUri, displayName) " +
                "VALUES ('track_offline', 'Offline song', 'Offline artist', 'Old album', NULL, " +
                "'https://example.invalid/offline.mp3', 'AUDIUS', 'off', 180000, 'Pop', " +
                "'offline.mp3', 1024, 1, 'content://media/1', 'Offline song.mp3')"
        )
    }

    /** Exact schema from the exported `4.json` (v4 released database). */
    private fun SQLiteDatabase.createVersionFourSchema() {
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
    }

    /** Schema v1, hand-built because `1.json` was never exported. */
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
