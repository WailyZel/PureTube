package com.example.domain.model

import kotlinx.serialization.Serializable

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED
}

@Serializable
data class DownloadItem(
    val videoId: String,
    val title: String,
    val channelName: String,
    val channelId: String,
    val thumbnailUrl: String,
    val durationSec: Long,
    val status: DownloadStatus,
    val progress: Int,
    val totalBytes: Long,
    val downloadedBytes: Long,
    val filePath: String?,
    val quality: String,
    val errorMessage: String? = null,
    val createdAt: Long,
    val updatedAt: Long
)

@Serializable
data class UserPlaylist(
    val id: Long,
    val title: String,
    val videoCount: Int,
    val previewThumbnailUrl: String?,
    val updatedAt: Long
)

data class UserPlaylistWithVideos(
    val playlist: UserPlaylist,
    val videos: List<VideoItem>
)

@Serializable
data class SponsorSegment(
    val uuid: String,
    val category: String,
    val actionType: String,
    val startSec: Float,
    val endSec: Float
)
