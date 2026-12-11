package com.example.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "channels")
data class ChannelEntity(
    @PrimaryKey val channelId: String,
    val name: String,
    val url: String,
    val avatarUrl: String,
    val bannerUrl: String = "",
    val subscriberCount: Long = -1L,
    val description: String = "",
    val isSubscribed: Boolean = false,
    val notificationsEnabled: Boolean = false,
    val subscribedAt: Long = 0L,
    val lastSyncedAt: Long = 0L
)

@Entity(
    tableName = "videos",
    indices = [Index("channelId"), Index("uploadedAtEpoch"), Index("sourceType")]
)
data class VideoEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val url: String,
    val channelId: String,
    val channelName: String,
    val channelUrl: String,
    val channelAvatarUrl: String,
    val thumbnailUrl: String,
    val durationSec: Long,
    val viewCount: Long,
    val uploadedAtText: String,
    val uploadedAtEpoch: Long,
    val isShort: Boolean,
    val sourceType: String,
    val isNotInterested: Boolean = false,
    val cachedAt: Long,
    @ColumnInfo(defaultValue = "") val description: String = ""
)

@Entity(tableName = "watch_history")
data class WatchHistoryEntity(
    @PrimaryKey val videoId: String,
    val positionSec: Long,
    val durationSec: Long,
    val watchCount: Int = 1,
    val watchedAt: Long
)

@Entity(tableName = "watch_later")
data class WatchLaterEntity(
    @PrimaryKey val videoId: String,
    val addedAt: Long
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val playlistId: Long = 0L,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "") val syncId: String = ""
)

@Entity(
    tableName = "playlist_items",
    primaryKeys = ["playlistId", "videoId"],
    indices = [Index("playlistId"), Index("videoId")]
)
data class PlaylistItemEntity(
    val playlistId: Long,
    val videoId: String,
    val sortOrder: Int,
    val addedAt: Long
)

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val channelName: String,
    val channelId: String,
    val thumbnailUrl: String,
    val durationSec: Long,
    val status: String,
    val progress: Int,
    val totalBytes: Long,
    val downloadedBytes: Long,
    val filePath: String?,
    val quality: String,
    val errorMessage: String?,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey val query: String,
    val searchedAt: Long
)

@Entity(tableName = "hidden_channels")
data class HiddenChannelEntity(
    @PrimaryKey val channelId: String,
    val channelName: String,
    val hiddenAt: Long
)

@Entity(tableName = "smart_collections")
data class SmartCollectionEntity(
    @PrimaryKey(autoGenerate = true) val collectionId: Long = 0L,
    val title: String,
    val description: String = "",
    val keywordsCsv: String = "",
    val channelFilter: String = "",
    val watchFilter: String = "ANY",
    val sourceScope: String = "ALL_LOCAL",
    val minDurationMin: Int = 0,
    val maxDurationMin: Int = 0,
    val isPinned: Boolean = true,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "") val syncId: String = ""
)
