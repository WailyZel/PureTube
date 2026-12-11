package com.example.data.repository

import com.example.data.local.SettingsDataStore
import com.example.data.local.dao.DownloadDao
import com.example.data.local.dao.HistoryDao
import com.example.data.local.dao.PlaylistDao
import com.example.data.local.dao.VideoDao
import com.example.data.local.dao.WatchLaterDao
import com.example.data.local.entity.PlaylistEntity
import com.example.data.local.entity.PlaylistItemEntity
import com.example.data.local.entity.WatchHistoryEntity
import com.example.data.local.entity.WatchLaterEntity
import com.example.data.remote.CloudSyncManager
import com.example.domain.model.UserPlaylist
import com.example.domain.model.UserPlaylistWithVideos
import com.example.domain.model.VideoItem
import com.example.domain.repository.LibraryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LibraryRepositoryImpl @Inject constructor(
    private val videoDao: VideoDao,
    private val historyDao: HistoryDao,
    private val watchLaterDao: WatchLaterDao,
    private val playlistDao: PlaylistDao,
    private val downloadDao: DownloadDao,
    private val settingsDataStore: SettingsDataStore,
    private val cloudSyncManager: CloudSyncManager
) : LibraryRepository {

    override fun observeWatchLater(): Flow<List<VideoItem>> = combine(
        watchLaterDao.observeWatchLaterVideos(),
        historyDao.observeAllHistory(),
        downloadDao.observeAllDownloads(),
        settingsDataStore.settings
    ) { videos, history, downloads, settings ->
        val historyMap = history.associateBy { it.videoId }
        val dlMap = downloads.filter { it.status == "COMPLETED" }.associateBy { it.videoId }
        val thresholdFraction = settings.watchedThresholdPercent / 100f
        videos.map { entity ->
            val h = historyMap[entity.videoId]
            val d = dlMap[entity.videoId]
            entity.toDomain(
                watchedPositionSec = h?.positionSec ?: 0L,
                isDownloaded = d != null,
                isInWatchLater = true,
                downloadedFilePath = d?.filePath,
                watchedThresholdFraction = thresholdFraction
            )
        }
    }

    override fun observeWatchLaterIds(): Flow<Set<String>> =
        watchLaterDao.observeWatchLaterIds().map { it.toSet() }

    override fun observeHistory(): Flow<List<VideoItem>> = combine(
        historyDao.observeAllHistory(),
        videoDao.observeAllVideos(),
        watchLaterDao.observeWatchLaterIds(),
        downloadDao.observeAllDownloads(),
        settingsDataStore.settings
    ) { historyList, videos, watchLaterIds, downloads, settings ->
        val videoMap = videos.associateBy { it.videoId }
        val wlSet = watchLaterIds.toSet()
        val dlMap = downloads.filter { it.status == "COMPLETED" }.associateBy { it.videoId }
        val thresholdFraction = settings.watchedThresholdPercent / 100f
        historyList.mapNotNull { entry ->
            val entity = videoMap[entry.videoId] ?: return@mapNotNull null
            val d = dlMap[entry.videoId]
            entity.toDomain(
                watchedPositionSec = entry.positionSec,
                isDownloaded = d != null,
                isInWatchLater = entry.videoId in wlSet,
                downloadedFilePath = d?.filePath,
                watchedThresholdFraction = thresholdFraction
            )
        }
    }

    override fun observeRecentlyWatchedIds(limit: Int): Flow<List<String>> =
        historyDao.observeRecentVideoIds(limit)

    override fun observeFrequentChannelIds(limit: Int): Flow<List<String>> =
        historyDao.observeFrequentChannelIds(limit)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    override fun observePlaylists(): Flow<List<UserPlaylist>> =
        playlistDao.observePlaylists().flatMapLatest { playlists ->
            if (playlists.isEmpty()) {
                flowOf(emptyList())
            } else {
                combine(
                    playlists.map { pl ->
                        playlistDao.observePlaylistVideos(pl.playlistId).map { videos ->
                            UserPlaylist(
                                id = pl.playlistId,
                                title = pl.title,
                                videoCount = videos.size,
                                previewThumbnailUrl = videos.firstOrNull()?.thumbnailUrl,
                                updatedAt = pl.updatedAt
                            )
                        }
                    }
                ) { it.toList() }
            }
        }

    override fun observePlaylistWithVideos(playlistId: Long): Flow<UserPlaylistWithVideos?> = combine(
        playlistDao.observePlaylist(playlistId),
        playlistDao.observePlaylistVideos(playlistId),
        historyDao.observeAllHistory(),
        watchLaterDao.observeWatchLaterIds(),
        downloadDao.observeAllDownloads(),
        settingsDataStore.settings
    ) { args ->
        val playlist = args[0] as com.example.data.local.entity.PlaylistEntity? ?: return@combine null
        @Suppress("UNCHECKED_CAST")
        val videos = args[1] as List<com.example.data.local.entity.VideoEntity>
        @Suppress("UNCHECKED_CAST")
        val history = args[2] as List<WatchHistoryEntity>
        @Suppress("UNCHECKED_CAST")
        val wlIds = args[3] as List<String>
        @Suppress("UNCHECKED_CAST")
        val downloads = args[4] as List<com.example.data.local.entity.DownloadEntity>
        val settings = args[5] as com.example.domain.model.AppSettings

        val historyMap = history.associateBy { it.videoId }
        val wlSet = wlIds.toSet()
        val dlMap = downloads.filter { it.status == "COMPLETED" }.associateBy { it.videoId }
        val thresholdFraction = settings.watchedThresholdPercent / 100f

        val mappedVideos = videos.map { entity ->
            val h = historyMap[entity.videoId]
            val d = dlMap[entity.videoId]
            entity.toDomain(
                watchedPositionSec = h?.positionSec ?: 0L,
                isDownloaded = d != null,
                isInWatchLater = entity.videoId in wlSet,
                downloadedFilePath = d?.filePath,
                watchedThresholdFraction = thresholdFraction
            )
        }
        UserPlaylistWithVideos(
            playlist = UserPlaylist(
                id = playlist.playlistId,
                title = playlist.title,
                videoCount = mappedVideos.size,
                previewThumbnailUrl = mappedVideos.firstOrNull()?.thumbnailUrl,
                updatedAt = playlist.updatedAt
            ),
            videos = mappedVideos
        )
    }

    override suspend fun toggleWatchLater(video: VideoItem): Boolean {
        val exists = watchLaterDao.isInWatchLater(video.id)
        return if (exists) {
            watchLaterDao.deleteByVideoId(video.id)
            cloudSyncManager.deleteWatchLater(video.id)
            false
        } else {
            ensureVideoCached(video)
            val now = System.currentTimeMillis()
            watchLaterDao.insert(WatchLaterEntity(video.id, now))
            cloudSyncManager.syncWatchLater(video, now)
            true
        }
    }

    override suspend fun removeFromWatchLater(videoId: String) {
        watchLaterDao.deleteByVideoId(videoId)
        cloudSyncManager.deleteWatchLater(videoId)
    }

    override suspend fun recordWatchProgress(video: VideoItem, positionSec: Long) {
        ensureVideoCached(video)
        val existing = historyDao.getByVideoId(video.id)
        val now = System.currentTimeMillis()
        val isNewSession = existing == null || (now - existing.watchedAt) > 10 * 60 * 1000L
        val nextCount = if (isNewSession) (existing?.watchCount ?: 0) + 1 else (existing?.watchCount ?: 1)
        historyDao.upsertHistory(
            WatchHistoryEntity(
                videoId = video.id,
                positionSec = positionSec,
                durationSec = video.durationSec,
                watchCount = nextCount,
                watchedAt = now
            )
        )
        cloudSyncManager.syncHistory(video, positionSec, nextCount, now)
    }

    override suspend fun markAsWatched(video: VideoItem) {
        ensureVideoCached(video)
        val existing = historyDao.getByVideoId(video.id)
        val fullPos = video.durationSec.coerceAtLeast(1L)
        val count = (existing?.watchCount ?: 0).coerceAtLeast(1)
        val now = System.currentTimeMillis()
        historyDao.upsertHistory(
            WatchHistoryEntity(
                videoId = video.id,
                positionSec = fullPos,
                durationSec = fullPos,
                watchCount = count,
                watchedAt = now
            )
        )
        cloudSyncManager.syncHistory(video, fullPos, count, now)
    }

    override suspend fun markAsUnwatched(videoId: String) {
        historyDao.deleteByVideoId(videoId)
        cloudSyncManager.deleteHistory(videoId)
    }

    override suspend fun clearHistory() {
        historyDao.clearAll()
        cloudSyncManager.clearAllHistory()
    }

    override suspend fun createPlaylist(title: String): Long {
        val now = System.currentTimeMillis()
        val syncId = "pl_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val id = playlistDao.insertPlaylist(
            PlaylistEntity(title = title.trim(), createdAt = now, updatedAt = now, syncId = syncId)
        )
        cloudSyncManager.syncPlaylist(id)
        return id
    }

    override suspend fun renamePlaylist(playlistId: Long, newTitle: String) {
        playlistDao.renamePlaylist(playlistId, newTitle.trim(), System.currentTimeMillis())
        cloudSyncManager.syncPlaylist(playlistId)
    }

    override suspend fun deletePlaylist(playlistId: Long) {
        val syncId = playlistDao.getPlaylistById(playlistId)?.syncId.orEmpty()
        playlistDao.deleteAllItemsInPlaylist(playlistId)
        playlistDao.deletePlaylist(playlistId)
        cloudSyncManager.deletePlaylist(syncId)
    }

    override suspend fun addVideoToPlaylist(playlistId: Long, video: VideoItem) {
        ensureVideoCached(video)
        val nextOrder = playlistDao.getNextSortOrder(playlistId)
        val now = System.currentTimeMillis()
        playlistDao.insertPlaylistItem(
            PlaylistItemEntity(
                playlistId = playlistId,
                videoId = video.id,
                sortOrder = nextOrder,
                addedAt = now
            )
        )
        playlistDao.touchPlaylist(playlistId, now)
        cloudSyncManager.syncPlaylist(playlistId)
    }

    override suspend fun removeVideoFromPlaylist(playlistId: Long, videoId: String) {
        val syncId = playlistDao.getPlaylistById(playlistId)?.syncId.orEmpty()
        playlistDao.removePlaylistItem(playlistId, videoId)
        playlistDao.touchPlaylist(playlistId, System.currentTimeMillis())
        cloudSyncManager.deletePlaylistItem(syncId, videoId)
        cloudSyncManager.syncPlaylist(playlistId)
    }

    override suspend fun reorderPlaylistVideos(playlistId: Long, orderedVideoIds: List<String>) {
        playlistDao.reorderPlaylist(playlistId, orderedVideoIds, System.currentTimeMillis())
        cloudSyncManager.syncPlaylist(playlistId)
    }

    private suspend fun ensureVideoCached(video: VideoItem) {
        if (videoDao.getVideoById(video.id) == null) {
            videoDao.upsertVideo(video.toEntity())
        }
    }
}
