package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class ChannelItem(
    val id: String,
    val name: String,
    val url: String,
    val avatarUrl: String,
    val bannerUrl: String = "",
    val subscriberCount: Long = -1L,
    val description: String = "",
    val isSubscribed: Boolean = false,
    val notificationsEnabled: Boolean = false,
    val subscribedAt: Long = 0L
)

data class ChannelDetails(
    val channel: ChannelItem,
    val videos: PageResult<VideoItem>,
    val playlists: List<RemotePlaylistItem>,
    val courses: List<RemotePlaylistItem> = emptyList(),
    val podcasts: List<RemotePlaylistItem> = emptyList(),
    val livestreams: List<VideoItem> = emptyList()
)

@Serializable
data class RemotePlaylistItem(
    val id: String,
    val title: String,
    val url: String,
    val thumbnailUrl: String,
    val uploaderName: String,
    val streamCount: Long,
    val playlistType: String = "PLAYLIST"
)
