package com.example.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.entity.PlaylistEntity
import com.example.data.local.entity.SmartCollectionEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PureTubeDatabaseMigrationTest {

    @Test
    fun `fresh v5 database supports syncId on playlists and smart collections`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PureTubeDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        try {
            assertEquals(5, db.openHelper.readableDatabase.version)
            val now = 1_700_000_000_000L
            val plId = db.playlistDao().insertPlaylist(
                PlaylistEntity(title = "Избранное", createdAt = now, updatedAt = now, syncId = "pl_abc123")
            )
            val pl = db.playlistDao().getPlaylistBySyncId("pl_abc123")
            assertNotNull(pl)
            assertEquals(plId, pl?.playlistId)

            val scId = db.smartCollectionDao().upsert(
                SmartCollectionEntity(
                    title = "Linux уроки",
                    keywordsCsv = "linux, bash",
                    createdAt = now,
                    updatedAt = now,
                    syncId = "sc_linux"
                )
            )
            val sc = db.smartCollectionDao().getCollectionBySyncId("sc_linux")
            assertNotNull(sc)
            assertEquals(scId, sc?.collectionId)
        } finally {
            db.close()
        }
    }

    @Test
    fun `migrates existing v3 database to v5 preserving playlists and smart collections`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_v3_v5_test.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `channels` (`channelId` TEXT NOT NULL PRIMARY KEY, `name` TEXT NOT NULL, `url` TEXT NOT NULL, `avatarUrl` TEXT NOT NULL, `bannerUrl` TEXT NOT NULL, `subscriberCount` INTEGER NOT NULL, `description` TEXT NOT NULL, `isSubscribed` INTEGER NOT NULL, `notificationsEnabled` INTEGER NOT NULL, `subscribedAt` INTEGER NOT NULL, `lastSyncedAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `videos` (`videoId` TEXT NOT NULL PRIMARY KEY, `title` TEXT NOT NULL, `url` TEXT NOT NULL, `channelId` TEXT NOT NULL, `channelName` TEXT NOT NULL, `channelUrl` TEXT NOT NULL, `channelAvatarUrl` TEXT NOT NULL, `thumbnailUrl` TEXT NOT NULL, `durationSec` INTEGER NOT NULL, `viewCount` INTEGER NOT NULL, `uploadedAtText` TEXT NOT NULL, `uploadedAtEpoch` INTEGER NOT NULL, `isShort` INTEGER NOT NULL, `sourceType` TEXT NOT NULL, `isNotInterested` INTEGER NOT NULL, `cachedAt` INTEGER NOT NULL, `description` TEXT NOT NULL DEFAULT '')")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_videos_channelId` ON `videos` (`channelId`)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_videos_uploadedAtEpoch` ON `videos` (`uploadedAtEpoch`)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_videos_sourceType` ON `videos` (`sourceType`)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `watch_history` (`videoId` TEXT NOT NULL PRIMARY KEY, `positionSec` INTEGER NOT NULL, `durationSec` INTEGER NOT NULL, `watchCount` INTEGER NOT NULL, `watchedAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `watch_later` (`videoId` TEXT NOT NULL PRIMARY KEY, `addedAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `playlists` (`playlistId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `playlist_items` (`playlistId` INTEGER NOT NULL, `videoId` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`playlistId`, `videoId`))")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_items_playlistId` ON `playlist_items` (`playlistId`)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_items_videoId` ON `playlist_items` (`videoId`)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `downloads` (`videoId` TEXT NOT NULL PRIMARY KEY, `title` TEXT NOT NULL, `channelName` TEXT NOT NULL, `channelId` TEXT NOT NULL, `thumbnailUrl` TEXT NOT NULL, `durationSec` INTEGER NOT NULL, `status` TEXT NOT NULL, `progress` INTEGER NOT NULL, `totalBytes` INTEGER NOT NULL, `downloadedBytes` INTEGER NOT NULL, `filePath` TEXT, `quality` TEXT NOT NULL, `errorMessage` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `search_history` (`query` TEXT NOT NULL PRIMARY KEY, `searchedAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `hidden_channels` (`channelId` TEXT NOT NULL PRIMARY KEY, `channelName` TEXT NOT NULL, `hiddenAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `smart_collections` (`collectionId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `description` TEXT NOT NULL, `keywordsCsv` TEXT NOT NULL, `channelFilter` TEXT NOT NULL, `watchFilter` TEXT NOT NULL, `sourceScope` TEXT NOT NULL, `minDurationMin` INTEGER NOT NULL, `maxDurationMin` INTEGER NOT NULL, `isPinned` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")

        rawDb.execSQL("INSERT INTO playlists (`playlistId`, `title`, `createdAt`, `updatedAt`) VALUES (1, 'Мои курсы', 1000, 2000)")
        rawDb.execSQL("INSERT INTO smart_collections (`collectionId`, `title`, `description`, `keywordsCsv`, `channelFilter`, `watchFilter`, `sourceScope`, `minDurationMin`, `maxDurationMin`, `isPinned`, `createdAt`, `updatedAt`) VALUES (1, 'Kubernetes', '', 'k8s', '', 'ANY', 'ALL_LOCAL', 0, 0, 1, 1000, 2000)")
        rawDb.version = 3
        rawDb.close()

        val migrated = Room.databaseBuilder(context, PureTubeDatabase::class.java, dbName)
            .addMigrations(
                PureTubeDatabase.MIGRATION_1_2,
                PureTubeDatabase.MIGRATION_2_3,
                PureTubeDatabase.MIGRATION_3_4,
                PureTubeDatabase.MIGRATION_4_5,
                PureTubeDatabase.MIGRATION_1_5,
                PureTubeDatabase.MIGRATION_2_5,
                PureTubeDatabase.MIGRATION_3_5
            )
            .allowMainThreadQueries()
            .build()

        try {
            assertEquals(5, migrated.openHelper.readableDatabase.version)
            val playlist = migrated.playlistDao().getPlaylistById(1L)
            assertNotNull(playlist)
            assertEquals("Мои курсы", playlist?.title)
            assertEquals("", playlist?.syncId)

            val collection = migrated.smartCollectionDao().getCollectionById(1L)
            assertNotNull(collection)
            assertEquals("Kubernetes", collection?.title)
            assertEquals("", collection?.syncId)
        } finally {
            migrated.close()
            dbFile.delete()
        }
    }

    @Test
    fun `migrates legacy v1 database straight to v5 preserving channels videos and history`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_v1_v5_test.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        // Legacy v1 tables: missing notificationsEnabled in channels, missing description and indices in videos, missing smart_collections
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `channels` (`channelId` TEXT NOT NULL PRIMARY KEY, `name` TEXT NOT NULL, `url` TEXT NOT NULL, `avatarUrl` TEXT NOT NULL, `bannerUrl` TEXT NOT NULL, `subscriberCount` INTEGER NOT NULL, `description` TEXT NOT NULL, `isSubscribed` INTEGER NOT NULL, `subscribedAt` INTEGER NOT NULL, `lastSyncedAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `videos` (`videoId` TEXT NOT NULL PRIMARY KEY, `title` TEXT NOT NULL, `url` TEXT NOT NULL, `channelId` TEXT NOT NULL, `channelName` TEXT NOT NULL, `channelUrl` TEXT NOT NULL, `channelAvatarUrl` TEXT NOT NULL, `thumbnailUrl` TEXT NOT NULL, `durationSec` INTEGER NOT NULL, `viewCount` INTEGER NOT NULL, `uploadedAtText` TEXT NOT NULL, `uploadedAtEpoch` INTEGER NOT NULL, `isShort` INTEGER NOT NULL, `sourceType` TEXT NOT NULL, `isNotInterested` INTEGER NOT NULL, `cachedAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `watch_history` (`videoId` TEXT NOT NULL PRIMARY KEY, `positionSec` INTEGER NOT NULL, `durationSec` INTEGER NOT NULL, `watchCount` INTEGER NOT NULL, `watchedAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `watch_later` (`videoId` TEXT NOT NULL PRIMARY KEY, `addedAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `playlists` (`playlistId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `playlist_items` (`playlistId` INTEGER NOT NULL, `videoId` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`playlistId`, `videoId`))")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `downloads` (`videoId` TEXT NOT NULL PRIMARY KEY, `title` TEXT NOT NULL, `channelName` TEXT NOT NULL, `channelId` TEXT NOT NULL, `thumbnailUrl` TEXT NOT NULL, `durationSec` INTEGER NOT NULL, `status` TEXT NOT NULL, `progress` INTEGER NOT NULL, `totalBytes` INTEGER NOT NULL, `downloadedBytes` INTEGER NOT NULL, `filePath` TEXT, `quality` TEXT NOT NULL, `errorMessage` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `search_history` (`query` TEXT NOT NULL PRIMARY KEY, `searchedAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `hidden_channels` (`channelId` TEXT NOT NULL PRIMARY KEY, `channelName` TEXT NOT NULL, `hiddenAt` INTEGER NOT NULL)")

        rawDb.execSQL("INSERT INTO channels VALUES ('UC_1', 'Linux Dev', 'https://youtube.com/channel/UC_1', '', '', 1000, '', 1, 500, 500)")
        rawDb.execSQL("INSERT INTO videos VALUES ('vid_1', 'Kernel Talk', 'https://youtube.com/watch?v=vid_1', 'UC_1', 'Linux Dev', '', '', '', 600, 1200, '1d', 900, 0, 'subscription', 0, 900)")
        rawDb.execSQL("INSERT INTO watch_history VALUES ('vid_1', 120, 600, 1, 950)")
        rawDb.version = 1
        rawDb.close()

        val migrated = Room.databaseBuilder(context, PureTubeDatabase::class.java, dbName)
            .addMigrations(
                PureTubeDatabase.MIGRATION_1_2,
                PureTubeDatabase.MIGRATION_2_3,
                PureTubeDatabase.MIGRATION_3_4,
                PureTubeDatabase.MIGRATION_4_5,
                PureTubeDatabase.MIGRATION_1_5,
                PureTubeDatabase.MIGRATION_2_5,
                PureTubeDatabase.MIGRATION_3_5
            )
            .allowMainThreadQueries()
            .build()

        try {
            val ch = migrated.channelDao().getChannelById("UC_1")
            assertNotNull(ch)
            assertEquals("Linux Dev", ch?.name)
            assertEquals(false, ch?.notificationsEnabled)

            val vid = migrated.videoDao().getVideoById("vid_1")
            assertNotNull(vid)
            assertEquals("Kernel Talk", vid?.title)
            assertEquals("", vid?.description)

            val hist = migrated.historyDao().getByVideoId("vid_1")
            assertNotNull(hist)
            assertEquals(120L, hist?.positionSec)
        } finally {
            migrated.close()
            dbFile.delete()
        }
    }

    @Test
    fun `reconciles broken v4 videos table missing description default and indices to v5`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_broken_v4_v5_test.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        // Simulate exact broken v4 schema from device: `videos.description` lacks DEFAULT '' and indices are missing
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `channels` (`channelId` TEXT NOT NULL PRIMARY KEY, `name` TEXT NOT NULL, `url` TEXT NOT NULL, `avatarUrl` TEXT NOT NULL, `bannerUrl` TEXT NOT NULL, `subscriberCount` INTEGER NOT NULL, `description` TEXT NOT NULL, `isSubscribed` INTEGER NOT NULL, `notificationsEnabled` INTEGER NOT NULL, `subscribedAt` INTEGER NOT NULL, `lastSyncedAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `videos` (`videoId` TEXT NOT NULL PRIMARY KEY, `title` TEXT NOT NULL, `url` TEXT NOT NULL, `channelId` TEXT NOT NULL, `channelName` TEXT NOT NULL, `channelUrl` TEXT NOT NULL, `channelAvatarUrl` TEXT NOT NULL, `thumbnailUrl` TEXT NOT NULL, `durationSec` INTEGER NOT NULL, `viewCount` INTEGER NOT NULL, `uploadedAtText` TEXT NOT NULL, `uploadedAtEpoch` INTEGER NOT NULL, `isShort` INTEGER NOT NULL, `sourceType` TEXT NOT NULL, `isNotInterested` INTEGER NOT NULL, `cachedAt` INTEGER NOT NULL, `description` TEXT NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `watch_history` (`videoId` TEXT NOT NULL PRIMARY KEY, `positionSec` INTEGER NOT NULL, `durationSec` INTEGER NOT NULL, `watchCount` INTEGER NOT NULL, `watchedAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `watch_later` (`videoId` TEXT NOT NULL PRIMARY KEY, `addedAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `playlists` (`playlistId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `syncId` TEXT NOT NULL DEFAULT '')")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `playlist_items` (`playlistId` INTEGER NOT NULL, `videoId` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`playlistId`, `videoId`))")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_items_playlistId` ON `playlist_items` (`playlistId`)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_items_videoId` ON `playlist_items` (`videoId`)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `downloads` (`videoId` TEXT NOT NULL PRIMARY KEY, `title` TEXT NOT NULL, `channelName` TEXT NOT NULL, `channelId` TEXT NOT NULL, `thumbnailUrl` TEXT NOT NULL, `durationSec` INTEGER NOT NULL, `status` TEXT NOT NULL, `progress` INTEGER NOT NULL, `totalBytes` INTEGER NOT NULL, `downloadedBytes` INTEGER NOT NULL, `filePath` TEXT, `quality` TEXT NOT NULL, `errorMessage` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `search_history` (`query` TEXT NOT NULL PRIMARY KEY, `searchedAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `hidden_channels` (`channelId` TEXT NOT NULL PRIMARY KEY, `channelName` TEXT NOT NULL, `hiddenAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `smart_collections` (`collectionId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `description` TEXT NOT NULL, `keywordsCsv` TEXT NOT NULL, `channelFilter` TEXT NOT NULL, `watchFilter` TEXT NOT NULL, `sourceScope` TEXT NOT NULL, `minDurationMin` INTEGER NOT NULL, `maxDurationMin` INTEGER NOT NULL, `isPinned` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `syncId` TEXT NOT NULL DEFAULT '')")

        rawDb.execSQL("INSERT INTO videos VALUES ('vid_broken', 'Saved Video', 'https://youtube.com/watch?v=vid_broken', 'UC_1', 'Channel 1', '', '', '', 300, 99, '2d', 1234, 0, 'cache', 0, 1234, 'kept desc')")
        rawDb.version = 4
        rawDb.close()

        val migrated = Room.databaseBuilder(context, PureTubeDatabase::class.java, dbName)
            .addMigrations(
                PureTubeDatabase.MIGRATION_1_2,
                PureTubeDatabase.MIGRATION_2_3,
                PureTubeDatabase.MIGRATION_3_4,
                PureTubeDatabase.MIGRATION_4_5,
                PureTubeDatabase.MIGRATION_1_5,
                PureTubeDatabase.MIGRATION_2_5,
                PureTubeDatabase.MIGRATION_3_5
            )
            .allowMainThreadQueries()
            .build()

        try {
            val video = migrated.videoDao().getVideoById("vid_broken")
            assertNotNull(video)
            assertEquals("Saved Video", video?.title)
            assertEquals("kept desc", video?.description)
        } finally {
            migrated.close()
            dbFile.delete()
        }
    }
}
