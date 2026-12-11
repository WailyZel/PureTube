package com.example.data.repository

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.PureTubeApp
import com.example.R
import com.example.data.local.dao.ChannelDao
import com.example.data.local.dao.DownloadDao
import com.example.data.local.dao.HistoryDao
import com.example.data.local.dao.VideoDao
import com.example.data.local.dao.WatchLaterDao
import com.example.data.remote.CloudSyncManager
import com.example.domain.gateway.YouTubeExtractorGateway
import com.example.domain.model.ChannelDetails
import com.example.domain.model.ChannelItem
import com.example.domain.model.PageResult
import com.example.domain.model.VideoItem
import com.example.domain.repository.ChannelRepository
import com.example.domain.usecase.FilterShortsUseCase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ChannelRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val channelDao: ChannelDao,
    private val videoDao: VideoDao,
    private val historyDao: HistoryDao,
    private val watchLaterDao: WatchLaterDao,
    private val downloadDao: DownloadDao,
    private val extractorGateway: YouTubeExtractorGateway,
    private val filterShortsUseCase: FilterShortsUseCase,
    private val cloudSyncManager: CloudSyncManager
) : ChannelRepository {

    override fun observeSubscribedChannels(): Flow<List<ChannelItem>> =
        channelDao.observeSubscribedChannels().map { list -> list.map { it.toDomain() } }

    override fun observeSubscriptionFeedVideos(): Flow<List<VideoItem>> = combine(
        videoDao.observeSubscriptionVideos(),
        historyDao.observeAllHistory(),
        watchLaterDao.observeWatchLaterIds(),
        downloadDao.observeAllDownloads()
    ) { videos, history, watchLaterIds, downloads ->
        val historyMap = history.associateBy { it.videoId }
        val wlSet = watchLaterIds.toSet()
        val dlMap = downloads.filter { it.status == "COMPLETED" }.associateBy { it.videoId }

        filterShortsUseCase.filter(
            videos.map { entity ->
                val h = historyMap[entity.videoId]
                val d = dlMap[entity.videoId]
                entity.toDomain(
                    watchedPositionSec = h?.positionSec ?: 0L,
                    isDownloaded = d != null,
                    isInWatchLater = entity.videoId in wlSet,
                    downloadedFilePath = d?.filePath
                )
            }
        )
    }

    override suspend fun isSubscribed(channelId: String): Boolean =
        channelDao.isSubscribed(channelId) ?: false

    override suspend fun getChannelDetails(channelUrlOrId: String): Result<ChannelDetails> {
        val result = extractorGateway.getChannelDetails(channelUrlOrId)
        return result.map { details ->
            val existing = channelDao.getChannelById(details.channel.id)
            val subscribed = existing?.isSubscribed ?: false
            val bell = existing?.notificationsEnabled ?: false
            channelDao.upsertChannel(
                details.channel.toEntity(
                    isSubscribed = subscribed,
                    notificationsEnabled = bell,
                    subscribedAt = existing?.subscribedAt ?: 0L,
                    lastSyncedAt = System.currentTimeMillis()
                )
            )
            val filteredVideos = filterShortsUseCase.filter(details.videos.items)
            if (filteredVideos.isNotEmpty()) {
                videoDao.upsertVideos(
                    filteredVideos.map {
                        it.toEntity(sourceType = if (subscribed) "subscription" else "channel")
                    }
                )
            }
            details.copy(
                channel = details.channel.copy(
                    isSubscribed = subscribed,
                    notificationsEnabled = bell
                ),
                videos = details.videos.copy(items = filteredVideos),
                livestreams = filterShortsUseCase.filter(details.livestreams)
            )
        }
    }

    override suspend fun loadMoreChannelVideos(
        channelUrlOrId: String,
        nextPageToken: String
    ): Result<PageResult<VideoItem>> {
        val result = extractorGateway.getChannelVideosPage(channelUrlOrId, nextPageToken)
        return result.map { page ->
            val filtered = filterShortsUseCase.filter(page.items)
            if (filtered.isNotEmpty()) {
                videoDao.upsertVideos(filtered.map { it.toEntity(sourceType = "channel") })
            }
            page.copy(items = filtered)
        }
    }

    override suspend fun toggleSubscribe(channel: ChannelItem): Boolean {
        val existing = channelDao.getChannelById(channel.id)
        val currentlySubscribed = existing?.isSubscribed ?: false
        val next = !currentlySubscribed
        if (existing == null) {
            channelDao.upsertChannel(
                channel.toEntity(
                    isSubscribed = next,
                    notificationsEnabled = next, // default bell ON for new subscriptions, user can toggle
                    subscribedAt = if (next) System.currentTimeMillis() else 0L
                )
            )
        } else {
            channelDao.setSubscribed(
                channelId = channel.id,
                subscribed = next,
                subscribedAt = if (next) System.currentTimeMillis() else 0L
            )
            if (!next) {
                channelDao.setNotificationsEnabled(channel.id, false)
            }
        }
        if (next) {
            runCatching { getChannelDetails(channel.url.ifBlank { channel.id }) }
            cloudSyncManager.syncSubscription(channel.id)
        } else {
            cloudSyncManager.deleteSubscription(channel.id)
        }
        return next
    }

    override suspend fun toggleNotifications(channelId: String): Boolean {
        val existing = channelDao.getChannelById(channelId) ?: return false
        val next = !existing.notificationsEnabled
        channelDao.setNotificationsEnabled(channelId, next)
        if (existing.isSubscribed) {
            cloudSyncManager.syncSubscription(channelId)
        }
        return next
    }

    override suspend fun subscribeByUrl(url: String): Result<ChannelItem> {
        val resolved = extractorGateway.resolveChannelFromUrl(url)
        return resolved.map { channel ->
            channelDao.upsertChannel(
                channel.toEntity(
                    isSubscribed = true,
                    notificationsEnabled = false,
                    subscribedAt = System.currentTimeMillis()
                )
            )
            cloudSyncManager.syncSubscription(channel.id)
            channel.copy(isSubscribed = true)
        }
    }

    override suspend fun refreshAllSubscriptions(): Result<Int> = runCatching {
        val subs = channelDao.getSubscribedChannels()
        if (subs.isEmpty()) return@runCatching 0
        var totalAdded = 0
        coroutineScope {
            subs.chunked(4).forEach { batch ->
                val results = batch.map { ch ->
                    async {
                        runCatching {
                            val details = extractorGateway.getChannelDetails(ch.url.ifBlank { ch.channelId }).getOrNull()
                            if (details != null) {
                                val filtered = filterShortsUseCase.filter(details.videos.items)
                                val now = System.currentTimeMillis()

                                // Detect brand-new videos for channels with Bell notifications enabled
                                if (ch.notificationsEnabled && ch.lastSyncedAt > 0L && filtered.isNotEmpty()) {
                                    val existingIds = filtered.map { it.id }.distinct().chunked(500)
                                        .flatMap { videoDao.getVideosByIds(it) }
                                        .map { it.videoId }
                                        .toSet()
                                    val newlyPublished = filtered.filter { it.id !in existingIds }
                                    newlyPublished.take(2).forEach { newVideo ->
                                        postNewVideoNotification(details.channel.name, newVideo)
                                    }
                                }

                                channelDao.upsertChannel(
                                    details.channel.toEntity(
                                        isSubscribed = true,
                                        notificationsEnabled = ch.notificationsEnabled,
                                        subscribedAt = ch.subscribedAt,
                                        lastSyncedAt = now
                                    )
                                )
                                videoDao.upsertVideos(
                                    filtered.map { it.toEntity(sourceType = "subscription", cachedAt = now) }
                                )
                                filtered.size
                            } else 0
                        }.getOrDefault(0)
                    }
                }.awaitAll()
                totalAdded += results.sum()
            }
        }
        totalAdded
    }

    private fun postNewVideoNotification(channelName: String, video: VideoItem) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_VIDEO_ID, video.id)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            video.id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, PureTubeApp.CHANNEL_NEW_VIDEOS)
            .setSmallIcon(R.drawable.ic_stat_puretube)
            .setContentTitle(channelName)
            .setContentText(video.title)
            .setStyle(NotificationCompat.BigTextStyle().bigText(video.title))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            manager.notify(video.id.hashCode(), notification)
        }
    }

    override suspend fun getPlaylistVideos(playlistUrl: String): Result<List<VideoItem>> =
        extractorGateway.getPlaylistVideos(playlistUrl).map { list ->
            filterShortsUseCase.filter(list)
        }

    companion object {
        const val EXTRA_OPEN_VIDEO_ID = "open_video_id"
    }
}
