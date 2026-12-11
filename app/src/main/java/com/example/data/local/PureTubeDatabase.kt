package com.example.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.local.dao.ChannelDao
import com.example.data.local.dao.DownloadDao
import com.example.data.local.dao.HiddenChannelDao
import com.example.data.local.dao.HistoryDao
import com.example.data.local.dao.PlaylistDao
import com.example.data.local.dao.SearchHistoryDao
import com.example.data.local.dao.SmartCollectionDao
import com.example.data.local.dao.VideoDao
import com.example.data.local.dao.WatchLaterDao
import com.example.data.local.entity.ChannelEntity
import com.example.data.local.entity.DownloadEntity
import com.example.data.local.entity.HiddenChannelEntity
import com.example.data.local.entity.PlaylistEntity
import com.example.data.local.entity.PlaylistItemEntity
import com.example.data.local.entity.SearchHistoryEntity
import com.example.data.local.entity.SmartCollectionEntity
import com.example.data.local.entity.VideoEntity
import com.example.data.local.entity.WatchHistoryEntity
import com.example.data.local.entity.WatchLaterEntity

@Database(
    entities = [
        ChannelEntity::class,
        VideoEntity::class,
        WatchHistoryEntity::class,
        WatchLaterEntity::class,
        PlaylistEntity::class,
        PlaylistItemEntity::class,
        DownloadEntity::class,
        SearchHistoryEntity::class,
        HiddenChannelEntity::class,
        SmartCollectionEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class PureTubeDatabase : RoomDatabase() {
    abstract fun channelDao(): ChannelDao
    abstract fun videoDao(): VideoDao
    abstract fun historyDao(): HistoryDao
    abstract fun watchLaterDao(): WatchLaterDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun downloadDao(): DownloadDao
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun hiddenChannelDao(): HiddenChannelDao
    abstract fun smartCollectionDao(): SmartCollectionDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val cols = getTableColumns(db, "channels")
                if (cols.isNotEmpty() && "notificationsEnabled" !in cols) {
                    db.execSQL(
                        "ALTER TABLE channels ADD COLUMN notificationsEnabled INTEGER NOT NULL DEFAULT 0"
                    )
                }
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val videoCols = getTableColumns(db, "videos")
                if (videoCols.isNotEmpty() && "description" !in videoCols) {
                    db.execSQL(
                        "ALTER TABLE videos ADD COLUMN description TEXT NOT NULL DEFAULT ''"
                    )
                }
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `smart_collections` (
                        `collectionId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `keywordsCsv` TEXT NOT NULL,
                        `channelFilter` TEXT NOT NULL,
                        `watchFilter` TEXT NOT NULL,
                        `sourceScope` TEXT NOT NULL,
                        `minDurationMin` INTEGER NOT NULL,
                        `maxDurationMin` INTEGER NOT NULL,
                        `isPinned` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `syncId` TEXT NOT NULL DEFAULT ''
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val playlistCols = getTableColumns(db, "playlists")
                if (playlistCols.isNotEmpty() && "syncId" !in playlistCols) {
                    db.execSQL("ALTER TABLE playlists ADD COLUMN syncId TEXT NOT NULL DEFAULT ''")
                }
                val smartCols = getTableColumns(db, "smart_collections")
                if (smartCols.isEmpty()) {
                    reconcileSmartCollections(db)
                } else if ("syncId" !in smartCols) {
                    db.execSQL("ALTER TABLE smart_collections ADD COLUMN syncId TEXT NOT NULL DEFAULT ''")
                }
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                reconcileAllTables(db)
            }
        }

        val MIGRATION_1_5 = object : Migration(1, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                reconcileAllTables(db)
            }
        }

        val MIGRATION_2_5 = object : Migration(2, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                reconcileAllTables(db)
            }
        }

        val MIGRATION_3_5 = object : Migration(3, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                reconcileAllTables(db)
            }
        }

        private data class ColumnDef(
            val name: String,
            val type: String,
            val notNull: Boolean,
            val pk: Int,
            val dfltValue: String?,
            val fallbackSelectExpr: String
        )

        private fun getTableColumns(db: SupportSQLiteDatabase, table: String): Map<String, ColumnInfoRow> {
            val result = linkedMapOf<String, ColumnInfoRow>()
            db.query("PRAGMA table_info(`$table`)").use { cursor ->
                val nameIdx = cursor.getColumnIndex("name")
                val typeIdx = cursor.getColumnIndex("type")
                val notNullIdx = cursor.getColumnIndex("notnull")
                val dfltIdx = cursor.getColumnIndex("dflt_value")
                val pkIdx = cursor.getColumnIndex("pk")
                while (cursor.moveToNext()) {
                    val colName = cursor.getString(nameIdx)
                    result[colName] = ColumnInfoRow(
                        name = colName,
                        type = cursor.getString(typeIdx)?.uppercase().orEmpty(),
                        notNull = cursor.getInt(notNullIdx) == 1,
                        dfltValue = if (cursor.isNull(dfltIdx)) null else cursor.getString(dfltIdx),
                        pk = cursor.getInt(pkIdx)
                    )
                }
            }
            return result
        }

        private fun getTableIndices(db: SupportSQLiteDatabase, table: String): Set<String> {
            val indices = mutableSetOf<String>()
            db.query("PRAGMA index_list(`$table`)").use { cursor ->
                val nameIdx = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    cursor.getString(nameIdx)?.let { indices += it }
                }
            }
            return indices
        }

        private data class ColumnInfoRow(
            val name: String,
            val type: String,
            val notNull: Boolean,
            val dfltValue: String?,
            val pk: Int
        )

        private fun tableMatches(
            existing: Map<String, ColumnInfoRow>,
            expected: List<ColumnDef>
        ): Boolean {
            if (existing.size != expected.size) return false
            return expected.all { exp ->
                val found = existing[exp.name] ?: return@all false
                found.type == exp.type &&
                    found.notNull == exp.notNull &&
                    found.pk == exp.pk &&
                    found.dfltValue == exp.dfltValue
            }
        }

        private fun rebuildTableIfNeeded(
            db: SupportSQLiteDatabase,
            tableName: String,
            expectedColumns: List<ColumnDef>,
            createTableSql: String,
            expectedIndices: Map<String, String> = emptyMap(),
            dropOldIndicesSql: List<String> = emptyList()
        ) {
            val existing = getTableColumns(db, tableName)
            if (existing.isEmpty()) {
                db.execSQL(createTableSql)
                expectedIndices.values.forEach { db.execSQL(it) }
                return
            }

            if (tableMatches(existing, expectedColumns)) {
                val existingIndices = getTableIndices(db, tableName)
                expectedIndices.forEach { (idxName, idxSql) ->
                    if (idxName !in existingIndices) {
                        db.execSQL(idxSql)
                    }
                }
                return
            }

            val legacyName = "${tableName}_legacy_mig"
            db.execSQL("DROP TABLE IF EXISTS `$legacyName`")
            dropOldIndicesSql.forEach { db.execSQL(it) }
            expectedIndices.keys.forEach { idxName ->
                db.execSQL("DROP INDEX IF EXISTS `$idxName`")
            }
            db.execSQL("ALTER TABLE `$tableName` RENAME TO `$legacyName`")
            db.execSQL(createTableSql)

            val canPreserveRows = expectedColumns.filter { it.pk > 0 }.all { it.name in existing }
            if (canPreserveRows) {
                val targetColsSql = expectedColumns.joinToString(", ") { "`${it.name}`" }
                val selectExprsSql = expectedColumns.joinToString(", ") { col ->
                    if (col.name in existing) {
                        if (col.notNull) {
                            "COALESCE(`${col.name}`, ${col.fallbackSelectExpr})"
                        } else {
                            "`${col.name}`"
                        }
                    } else {
                        col.fallbackSelectExpr
                    }
                }
                db.execSQL(
                    "INSERT OR IGNORE INTO `$tableName` ($targetColsSql) SELECT $selectExprsSql FROM `$legacyName`"
                )
            }

            db.execSQL("DROP TABLE IF EXISTS `$legacyName`")
            expectedIndices.values.forEach { db.execSQL(it) }
        }

        fun reconcileAllTables(db: SupportSQLiteDatabase) {
            reconcileChannels(db)
            reconcileVideos(db)
            reconcileWatchHistory(db)
            reconcileWatchLater(db)
            reconcilePlaylists(db)
            reconcilePlaylistItems(db)
            reconcileDownloads(db)
            reconcileSearchHistory(db)
            reconcileHiddenChannels(db)
            reconcileSmartCollections(db)
        }

        private fun reconcileChannels(db: SupportSQLiteDatabase) {
            rebuildTableIfNeeded(
                db = db,
                tableName = "channels",
                expectedColumns = listOf(
                    ColumnDef("channelId", "TEXT", true, 1, null, "''"),
                    ColumnDef("name", "TEXT", true, 0, null, "''"),
                    ColumnDef("url", "TEXT", true, 0, null, "''"),
                    ColumnDef("avatarUrl", "TEXT", true, 0, null, "''"),
                    ColumnDef("bannerUrl", "TEXT", true, 0, null, "''"),
                    ColumnDef("subscriberCount", "INTEGER", true, 0, null, "-1"),
                    ColumnDef("description", "TEXT", true, 0, null, "''"),
                    ColumnDef("isSubscribed", "INTEGER", true, 0, null, "0"),
                    ColumnDef("notificationsEnabled", "INTEGER", true, 0, null, "0"),
                    ColumnDef("subscribedAt", "INTEGER", true, 0, null, "0"),
                    ColumnDef("lastSyncedAt", "INTEGER", true, 0, null, "0")
                ),
                createTableSql = "CREATE TABLE IF NOT EXISTS `channels` (`channelId` TEXT NOT NULL, `name` TEXT NOT NULL, `url` TEXT NOT NULL, `avatarUrl` TEXT NOT NULL, `bannerUrl` TEXT NOT NULL, `subscriberCount` INTEGER NOT NULL, `description` TEXT NOT NULL, `isSubscribed` INTEGER NOT NULL, `notificationsEnabled` INTEGER NOT NULL, `subscribedAt` INTEGER NOT NULL, `lastSyncedAt` INTEGER NOT NULL, PRIMARY KEY(`channelId`))"
            )
        }

        private fun reconcileVideos(db: SupportSQLiteDatabase) {
            rebuildTableIfNeeded(
                db = db,
                tableName = "videos",
                expectedColumns = listOf(
                    ColumnDef("videoId", "TEXT", true, 1, null, "''"),
                    ColumnDef("title", "TEXT", true, 0, null, "''"),
                    ColumnDef("url", "TEXT", true, 0, null, "''"),
                    ColumnDef("channelId", "TEXT", true, 0, null, "''"),
                    ColumnDef("channelName", "TEXT", true, 0, null, "''"),
                    ColumnDef("channelUrl", "TEXT", true, 0, null, "''"),
                    ColumnDef("channelAvatarUrl", "TEXT", true, 0, null, "''"),
                    ColumnDef("thumbnailUrl", "TEXT", true, 0, null, "''"),
                    ColumnDef("durationSec", "INTEGER", true, 0, null, "0"),
                    ColumnDef("viewCount", "INTEGER", true, 0, null, "-1"),
                    ColumnDef("uploadedAtText", "TEXT", true, 0, null, "''"),
                    ColumnDef("uploadedAtEpoch", "INTEGER", true, 0, null, "0"),
                    ColumnDef("isShort", "INTEGER", true, 0, null, "0"),
                    ColumnDef("sourceType", "TEXT", true, 0, null, "'cache'"),
                    ColumnDef("isNotInterested", "INTEGER", true, 0, null, "0"),
                    ColumnDef("cachedAt", "INTEGER", true, 0, null, "0"),
                    ColumnDef("description", "TEXT", true, 0, "''", "''")
                ),
                createTableSql = "CREATE TABLE IF NOT EXISTS `videos` (`videoId` TEXT NOT NULL, `title` TEXT NOT NULL, `url` TEXT NOT NULL, `channelId` TEXT NOT NULL, `channelName` TEXT NOT NULL, `channelUrl` TEXT NOT NULL, `channelAvatarUrl` TEXT NOT NULL, `thumbnailUrl` TEXT NOT NULL, `durationSec` INTEGER NOT NULL, `viewCount` INTEGER NOT NULL, `uploadedAtText` TEXT NOT NULL, `uploadedAtEpoch` INTEGER NOT NULL, `isShort` INTEGER NOT NULL, `sourceType` TEXT NOT NULL, `isNotInterested` INTEGER NOT NULL, `cachedAt` INTEGER NOT NULL, `description` TEXT NOT NULL DEFAULT '', PRIMARY KEY(`videoId`))",
                expectedIndices = mapOf(
                    "index_videos_channelId" to "CREATE INDEX IF NOT EXISTS `index_videos_channelId` ON `videos` (`channelId`)",
                    "index_videos_uploadedAtEpoch" to "CREATE INDEX IF NOT EXISTS `index_videos_uploadedAtEpoch` ON `videos` (`uploadedAtEpoch`)",
                    "index_videos_sourceType" to "CREATE INDEX IF NOT EXISTS `index_videos_sourceType` ON `videos` (`sourceType`)"
                )
            )
        }

        private fun reconcileWatchHistory(db: SupportSQLiteDatabase) {
            rebuildTableIfNeeded(
                db = db,
                tableName = "watch_history",
                expectedColumns = listOf(
                    ColumnDef("videoId", "TEXT", true, 1, null, "''"),
                    ColumnDef("positionSec", "INTEGER", true, 0, null, "0"),
                    ColumnDef("durationSec", "INTEGER", true, 0, null, "0"),
                    ColumnDef("watchCount", "INTEGER", true, 0, null, "1"),
                    ColumnDef("watchedAt", "INTEGER", true, 0, null, "0")
                ),
                createTableSql = "CREATE TABLE IF NOT EXISTS `watch_history` (`videoId` TEXT NOT NULL, `positionSec` INTEGER NOT NULL, `durationSec` INTEGER NOT NULL, `watchCount` INTEGER NOT NULL, `watchedAt` INTEGER NOT NULL, PRIMARY KEY(`videoId`))"
            )
        }

        private fun reconcileWatchLater(db: SupportSQLiteDatabase) {
            rebuildTableIfNeeded(
                db = db,
                tableName = "watch_later",
                expectedColumns = listOf(
                    ColumnDef("videoId", "TEXT", true, 1, null, "''"),
                    ColumnDef("addedAt", "INTEGER", true, 0, null, "0")
                ),
                createTableSql = "CREATE TABLE IF NOT EXISTS `watch_later` (`videoId` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`videoId`))"
            )
        }

        private fun reconcilePlaylists(db: SupportSQLiteDatabase) {
            rebuildTableIfNeeded(
                db = db,
                tableName = "playlists",
                expectedColumns = listOf(
                    ColumnDef("playlistId", "INTEGER", true, 1, null, "0"),
                    ColumnDef("title", "TEXT", true, 0, null, "''"),
                    ColumnDef("createdAt", "INTEGER", true, 0, null, "0"),
                    ColumnDef("updatedAt", "INTEGER", true, 0, null, "0"),
                    ColumnDef("syncId", "TEXT", true, 0, "''", "''")
                ),
                createTableSql = "CREATE TABLE IF NOT EXISTS `playlists` (`playlistId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `syncId` TEXT NOT NULL DEFAULT '')"
            )
        }

        private fun reconcilePlaylistItems(db: SupportSQLiteDatabase) {
            rebuildTableIfNeeded(
                db = db,
                tableName = "playlist_items",
                expectedColumns = listOf(
                    ColumnDef("playlistId", "INTEGER", true, 1, null, "0"),
                    ColumnDef("videoId", "TEXT", true, 2, null, "''"),
                    ColumnDef("sortOrder", "INTEGER", true, 0, null, "0"),
                    ColumnDef("addedAt", "INTEGER", true, 0, null, "0")
                ),
                createTableSql = "CREATE TABLE IF NOT EXISTS `playlist_items` (`playlistId` INTEGER NOT NULL, `videoId` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`playlistId`, `videoId`))",
                expectedIndices = mapOf(
                    "index_playlist_items_playlistId" to "CREATE INDEX IF NOT EXISTS `index_playlist_items_playlistId` ON `playlist_items` (`playlistId`)",
                    "index_playlist_items_videoId" to "CREATE INDEX IF NOT EXISTS `index_playlist_items_videoId` ON `playlist_items` (`videoId`)"
                )
            )
        }

        private fun reconcileDownloads(db: SupportSQLiteDatabase) {
            rebuildTableIfNeeded(
                db = db,
                tableName = "downloads",
                expectedColumns = listOf(
                    ColumnDef("videoId", "TEXT", true, 1, null, "''"),
                    ColumnDef("title", "TEXT", true, 0, null, "''"),
                    ColumnDef("channelName", "TEXT", true, 0, null, "''"),
                    ColumnDef("channelId", "TEXT", true, 0, null, "''"),
                    ColumnDef("thumbnailUrl", "TEXT", true, 0, null, "''"),
                    ColumnDef("durationSec", "INTEGER", true, 0, null, "0"),
                    ColumnDef("status", "TEXT", true, 0, null, "'FAILED'"),
                    ColumnDef("progress", "INTEGER", true, 0, null, "0"),
                    ColumnDef("totalBytes", "INTEGER", true, 0, null, "0"),
                    ColumnDef("downloadedBytes", "INTEGER", true, 0, null, "0"),
                    ColumnDef("filePath", "TEXT", false, 0, null, "NULL"),
                    ColumnDef("quality", "TEXT", true, 0, null, "'720p'"),
                    ColumnDef("errorMessage", "TEXT", false, 0, null, "NULL"),
                    ColumnDef("createdAt", "INTEGER", true, 0, null, "0"),
                    ColumnDef("updatedAt", "INTEGER", true, 0, null, "0")
                ),
                createTableSql = "CREATE TABLE IF NOT EXISTS `downloads` (`videoId` TEXT NOT NULL, `title` TEXT NOT NULL, `channelName` TEXT NOT NULL, `channelId` TEXT NOT NULL, `thumbnailUrl` TEXT NOT NULL, `durationSec` INTEGER NOT NULL, `status` TEXT NOT NULL, `progress` INTEGER NOT NULL, `totalBytes` INTEGER NOT NULL, `downloadedBytes` INTEGER NOT NULL, `filePath` TEXT, `quality` TEXT NOT NULL, `errorMessage` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`videoId`))"
            )
        }

        private fun reconcileSearchHistory(db: SupportSQLiteDatabase) {
            rebuildTableIfNeeded(
                db = db,
                tableName = "search_history",
                expectedColumns = listOf(
                    ColumnDef("query", "TEXT", true, 1, null, "''"),
                    ColumnDef("searchedAt", "INTEGER", true, 0, null, "0")
                ),
                createTableSql = "CREATE TABLE IF NOT EXISTS `search_history` (`query` TEXT NOT NULL, `searchedAt` INTEGER NOT NULL, PRIMARY KEY(`query`))"
            )
        }

        private fun reconcileHiddenChannels(db: SupportSQLiteDatabase) {
            rebuildTableIfNeeded(
                db = db,
                tableName = "hidden_channels",
                expectedColumns = listOf(
                    ColumnDef("channelId", "TEXT", true, 1, null, "''"),
                    ColumnDef("channelName", "TEXT", true, 0, null, "''"),
                    ColumnDef("hiddenAt", "INTEGER", true, 0, null, "0")
                ),
                createTableSql = "CREATE TABLE IF NOT EXISTS `hidden_channels` (`channelId` TEXT NOT NULL, `channelName` TEXT NOT NULL, `hiddenAt` INTEGER NOT NULL, PRIMARY KEY(`channelId`))"
            )
        }

        private fun reconcileSmartCollections(db: SupportSQLiteDatabase) {
            rebuildTableIfNeeded(
                db = db,
                tableName = "smart_collections",
                expectedColumns = listOf(
                    ColumnDef("collectionId", "INTEGER", true, 1, null, "0"),
                    ColumnDef("title", "TEXT", true, 0, null, "''"),
                    ColumnDef("description", "TEXT", true, 0, null, "''"),
                    ColumnDef("keywordsCsv", "TEXT", true, 0, null, "''"),
                    ColumnDef("channelFilter", "TEXT", true, 0, null, "''"),
                    ColumnDef("watchFilter", "TEXT", true, 0, null, "'ANY'"),
                    ColumnDef("sourceScope", "TEXT", true, 0, null, "'ALL_LOCAL'"),
                    ColumnDef("minDurationMin", "INTEGER", true, 0, null, "0"),
                    ColumnDef("maxDurationMin", "INTEGER", true, 0, null, "0"),
                    ColumnDef("isPinned", "INTEGER", true, 0, null, "1"),
                    ColumnDef("createdAt", "INTEGER", true, 0, null, "0"),
                    ColumnDef("updatedAt", "INTEGER", true, 0, null, "0"),
                    ColumnDef("syncId", "TEXT", true, 0, "''", "''")
                ),
                createTableSql = "CREATE TABLE IF NOT EXISTS `smart_collections` (`collectionId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `description` TEXT NOT NULL, `keywordsCsv` TEXT NOT NULL, `channelFilter` TEXT NOT NULL, `watchFilter` TEXT NOT NULL, `sourceScope` TEXT NOT NULL, `minDurationMin` INTEGER NOT NULL, `maxDurationMin` INTEGER NOT NULL, `isPinned` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `syncId` TEXT NOT NULL DEFAULT '')"
            )
        }
    }
}
