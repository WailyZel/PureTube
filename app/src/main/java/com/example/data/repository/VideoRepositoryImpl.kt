package com.example.data.repository

import androidx.core.text.HtmlCompat
import com.example.data.local.SettingsDataStore
import com.example.data.local.dao.DownloadDao
import com.example.data.local.dao.HiddenChannelDao
import com.example.data.local.dao.HistoryDao
import com.example.data.local.dao.VideoDao
import com.example.data.local.dao.WatchLaterDao
import com.example.data.local.entity.HiddenChannelEntity
import com.example.domain.gateway.YouTubeExtractorGateway
import com.example.domain.model.VideoDetails
import com.example.domain.model.VideoItem
import com.example.domain.repository.VideoRepository
import com.example.domain.usecase.FilterShortsUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class VideoRepositoryImpl @Inject constructor(
    private val videoDao: VideoDao,
    private val historyDao: HistoryDao,
    private val watchLaterDao: WatchLaterDao,
    private val downloadDao: DownloadDao,
    private val hiddenChannelDao: HiddenChannelDao,
    private val settingsDataStore: SettingsDataStore,
    private val extractorGateway: YouTubeExtractorGateway,
    private val filterShortsUseCase: FilterShortsUseCase
) : VideoRepository {

    override fun observeCachedVideos(): Flow<List<VideoItem>> = combine(
        videoDao.observeAllVideos(),
        historyDao.observeAllHistory(),
        watchLaterDao.observeWatchLaterIds(),
        downloadDao.observeAllDownloads(),
        settingsDataStore.settings
    ) { videos, history, watchLaterIds, downloads, settings ->
        val historyMap = history.associateBy { it.videoId }
        val wlSet = watchLaterIds.toSet()
        val downloadMap = downloads.filter { it.status == "COMPLETED" }.associateBy { it.videoId }
        val thresholdFraction = settings.watchedThresholdPercent / 100f

        videos.map { entity ->
            val h = historyMap[entity.videoId]
            val d = downloadMap[entity.videoId]
            entity.toDomain(
                watchedPositionSec = h?.positionSec ?: 0L,
                isDownloaded = d != null,
                isInWatchLater = entity.videoId in wlSet,
                downloadedFilePath = d?.filePath,
                watchedThresholdFraction = thresholdFraction
            )
        }
    }

    override fun observeHiddenChannelIds(): Flow<Set<String>> =
        hiddenChannelDao.observeHiddenChannelIds().map { it.toSet() }

    override fun observeNotInterestedIds(): Flow<Set<String>> =
        videoDao.observeNotInterestedIds().map { it.toSet() }

    override suspend fun getVideoDetails(videoId: String): Result<VideoDetails> {
        val result = extractorGateway.getVideoDetails(videoId)
        result.onSuccess { details ->
            val existing = videoDao.getVideoById(details.video.id)
            val plainDescription = HtmlCompat.fromHtml(
                details.description,
                HtmlCompat.FROM_HTML_MODE_COMPACT
            ).toString().trim()
            videoDao.upsertVideo(
                details.video.toEntity(
                    sourceType = existing?.sourceType ?: "detail",
                    isNotInterested = existing?.isNotInterested ?: false,
                    description = plainDescription.ifBlank { existing?.description.orEmpty() }
                )
            )
            val filteredRelated = filterShortsUseCase.filter(details.relatedVideos)
            if (filteredRelated.isNotEmpty()) {
                cacheVideos(filteredRelated, sourceType = "related")
            }
        }
        return result.map { details ->
            details.copy(relatedVideos = filterShortsUseCase.filter(details.relatedVideos))
        }
    }

    override suspend fun getCachedVideo(videoId: String): VideoItem? {
        val entity = videoDao.getVideoById(videoId) ?: return null
        val h = historyDao.getByVideoId(videoId)
        val d = downloadDao.getDownload(videoId)
        val wl = watchLaterDao.isInWatchLater(videoId)
        val thresholdFraction = settingsDataStore.settings.first().watchedThresholdPercent / 100f
        return entity.toDomain(
            watchedPositionSec = h?.positionSec ?: 0L,
            isDownloaded = d?.status == "COMPLETED",
            isInWatchLater = wl,
            downloadedFilePath = d?.filePath,
            watchedThresholdFraction = thresholdFraction
        )
    }

    override suspend fun cacheVideos(videos: List<VideoItem>, sourceType: String) {
        if (videos.isEmpty()) return
        val existingMap = videos.map { it.id }.distinct().chunked(500)
            .flatMap { videoDao.getVideosByIds(it) }
            .associateBy { it.videoId }
        val now = System.currentTimeMillis()
        val entities = videos.map { video ->
            val old = existingMap[video.id]
            video.toEntity(
                sourceType = if (old?.sourceType == "subscription") "subscription" else sourceType,
                isNotInterested = old?.isNotInterested ?: false,
                cachedAt = now,
                description = video.description.ifBlank { old?.description.orEmpty() }
            )
        }
        videoDao.upsertVideos(entities)
    }

    override suspend fun markNotInterested(videoId: String) {
        videoDao.markNotInterested(videoId)
    }

    override suspend fun hideChannel(channelId: String, channelName: String) {
        hiddenChannelDao.insert(
            HiddenChannelEntity(
                channelId = channelId,
                channelName = channelName,
                hiddenAt = System.currentTimeMillis()
            )
        )
    }

    override suspend fun unhideChannel(channelId: String) {
        hiddenChannelDao.delete(channelId)
    }

    override suspend fun fetchRelatedForVideos(videoIds: List<String>): List<VideoItem> {
        val collected = mutableListOf<VideoItem>()
        for (id in videoIds.take(3)) {
            val details = extractorGateway.getVideoDetails(id).getOrNull() ?: continue
            val valid = filterShortsUseCase.filter(details.relatedVideos)
            collected.addAll(valid)
        }
        val unique = collected.distinctBy { it.id }
        if (unique.isNotEmpty()) {
            cacheVideos(unique, sourceType = "related")
        }
        return unique
    }

    override suspend fun clearMetadataCache() {
        videoDao.clearNonPinnedCache()
    }
}
