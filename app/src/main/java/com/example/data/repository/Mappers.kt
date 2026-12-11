package com.example.data.repository

import com.example.data.local.entity.ChannelEntity
import com.example.data.local.entity.DownloadEntity
import com.example.data.local.entity.SmartCollectionEntity
import com.example.data.local.entity.VideoEntity
import com.example.domain.model.ChannelItem
import com.example.domain.model.DownloadItem
import com.example.domain.model.DownloadStatus
import com.example.domain.model.SmartCollectionRule
import com.example.domain.model.SmartSourceScope
import com.example.domain.model.SmartWatchFilter
import com.example.domain.model.VideoItem

fun ChannelEntity.toDomain(): ChannelItem = ChannelItem(
    id = channelId,
    name = name,
    url = url,
    avatarUrl = avatarUrl,
    bannerUrl = bannerUrl,
    subscriberCount = subscriberCount,
    description = description,
    isSubscribed = isSubscribed,
    notificationsEnabled = notificationsEnabled,
    subscribedAt = subscribedAt
)

fun ChannelItem.toEntity(
    isSubscribed: Boolean = this.isSubscribed,
    notificationsEnabled: Boolean = this.notificationsEnabled,
    subscribedAt: Long = this.subscribedAt,
    lastSyncedAt: Long = 0L
): ChannelEntity = ChannelEntity(
    channelId = id,
    name = name,
    url = url,
    avatarUrl = avatarUrl,
    bannerUrl = bannerUrl,
    subscriberCount = subscriberCount,
    description = description,
    isSubscribed = isSubscribed,
    notificationsEnabled = notificationsEnabled,
    subscribedAt = subscribedAt,
    lastSyncedAt = lastSyncedAt
)

fun VideoEntity.toDomain(
    watchedPositionSec: Long = 0L,
    isDownloaded: Boolean = false,
    isInWatchLater: Boolean = false,
    downloadedFilePath: String? = null,
    watchedThresholdFraction: Float = 0.85f
): VideoItem = VideoItem(
    id = videoId,
    title = title,
    url = url,
    thumbnailUrl = thumbnailUrl,
    durationSec = durationSec,
    viewCount = viewCount,
    uploadedAtText = uploadedAtText,
    uploadedAtEpoch = uploadedAtEpoch,
    channelId = channelId,
    channelName = channelName,
    channelUrl = channelUrl,
    channelAvatarUrl = channelAvatarUrl,
    isShort = isShort,
    watchedPositionSec = watchedPositionSec,
    isWatched = durationSec > 0L && watchedPositionSec >= (durationSec * watchedThresholdFraction).toLong(),
    isDownloaded = isDownloaded,
    isInWatchLater = isInWatchLater,
    downloadedFilePath = downloadedFilePath,
    sourceType = sourceType,
    description = description
)

fun VideoItem.toEntity(
    sourceType: String = this.sourceType,
    isNotInterested: Boolean = false,
    cachedAt: Long = System.currentTimeMillis(),
    description: String = this.description
): VideoEntity = VideoEntity(
    videoId = id,
    title = title,
    url = url,
    channelId = channelId,
    channelName = channelName,
    channelUrl = channelUrl,
    channelAvatarUrl = channelAvatarUrl,
    thumbnailUrl = thumbnailUrl,
    durationSec = durationSec,
    viewCount = viewCount,
    uploadedAtText = uploadedAtText,
    uploadedAtEpoch = uploadedAtEpoch,
    isShort = isShort,
    sourceType = sourceType,
    isNotInterested = isNotInterested,
    cachedAt = cachedAt,
    description = description
)

fun DownloadEntity.toDomain(): DownloadItem = DownloadItem(
    videoId = videoId,
    title = title,
    channelName = channelName,
    channelId = channelId,
    thumbnailUrl = thumbnailUrl,
    durationSec = durationSec,
    status = runCatching { DownloadStatus.valueOf(status) }.getOrDefault(DownloadStatus.QUEUED),
    progress = progress,
    totalBytes = totalBytes,
    downloadedBytes = downloadedBytes,
    filePath = filePath,
    quality = quality,
    errorMessage = errorMessage,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun SmartCollectionEntity.toDomain(): SmartCollectionRule = SmartCollectionRule(
    id = collectionId,
    title = title,
    description = description,
    keywords = keywordsCsv.split(',').map { it.trim() }.filter { it.isNotBlank() },
    channelFilter = channelFilter,
    watchFilter = runCatching { SmartWatchFilter.valueOf(watchFilter) }.getOrDefault(SmartWatchFilter.ANY),
    sourceScope = runCatching { SmartSourceScope.valueOf(sourceScope) }.getOrDefault(SmartSourceScope.ALL_LOCAL),
    minDurationMin = minDurationMin,
    maxDurationMin = maxDurationMin,
    isPinned = isPinned,
    createdAt = createdAt,
    updatedAt = updatedAt,
    syncId = syncId
)

fun SmartCollectionRule.toEntity(
    now: Long = System.currentTimeMillis()
): SmartCollectionEntity = SmartCollectionEntity(
    collectionId = id,
    title = title.trim(),
    description = description.trim(),
    keywordsCsv = keywords.map { it.trim() }.filter { it.isNotBlank() }.joinToString(", "),
    channelFilter = channelFilter.trim(),
    watchFilter = watchFilter.name,
    sourceScope = sourceScope.name,
    minDurationMin = minDurationMin.coerceAtLeast(0),
    maxDurationMin = maxDurationMin.coerceAtLeast(0),
    isPinned = isPinned,
    createdAt = if (createdAt > 0L) createdAt else now,
    updatedAt = now,
    syncId = syncId
)
