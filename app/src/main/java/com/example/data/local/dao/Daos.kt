package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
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
import kotlinx.coroutines.flow.Flow

@Dao
interface ChannelDao {
    @Query("SELECT * FROM channels WHERE isSubscribed = 1 ORDER BY subscribedAt DESC")
    fun observeSubscribedChannels(): Flow<List<ChannelEntity>>

    @Query("SELECT * FROM channels WHERE isSubscribed = 1")
    suspend fun getSubscribedChannels(): List<ChannelEntity>

    @Query("SELECT * FROM channels WHERE channelId = :channelId LIMIT 1")
    suspend fun getChannelById(channelId: String): ChannelEntity?

    @Query("SELECT isSubscribed FROM channels WHERE channelId = :channelId")
    suspend fun isSubscribed(channelId: String): Boolean?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChannel(channel: ChannelEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChannels(channels: List<ChannelEntity>)

    @Query("UPDATE channels SET isSubscribed = :subscribed, subscribedAt = :subscribedAt WHERE channelId = :channelId")
    suspend fun setSubscribed(channelId: String, subscribed: Boolean, subscribedAt: Long)

    @Query("UPDATE channels SET notificationsEnabled = :enabled WHERE channelId = :channelId")
    suspend fun setNotificationsEnabled(channelId: String, enabled: Boolean)

    @Query("UPDATE channels SET lastSyncedAt = :timestamp WHERE channelId = :channelId")
    suspend fun updateLastSynced(channelId: String, timestamp: Long)
}

@Dao
interface VideoDao {
    @Query("SELECT * FROM videos ORDER BY uploadedAtEpoch DESC, cachedAt DESC")
    fun observeAllVideos(): Flow<List<VideoEntity>>

    @Query(
        """
        SELECT v.* FROM videos v
        INNER JOIN channels c ON v.channelId = c.channelId
        WHERE c.isSubscribed = 1 AND v.isShort = 0
        ORDER BY v.uploadedAtEpoch DESC, v.cachedAt DESC
        """
    )
    fun observeSubscriptionVideos(): Flow<List<VideoEntity>>

    @Query("SELECT * FROM videos WHERE videoId = :videoId LIMIT 1")
    suspend fun getVideoById(videoId: String): VideoEntity?

    @Query("SELECT * FROM videos WHERE videoId IN (:videoIds)")
    suspend fun getVideosByIds(videoIds: List<String>): List<VideoEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVideos(videos: List<VideoEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVideo(video: VideoEntity)

    @Query("UPDATE videos SET isNotInterested = 1 WHERE videoId = :videoId")
    suspend fun markNotInterested(videoId: String)

    @Query("SELECT videoId FROM videos WHERE isNotInterested = 1")
    fun observeNotInterestedIds(): Flow<List<String>>

    @Query(
        """
        DELETE FROM videos
        WHERE videoId NOT IN (SELECT videoId FROM watch_later)
        AND videoId NOT IN (SELECT videoId FROM watch_history)
        AND videoId NOT IN (SELECT videoId FROM playlist_items)
        AND videoId NOT IN (SELECT videoId FROM downloads)
        """
    )
    suspend fun clearNonPinnedCache()
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM watch_history ORDER BY watchedAt DESC")
    fun observeAllHistory(): Flow<List<WatchHistoryEntity>>

    @Query("SELECT * FROM watch_history ORDER BY watchedAt DESC")
    suspend fun getHistorySnapshot(): List<WatchHistoryEntity>

    @Query("SELECT videoId FROM watch_history ORDER BY watchedAt DESC LIMIT :limit")
    fun observeRecentVideoIds(limit: Int): Flow<List<String>>

    @Query(
        """
        SELECT v.channelId FROM watch_history wh
        INNER JOIN videos v ON wh.videoId = v.videoId
        GROUP BY v.channelId
        ORDER BY SUM(wh.watchCount) DESC, MAX(wh.watchedAt) DESC
        LIMIT :limit
        """
    )
    fun observeFrequentChannelIds(limit: Int): Flow<List<String>>

    @Query("SELECT * FROM watch_history WHERE videoId = :videoId LIMIT 1")
    suspend fun getByVideoId(videoId: String): WatchHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHistory(entry: WatchHistoryEntity)

    @Query("DELETE FROM watch_history WHERE videoId = :videoId")
    suspend fun deleteByVideoId(videoId: String)

    @Query("DELETE FROM watch_history")
    suspend fun clearAll()
}

@Dao
interface WatchLaterDao {
    @Query(
        """
        SELECT v.* FROM videos v
        INNER JOIN watch_later wl ON v.videoId = wl.videoId
        ORDER BY wl.addedAt DESC
        """
    )
    fun observeWatchLaterVideos(): Flow<List<VideoEntity>>

    @Query("SELECT videoId FROM watch_later ORDER BY addedAt DESC")
    fun observeWatchLaterIds(): Flow<List<String>>

    @Query("SELECT * FROM watch_later ORDER BY addedAt DESC")
    suspend fun getWatchLaterSnapshot(): List<WatchLaterEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM watch_later WHERE videoId = :videoId)")
    suspend fun isInWatchLater(videoId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: WatchLaterEntity)

    @Query("DELETE FROM watch_later WHERE videoId = :videoId")
    suspend fun deleteByVideoId(videoId: String)
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY updatedAt DESC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists ORDER BY updatedAt DESC")
    suspend fun getPlaylistsSnapshot(): List<PlaylistEntity>

    @Query("SELECT * FROM playlists WHERE playlistId = :playlistId LIMIT 1")
    fun observePlaylist(playlistId: Long): Flow<PlaylistEntity?>

    @Query("SELECT * FROM playlists WHERE playlistId = :playlistId LIMIT 1")
    suspend fun getPlaylistById(playlistId: Long): PlaylistEntity?

    @Query("SELECT * FROM playlists WHERE syncId = :syncId LIMIT 1")
    suspend fun getPlaylistBySyncId(syncId: String): PlaylistEntity?

    @Query(
        """
        SELECT v.* FROM videos v
        INNER JOIN playlist_items pi ON v.videoId = pi.videoId
        WHERE pi.playlistId = :playlistId
        ORDER BY pi.sortOrder ASC, pi.addedAt ASC
        """
    )
    fun observePlaylistVideos(playlistId: Long): Flow<List<VideoEntity>>

    @Query("SELECT * FROM playlist_items WHERE playlistId = :playlistId ORDER BY sortOrder ASC")
    suspend fun getPlaylistItems(playlistId: Long): List<PlaylistItemEntity>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM playlist_items WHERE playlistId = :playlistId")
    suspend fun getNextSortOrder(playlistId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET title = :title, updatedAt = :updatedAt WHERE playlistId = :playlistId")
    suspend fun renamePlaylist(playlistId: Long, title: String, updatedAt: Long)

    @Query("UPDATE playlists SET syncId = :syncId WHERE playlistId = :playlistId")
    suspend fun updateSyncId(playlistId: Long, syncId: String)

    @Query("UPDATE playlists SET updatedAt = :updatedAt WHERE playlistId = :playlistId")
    suspend fun touchPlaylist(playlistId: Long, updatedAt: Long)

    @Query("DELETE FROM playlists WHERE playlistId = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Query("DELETE FROM playlist_items WHERE playlistId = :playlistId")
    suspend fun deleteAllItemsInPlaylist(playlistId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistItem(item: PlaylistItemEntity)

    @Query("DELETE FROM playlist_items WHERE playlistId = :playlistId AND videoId = :videoId")
    suspend fun removePlaylistItem(playlistId: Long, videoId: String)

    @Query("UPDATE playlist_items SET sortOrder = :sortOrder WHERE playlistId = :playlistId AND videoId = :videoId")
    suspend fun updateSortOrder(playlistId: Long, videoId: String, sortOrder: Int)

    @Transaction
    suspend fun reorderPlaylist(playlistId: Long, orderedVideoIds: List<String>, updatedAt: Long) {
        orderedVideoIds.forEachIndexed { index, videoId ->
            updateSortOrder(playlistId, videoId, index)
        }
        touchPlaylist(playlistId, updatedAt)
    }
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAllDownloads(): Flow<List<DownloadEntity>>

    @Query("SELECT videoId FROM downloads WHERE status = 'COMPLETED'")
    fun observeCompletedVideoIds(): Flow<List<String>>

    @Query("SELECT * FROM downloads WHERE videoId = :videoId LIMIT 1")
    suspend fun getDownload(videoId: String): DownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDownload(download: DownloadEntity)

    @Query(
        """
        UPDATE downloads
        SET status = :status, progress = :progress, downloadedBytes = :downloadedBytes,
            totalBytes = :totalBytes, updatedAt = :updatedAt, errorMessage = :errorMessage
        WHERE videoId = :videoId
        """
    )
    suspend fun updateProgress(
        videoId: String,
        status: String,
        progress: Int,
        downloadedBytes: Long,
        totalBytes: Long,
        updatedAt: Long,
        errorMessage: String? = null
    )

    @Query(
        """
        UPDATE downloads
        SET status = 'COMPLETED', progress = 100, filePath = :filePath,
            downloadedBytes = :fileSize, totalBytes = :fileSize, updatedAt = :updatedAt, errorMessage = NULL
        WHERE videoId = :videoId
        """
    )
    suspend fun markCompleted(videoId: String, filePath: String, fileSize: Long, updatedAt: Long)

    @Query("DELETE FROM downloads WHERE videoId = :videoId")
    suspend fun deleteDownload(videoId: String)
}

@Dao
interface SearchHistoryDao {
    @Query("SELECT `query` FROM search_history ORDER BY searchedAt DESC LIMIT 30")
    fun observeQueries(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: SearchHistoryEntity)

    @Query("DELETE FROM search_history WHERE `query` = :query")
    suspend fun delete(query: String)

    @Query("DELETE FROM search_history")
    suspend fun clearAll()
}

@Dao
interface HiddenChannelDao {
    @Query("SELECT channelId FROM hidden_channels")
    fun observeHiddenChannelIds(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: HiddenChannelEntity)

    @Query("DELETE FROM hidden_channels WHERE channelId = :channelId")
    suspend fun delete(channelId: String)
}

@Dao
interface SmartCollectionDao {
    @Query("SELECT * FROM smart_collections ORDER BY updatedAt DESC")
    fun observeCollections(): Flow<List<SmartCollectionEntity>>

    @Query("SELECT * FROM smart_collections ORDER BY updatedAt DESC")
    suspend fun getCollectionsSnapshot(): List<SmartCollectionEntity>

    @Query("SELECT * FROM smart_collections WHERE collectionId = :collectionId LIMIT 1")
    fun observeCollection(collectionId: Long): Flow<SmartCollectionEntity?>

    @Query("SELECT * FROM smart_collections WHERE collectionId = :collectionId LIMIT 1")
    suspend fun getCollectionById(collectionId: Long): SmartCollectionEntity?

    @Query("SELECT * FROM smart_collections WHERE syncId = :syncId LIMIT 1")
    suspend fun getCollectionBySyncId(syncId: String): SmartCollectionEntity?

    @Query("SELECT COUNT(*) FROM smart_collections")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SmartCollectionEntity): Long

    @Query("UPDATE smart_collections SET syncId = :syncId WHERE collectionId = :collectionId")
    suspend fun updateSyncId(collectionId: Long, syncId: String)

    @Query("DELETE FROM smart_collections WHERE collectionId = :collectionId")
    suspend fun delete(collectionId: Long)
}
