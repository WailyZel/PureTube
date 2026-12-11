package com.example.domain.repository

import com.example.domain.model.AccentPreset
import com.example.domain.model.AppSettings
import com.example.domain.model.ChannelDetails
import com.example.domain.model.ChannelItem
import com.example.domain.model.DownloadItem
import com.example.domain.model.PageResult
import com.example.domain.model.SearchFilter
import com.example.domain.model.SearchResultsPage
import com.example.domain.model.SmartCollectionRule
import com.example.domain.model.SmartCollectionWithVideos
import com.example.domain.model.ThemeMode
import com.example.domain.model.UserPlaylist
import com.example.domain.model.UserPlaylistWithVideos
import com.example.domain.model.VideoDetails
import com.example.domain.model.VideoItem
import com.example.domain.model.VideoQualityPreference
import com.example.domain.model.WatchedDisplayMode
import kotlinx.coroutines.flow.Flow

interface VideoRepository {
    fun observeCachedVideos(): Flow<List<VideoItem>>
    fun observeHiddenChannelIds(): Flow<Set<String>>
    fun observeNotInterestedIds(): Flow<Set<String>>
    suspend fun getVideoDetails(videoId: String): Result<VideoDetails>
    suspend fun getCachedVideo(videoId: String): VideoItem?
    suspend fun cacheVideos(videos: List<VideoItem>, sourceType: String = "feed")
    suspend fun markNotInterested(videoId: String)
    suspend fun hideChannel(channelId: String, channelName: String)
    suspend fun unhideChannel(channelId: String)
    suspend fun fetchRelatedForVideos(videoIds: List<String>): List<VideoItem>
    suspend fun clearMetadataCache()
}

interface ChannelRepository {
    fun observeSubscribedChannels(): Flow<List<ChannelItem>>
    fun observeSubscriptionFeedVideos(): Flow<List<VideoItem>>
    suspend fun isSubscribed(channelId: String): Boolean
    suspend fun getChannelDetails(channelUrlOrId: String): Result<ChannelDetails>
    suspend fun loadMoreChannelVideos(channelUrlOrId: String, nextPageToken: String): Result<PageResult<VideoItem>>
    suspend fun toggleSubscribe(channel: ChannelItem): Boolean
    suspend fun toggleNotifications(channelId: String): Boolean
    suspend fun subscribeByUrl(url: String): Result<ChannelItem>
    suspend fun refreshAllSubscriptions(): Result<Int>
    suspend fun getPlaylistVideos(playlistUrl: String): Result<List<VideoItem>>
}

interface LibraryRepository {
    fun observeWatchLater(): Flow<List<VideoItem>>
    fun observeWatchLaterIds(): Flow<Set<String>>
    fun observeHistory(): Flow<List<VideoItem>>
    fun observeRecentlyWatchedIds(limit: Int = 5): Flow<List<String>>
    fun observeFrequentChannelIds(limit: Int = 5): Flow<List<String>>
    fun observePlaylists(): Flow<List<UserPlaylist>>
    fun observePlaylistWithVideos(playlistId: Long): Flow<UserPlaylistWithVideos?>

    suspend fun toggleWatchLater(video: VideoItem): Boolean
    suspend fun removeFromWatchLater(videoId: String)
    suspend fun recordWatchProgress(video: VideoItem, positionSec: Long)
    suspend fun markAsWatched(video: VideoItem)
    suspend fun markAsUnwatched(videoId: String)
    suspend fun clearHistory()

    suspend fun createPlaylist(title: String): Long
    suspend fun renamePlaylist(playlistId: Long, newTitle: String)
    suspend fun deletePlaylist(playlistId: Long)
    suspend fun addVideoToPlaylist(playlistId: Long, video: VideoItem)
    suspend fun removeVideoFromPlaylist(playlistId: Long, videoId: String)
    suspend fun reorderPlaylistVideos(playlistId: Long, orderedVideoIds: List<String>)
}

interface SmartCollectionRepository {
    fun observeCollectionsWithVideos(): Flow<List<SmartCollectionWithVideos>>
    fun observeCollectionWithVideos(collectionId: Long): Flow<SmartCollectionWithVideos?>
    suspend fun seedDefaultsIfEmpty()
    suspend fun createCollection(rule: SmartCollectionRule): Long
    suspend fun updateCollection(rule: SmartCollectionRule)
    suspend fun deleteCollection(collectionId: Long)
    suspend fun syncCollectionFromYouTube(collectionId: Long): Result<Int>
}

interface DownloadRepository {
    fun observeDownloads(): Flow<List<DownloadItem>>
    fun observeCompletedVideoIds(): Flow<Set<String>>
    suspend fun getDownload(videoId: String): DownloadItem?
    suspend fun startDownload(video: VideoItem, quality: VideoQualityPreference)
    suspend fun pauseDownload(videoId: String)
    suspend fun resumeDownload(videoId: String)
    suspend fun cancelOrDeleteDownload(videoId: String)
    suspend fun getTotalDownloadsSizeBytes(): Long
}

interface SearchRepository {
    fun observeSearchHistory(): Flow<List<String>>
    suspend fun saveSearchQuery(query: String)
    suspend fun deleteSearchQuery(query: String)
    suspend fun clearSearchHistory()
    suspend fun getSuggestions(query: String): List<String>
    suspend fun search(query: String, filter: SearchFilter, nextPageToken: String? = null): Result<SearchResultsPage>
}

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setAccentPreset(preset: AccentPreset)
    suspend fun setDynamicColor(enabled: Boolean)
    suspend fun setDefaultPlaybackQuality(quality: VideoQualityPreference)
    suspend fun setDefaultDownloadQuality(quality: VideoQualityPreference)
    suspend fun setDownloadDirectory(uri: String?, label: String)
    suspend fun setWifiOnlyDownloads(enabled: Boolean)
    suspend fun setSponsorBlockEnabled(enabled: Boolean)
    suspend fun setWatchHistoryEnabled(enabled: Boolean)
    suspend fun setPreferOriginalAudio(enabled: Boolean)
    suspend fun setWatchedDisplayMode(mode: WatchedDisplayMode)
    suspend fun setWatchedThresholdPercent(percent: Int)
    suspend fun exportBackupJson(): String
    suspend fun importBackupJson(json: String): Result<Int>
    suspend fun getCacheSizeBytes(): Long
    suspend fun clearCache()
}
