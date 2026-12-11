package com.example.ui.screens

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.example.domain.gateway.SponsorBlockGateway
import com.example.domain.model.AccentPreset
import com.example.domain.model.AppSettings
import com.example.domain.model.AudioStreamOption
import com.example.domain.model.AudioTrackRole
import com.example.domain.model.AuthUser
import com.example.domain.model.ChannelDetails
import com.example.domain.model.ChannelItem
import com.example.domain.model.CloudSyncStatus
import com.example.domain.model.DownloadItem
import com.example.domain.model.PageResult
import com.example.domain.model.RemotePlaylistItem
import com.example.domain.model.SearchFilter
import com.example.domain.model.SearchResultItem
import com.example.domain.model.SearchResultsPage
import com.example.domain.model.SponsorSegment
import com.example.domain.model.SubtitleOption
import com.example.domain.model.ThemeMode
import com.example.domain.model.UserPlaylist
import com.example.domain.model.UserPlaylistWithVideos
import com.example.domain.model.VideoDetails
import com.example.domain.model.VideoItem
import com.example.domain.model.VideoQualityPreference
import com.example.domain.model.VideoStreamOption
import com.example.domain.model.WatchedDisplayMode
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.ChannelRepository
import com.example.domain.repository.DownloadRepository
import com.example.domain.repository.LibraryRepository
import com.example.domain.repository.SearchRepository
import com.example.domain.repository.SettingsRepository
import com.example.domain.repository.VideoRepository
import com.example.domain.usecase.BuildRecommendationsUseCase
import com.example.domain.usecase.FilterShortsUseCase
import com.example.domain.usecase.ImportExportSubscriptionsUseCase
import com.example.player.PlayerEngine
import com.example.ui.screens.auth.AuthScreen
import com.example.ui.screens.auth.AuthViewModel
import com.example.ui.screens.channel.ChannelScreen
import com.example.ui.screens.channel.ChannelViewModel
import com.example.ui.screens.home.HomeScreen
import com.example.ui.screens.home.HomeViewModel
import com.example.ui.screens.player.PlayerScreen
import com.example.ui.screens.player.PlayerViewModel
import com.example.ui.screens.search.SearchScreen
import com.example.ui.screens.search.SearchViewModel
import com.example.ui.screens.settings.SettingsScreen
import com.example.ui.screens.settings.SettingsViewModel
import com.example.ui.screens.subscriptions.SubscriptionsScreen
import com.example.ui.screens.subscriptions.SubscriptionsViewModel
import com.example.ui.theme.PureTubeTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import okhttp3.OkHttpClient
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AllScreensRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleChannel(id: String = "UC_1", name: String = "Linux Channel") = ChannelItem(
        id = id,
        name = name,
        url = "https://www.youtube.com/channel/$id",
        avatarUrl = "",
        subscriberCount = 120_000L,
        isSubscribed = true,
        notificationsEnabled = true
    )

    private fun sampleVideo(id: String = "vid_1", title: String = "Linux Kernel Tutorial") = VideoItem(
        id = id,
        title = title,
        url = "https://www.youtube.com/watch?v=$id",
        thumbnailUrl = "",
        durationSec = 1200L,
        viewCount = 45_000L,
        uploadedAtText = "1 день назад",
        uploadedAtEpoch = System.currentTimeMillis(),
        channelId = "UC_1",
        channelName = "Linux Channel",
        channelUrl = "https://www.youtube.com/channel/UC_1",
        channelAvatarUrl = "",
        sourceType = "subscription",
        watchedPositionSec = 300L
    )

    private fun fakeSettingsRepo(initial: AppSettings = AppSettings()) = object : SettingsRepository {
        private val flow = MutableStateFlow(initial)
        override val settings: Flow<AppSettings> = flow
        override suspend fun setThemeMode(mode: ThemeMode) { flow.value = flow.value.copy(themeMode = mode) }
        override suspend fun setAccentPreset(preset: AccentPreset) { flow.value = flow.value.copy(accentPreset = preset) }
        override suspend fun setDynamicColor(enabled: Boolean) { flow.value = flow.value.copy(dynamicColor = enabled) }
        override suspend fun setDefaultPlaybackQuality(quality: VideoQualityPreference) {}
        override suspend fun setDefaultDownloadQuality(quality: VideoQualityPreference) {}
        override suspend fun setDownloadDirectory(uri: String?, label: String) {}
        override suspend fun setWifiOnlyDownloads(enabled: Boolean) {}
        override suspend fun setSponsorBlockEnabled(enabled: Boolean) {}
        override suspend fun setWatchHistoryEnabled(enabled: Boolean) {}
        override suspend fun setPreferOriginalAudio(enabled: Boolean) {}
        override suspend fun setWatchedDisplayMode(mode: WatchedDisplayMode) {}
        override suspend fun setWatchedThresholdPercent(percent: Int) {}
        override suspend fun exportBackupJson(): String = "{}"
        override suspend fun importBackupJson(json: String): Result<Int> = Result.success(0)
        override suspend fun getCacheSizeBytes(): Long = 1024L
        override suspend fun clearCache() {}
    }

    private fun fakeLibraryRepo(videos: List<VideoItem> = listOf(sampleVideo())) = object : LibraryRepository {
        override fun observeWatchLater(): Flow<List<VideoItem>> = flowOf(videos)
        override fun observeWatchLaterIds(): Flow<Set<String>> = flowOf(setOf("vid_1"))
        override fun observeHistory(): Flow<List<VideoItem>> = flowOf(videos)
        override fun observeRecentlyWatchedIds(limit: Int): Flow<List<String>> = flowOf(listOf("vid_1"))
        override fun observeFrequentChannelIds(limit: Int): Flow<List<String>> = flowOf(listOf("UC_1"))
        override fun observePlaylists(): Flow<List<UserPlaylist>> =
            flowOf(listOf(UserPlaylist(id = 1L, title = "Избранное", videoCount = 1, previewThumbnailUrl = null, updatedAt = 1L)))
        override fun observePlaylistWithVideos(playlistId: Long): Flow<UserPlaylistWithVideos?> = flowOf(null)
        override suspend fun toggleWatchLater(video: VideoItem): Boolean = true
        override suspend fun removeFromWatchLater(videoId: String) {}
        override suspend fun recordWatchProgress(video: VideoItem, positionSec: Long) {}
        override suspend fun markAsWatched(video: VideoItem) {}
        override suspend fun markAsUnwatched(videoId: String) {}
        override suspend fun clearHistory() {}
        override suspend fun createPlaylist(title: String): Long = 2L
        override suspend fun renamePlaylist(playlistId: Long, newTitle: String) {}
        override suspend fun deletePlaylist(playlistId: Long) {}
        override suspend fun addVideoToPlaylist(playlistId: Long, video: VideoItem) {}
        override suspend fun removeVideoFromPlaylist(playlistId: Long, videoId: String) {}
        override suspend fun reorderPlaylistVideos(playlistId: Long, orderedVideoIds: List<String>) {}
    }

    private fun fakeDownloadRepo() = object : DownloadRepository {
        override fun observeDownloads(): Flow<List<DownloadItem>> = flowOf(emptyList())
        override fun observeCompletedVideoIds(): Flow<Set<String>> = flowOf(emptySet())
        override suspend fun getDownload(videoId: String): DownloadItem? = null
        override suspend fun startDownload(video: VideoItem, quality: VideoQualityPreference) {}
        override suspend fun pauseDownload(videoId: String) {}
        override suspend fun resumeDownload(videoId: String) {}
        override suspend fun cancelOrDeleteDownload(videoId: String) {}
        override suspend fun getTotalDownloadsSizeBytes(): Long = 0L
    }

    private fun fakeVideoRepo(videos: List<VideoItem> = listOf(sampleVideo())) = object : VideoRepository {
        override fun observeCachedVideos(): Flow<List<VideoItem>> = flowOf(videos)
        override fun observeHiddenChannelIds(): Flow<Set<String>> = flowOf(emptySet())
        override fun observeNotInterestedIds(): Flow<Set<String>> = flowOf(emptySet())
        override suspend fun getVideoDetails(videoId: String): Result<VideoDetails> = Result.success(
            VideoDetails(
                video = videos.first(),
                description = "Описание с <a href=\"https://example.com\">ссылкой</a> и таймкодом 01:23",
                subscriberCount = 120_000L,
                likeCount = 5000L,
                videoStreams = listOf(
                    VideoStreamOption(
                        url = "https://example.com/v.mp4",
                        resolution = "720p",
                        height = 720,
                        fps = 30,
                        mimeType = "video/mp4",
                        isVideoOnly = true,
                        bitrate = 1_500_000
                    )
                ),
                audioStreams = listOf(
                    AudioStreamOption(
                        url = "https://example.com/a.m4a",
                        bitrate = 128_000,
                        mimeType = "audio/mp4",
                        language = "ru",
                        trackRole = AudioTrackRole.ORIGINAL
                    )
                ),
                muxedStreams = emptyList(),
                subtitles = listOf(
                    SubtitleOption(
                        url = "https://example.com/s.vtt",
                        languageCode = "ru",
                        displayName = "Русский",
                        mimeType = "text/vtt",
                        isAutoGenerated = false
                    )
                ),
                relatedVideos = listOf(sampleVideo("vid_2", "Related Video"))
            )
        )
        override suspend fun getCachedVideo(videoId: String): VideoItem? = videos.firstOrNull { it.id == videoId }
        override suspend fun cacheVideos(videos: List<VideoItem>, sourceType: String) {}
        override suspend fun markNotInterested(videoId: String) {}
        override suspend fun hideChannel(channelId: String, channelName: String) {}
        override suspend fun unhideChannel(channelId: String) {}
        override suspend fun fetchRelatedForVideos(videoIds: List<String>): List<VideoItem> = emptyList()
        override suspend fun clearMetadataCache() {}
    }

    private fun fakeChannelRepo(
        channels: List<ChannelItem> = listOf(sampleChannel()),
        videos: List<VideoItem> = listOf(sampleVideo())
    ) = object : ChannelRepository {
        override fun observeSubscribedChannels(): Flow<List<ChannelItem>> = flowOf(channels)
        override fun observeSubscriptionFeedVideos(): Flow<List<VideoItem>> = flowOf(videos)
        override suspend fun isSubscribed(channelId: String): Boolean = true
        override suspend fun getChannelDetails(channelUrlOrId: String): Result<ChannelDetails> = Result.success(
            ChannelDetails(
                channel = channels.first(),
                videos = PageResult(videos, null),
                playlists = listOf(
                    RemotePlaylistItem("pl_1", "Linux Плейлист", "https://youtube.com/playlist?list=1", "", "Linux Channel", 5)
                ),
                courses = listOf(
                    RemotePlaylistItem("cs_1", "Курс Docker", "https://youtube.com/playlist?list=2", "", "Linux Channel", 8, "COURSE")
                )
            )
        )
        override suspend fun loadMoreChannelVideos(channelUrlOrId: String, nextPageToken: String) =
            Result.success(PageResult(emptyList<VideoItem>(), null))
        override suspend fun toggleSubscribe(channel: ChannelItem): Boolean = !channel.isSubscribed
        override suspend fun toggleNotifications(channelId: String): Boolean = true
        override suspend fun subscribeByUrl(url: String): Result<ChannelItem> = Result.success(channels.first())
        override suspend fun refreshAllSubscriptions(): Result<Int> = Result.success(videos.size)
        override suspend fun getPlaylistVideos(playlistUrl: String): Result<List<VideoItem>> = Result.success(videos)
    }

    @Test
    fun `auth screen renders cleanly`() {
        val fakeAuthRepo = object : AuthRepository {
            override val currentUser: Flow<AuthUser?> = flowOf(null)
            override val syncStatus: StateFlow<CloudSyncStatus> = MutableStateFlow(CloudSyncStatus.Idle).asStateFlow()
            override suspend fun signInWithGoogle(activityContext: Context): Result<AuthUser> =
                Result.failure(IllegalStateException("Test"))
            override suspend fun signOut() {}
            override suspend fun syncNow(): Result<Unit> = Result.success(Unit)
        }
        val vm = AuthViewModel(fakeAuthRepo)
        composeRule.setContent {
            PureTubeTheme {
                AuthScreen(viewModel = vm)
            }
        }
        composeRule.onNodeWithText("PureTube").assertIsDisplayed()
        composeRule.onNodeWithTag("google_sign_in_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `home screen renders feed filters and cards cleanly`() {
        val vm = HomeViewModel(
            videoRepository = fakeVideoRepo(),
            channelRepository = fakeChannelRepo(),
            libraryRepository = fakeLibraryRepo(),
            downloadRepository = fakeDownloadRepo(),
            settingsRepository = fakeSettingsRepo(),
            buildRecommendations = BuildRecommendationsUseCase(FilterShortsUseCase())
        )
        composeRule.setContent {
            PureTubeTheme {
                HomeScreen(
                    onOpenPlayer = {},
                    onOpenChannel = {},
                    onOpenSearch = {},
                    onOpenSettings = {},
                    viewModel = vm
                )
            }
        }
        composeRule.onNodeWithText("Linux Kernel Tutorial").assertIsDisplayed()
        composeRule.onNodeWithTag("home_filter_UNWATCHED").performClick()
        composeRule.onNodeWithTag("home_filter_ALL").performClick()
    }

    @Test
    fun `subscriptions screen renders channels bell badge and import sheet cleanly`() {
        val chRepo = fakeChannelRepo()
        val vm = SubscriptionsViewModel(
            channelRepository = chRepo,
            videoRepository = fakeVideoRepo(),
            libraryRepository = fakeLibraryRepo(),
            downloadRepository = fakeDownloadRepo(),
            settingsRepository = fakeSettingsRepo(),
            importExportUseCase = ImportExportSubscriptionsUseCase(chRepo)
        )
        composeRule.setContent {
            PureTubeTheme {
                SubscriptionsScreen(
                    onOpenPlayer = {},
                    onOpenChannel = {},
                    onOpenSettings = {},
                    viewModel = vm
                )
            }
        }
        composeRule.onNodeWithText("Linux Channel").assertIsDisplayed()
        composeRule.onNodeWithText("Linux Kernel Tutorial").assertIsDisplayed()
        composeRule.onNodeWithTag("subscriptions_import_export_button").performClick()
        composeRule.onNodeWithText("Импорт и экспорт подписок").assertIsDisplayed()
    }

    @Test
    fun `search screen renders filters sheet with WrapFlowRow cleanly`() {
        val fakeSearchRepo = object : SearchRepository {
            override fun observeSearchHistory(): Flow<List<String>> = flowOf(listOf("kotlin compose"))
            override suspend fun saveSearchQuery(query: String) {}
            override suspend fun deleteSearchQuery(query: String) {}
            override suspend fun clearSearchHistory() {}
            override suspend fun getSuggestions(query: String): List<String> = emptyList()
            override suspend fun search(query: String, filter: SearchFilter, nextPageToken: String?) =
                Result.success(SearchResultsPage(listOf(SearchResultItem.Video(sampleVideo())), null))
        }
        val vm = SearchViewModel(
            searchRepository = fakeSearchRepo,
            channelRepository = fakeChannelRepo(),
            videoRepository = fakeVideoRepo(),
            libraryRepository = fakeLibraryRepo(),
            downloadRepository = fakeDownloadRepo(),
            settingsRepository = fakeSettingsRepo()
        )
        composeRule.setContent {
            PureTubeTheme {
                SearchScreen(
                    onOpenPlayer = {},
                    onOpenChannel = {},
                    onOpenSettings = {},
                    viewModel = vm
                )
            }
        }
        composeRule.onNodeWithText("Недавние запросы").assertIsDisplayed()
        composeRule.onNodeWithTag("search_filters_button").performClick()
        composeRule.onNodeWithText("Фильтры поиска").assertIsDisplayed()
    }

    @Test
    fun `settings screen renders signed in account and sync controls cleanly`() {
        val syncState = MutableStateFlow<CloudSyncStatus>(CloudSyncStatus.Error("PERMISSION_DENIED: Missing or insufficient permissions."))
        val fakeAuthRepo = object : AuthRepository {
            override val currentUser: Flow<AuthUser?> = flowOf(
                AuthUser(uid = "uid_123", displayName = "Тест Пользователь", email = "test@example.com", photoUrl = null)
            )
            override val syncStatus: StateFlow<CloudSyncStatus> = syncState.asStateFlow()
            override suspend fun signInWithGoogle(activityContext: Context): Result<AuthUser> = Result.failure(Exception())
            override suspend fun signOut() {}
            override suspend fun syncNow(): Result<Unit> {
                syncState.value = CloudSyncStatus.Synced(1_700_000_000_000L)
                return Result.success(Unit)
            }
        }
        val vm = SettingsViewModel(
            settingsRepository = fakeSettingsRepo(),
            authRepository = fakeAuthRepo
        )
        composeRule.setContent {
            PureTubeTheme {
                SettingsScreen(onBack = {}, viewModel = vm)
            }
        }
        composeRule.onNodeWithText("Тест Пользователь").assertIsDisplayed()
        composeRule.onNodeWithText("PERMISSION_DENIED: Missing or insufficient permissions.").assertIsDisplayed()
        composeRule.onNodeWithTag("sync_now_button").performClick()
        composeRule.onNodeWithText("Облачная синхронизация активна").assertIsDisplayed()
    }

    @Test
    fun `channel screen navigates tabs and opens playlist sheet cleanly`() {
        val vm = ChannelViewModel(
            savedStateHandle = SavedStateHandle(mapOf("channelId" to "UC_1")),
            channelRepository = fakeChannelRepo(),
            libraryRepository = fakeLibraryRepo(),
            downloadRepository = fakeDownloadRepo(),
            settingsRepository = fakeSettingsRepo()
        )
        composeRule.setContent {
            PureTubeTheme {
                ChannelScreen(
                    onBack = {},
                    onOpenPlayer = {},
                    viewModel = vm
                )
            }
        }
        composeRule.onNodeWithText("Linux Kernel Tutorial").assertIsDisplayed()
        composeRule.onNodeWithText("Плейлисты").performClick()
        composeRule.onNodeWithText("Linux Плейлист").assertIsDisplayed()
        composeRule.onNodeWithText("Курсы").performClick()
        composeRule.onNodeWithText("Курс Docker").assertIsDisplayed()
    }

    @Test
    fun `player screen renders video details and html description cleanly`() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val engine = PlayerEngine(appContext, OkHttpClient())
        val vm = PlayerViewModel(
            savedStateHandle = SavedStateHandle(mapOf("videoId" to "vid_1")),
            playerEngine = engine,
            videoRepository = fakeVideoRepo(),
            channelRepository = fakeChannelRepo(),
            libraryRepository = fakeLibraryRepo(),
            downloadRepository = fakeDownloadRepo(),
            settingsRepository = fakeSettingsRepo(),
            sponsorBlockGateway = object : SponsorBlockGateway {
                override suspend fun getSkipSegments(videoId: String): List<SponsorSegment> = emptyList()
            }
        )
        composeRule.setContent {
            PureTubeTheme {
                PlayerScreen(
                    videoId = "vid_1",
                    isInPictureInPictureMode = false,
                    onEnterPip = {},
                    onBack = {},
                    onOpenChannel = {},
                    viewModel = vm
                )
            }
        }
        composeRule.onNodeWithText("Linux Kernel Tutorial").assertIsDisplayed()
        composeRule.onNodeWithText("Описание").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Развернуть описание").performClick()
    }
}
