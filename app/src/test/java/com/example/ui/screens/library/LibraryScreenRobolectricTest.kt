package com.example.ui.screens.library

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PureTubeDatabase
import com.example.data.local.entity.ChannelEntity
import com.example.data.local.entity.PlaylistEntity
import com.example.data.local.entity.PlaylistItemEntity
import com.example.data.local.entity.VideoEntity
import com.example.data.local.entity.WatchHistoryEntity
import com.example.data.local.entity.WatchLaterEntity
import com.example.data.repository.toEntity
import com.example.domain.model.AccentPreset
import com.example.domain.model.AppSettings
import com.example.domain.model.DownloadItem
import com.example.domain.model.DownloadStatus
import com.example.domain.model.SmartCollectionRule
import com.example.domain.model.SmartCollectionTemplates
import com.example.domain.model.SmartCollectionWithVideos
import com.example.domain.model.ThemeMode
import com.example.domain.model.UserPlaylist
import com.example.domain.model.UserPlaylistWithVideos
import com.example.domain.model.VideoItem
import com.example.domain.model.VideoQualityPreference
import com.example.domain.model.WatchedDisplayMode
import com.example.domain.repository.DownloadRepository
import com.example.domain.repository.LibraryRepository
import com.example.domain.repository.SettingsRepository
import com.example.domain.repository.SmartCollectionRepository
import com.example.ui.theme.PureTubeTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LibraryScreenRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleVideo(id: String, title: String) = VideoItem(
        id = id,
        title = title,
        url = "https://www.youtube.com/watch?v=$id",
        thumbnailUrl = "",
        durationSec = 600L,
        viewCount = 1200L,
        uploadedAtText = "1 день назад",
        uploadedAtEpoch = 1_700_000_000_000L,
        channelId = "ch1",
        channelName = "Linux Academy",
        channelUrl = "",
        channelAvatarUrl = ""
    )

    private fun buildTestEnvironment(
        onSmartCollectionCreated: (SmartCollectionRule) -> Unit = {}
    ): LibraryViewModel {
        val v1 = sampleVideo("vid_1", "Linux с нуля")
        val v2 = sampleVideo("vid_2", "Kotlin Coroutines")
        val rule = SmartCollectionRule(
            id = 1L,
            title = "Начать изучать Linux",
            description = "Автоподборка",
            keywords = listOf("linux")
        )
        val smartFlow = MutableStateFlow(
            listOf(SmartCollectionWithVideos(rule = rule, videos = listOf(v1)))
        )
        val downloadsFlow = MutableStateFlow(
            listOf(
                DownloadItem(
                    videoId = "vid_1",
                    title = "Linux с нуля",
                    channelName = "Linux Academy",
                    channelId = "ch1",
                    thumbnailUrl = "",
                    durationSec = 600L,
                    status = DownloadStatus.COMPLETED,
                    progress = 100,
                    totalBytes = 25_000_000L,
                    downloadedBytes = 25_000_000L,
                    filePath = null,
                    quality = "720p",
                    createdAt = 1000L,
                    updatedAt = 2000L
                )
            )
        )
        val playlistsFlow = MutableStateFlow(
            listOf(UserPlaylist(id = 1L, title = "Обучение", videoCount = 1, previewThumbnailUrl = null, updatedAt = 2000L))
        )

        val fakeLibraryRepo = object : LibraryRepository {
            override fun observeWatchLater(): Flow<List<VideoItem>> = flowOf(listOf(v1, v1))
            override fun observeWatchLaterIds(): Flow<Set<String>> = flowOf(setOf("vid_1"))
            override fun observeHistory(): Flow<List<VideoItem>> = flowOf(listOf(v2))
            override fun observeRecentlyWatchedIds(limit: Int): Flow<List<String>> = flowOf(listOf("vid_2"))
            override fun observeFrequentChannelIds(limit: Int): Flow<List<String>> = flowOf(listOf("ch1"))
            override fun observePlaylists(): Flow<List<UserPlaylist>> = playlistsFlow
            override fun observePlaylistWithVideos(playlistId: Long): Flow<UserPlaylistWithVideos?> =
                playlistsFlow.map { list ->
                    list.firstOrNull { it.id == playlistId }?.let { UserPlaylistWithVideos(it, listOf(v1)) }
                }

            override suspend fun toggleWatchLater(video: VideoItem) = false
            override suspend fun removeFromWatchLater(videoId: String) = Unit
            override suspend fun recordWatchProgress(video: VideoItem, positionSec: Long) = Unit
            override suspend fun markAsWatched(video: VideoItem) = Unit
            override suspend fun markAsUnwatched(videoId: String) = Unit
            override suspend fun clearHistory() = Unit
            override suspend fun createPlaylist(title: String) = 2L
            override suspend fun renamePlaylist(playlistId: Long, newTitle: String) = Unit
            override suspend fun deletePlaylist(playlistId: Long) = Unit
            override suspend fun addVideoToPlaylist(playlistId: Long, video: VideoItem) = Unit
            override suspend fun removeVideoFromPlaylist(playlistId: Long, videoId: String) = Unit
            override suspend fun reorderPlaylistVideos(playlistId: Long, orderedVideoIds: List<String>) = Unit
        }

        val fakeSmartRepo = object : SmartCollectionRepository {
            override fun observeCollectionsWithVideos(): Flow<List<SmartCollectionWithVideos>> = smartFlow
            override fun observeCollectionWithVideos(collectionId: Long): Flow<SmartCollectionWithVideos?> =
                smartFlow.map { list -> list.firstOrNull { it.rule.id == collectionId } }

            override suspend fun seedDefaultsIfEmpty() = Unit
            override suspend fun createCollection(rule: SmartCollectionRule): Long {
                onSmartCollectionCreated(rule)
                val newRule = rule.copy(id = 2L)
                smartFlow.value = smartFlow.value + SmartCollectionWithVideos(newRule, emptyList())
                return 2L
            }

            override suspend fun updateCollection(rule: SmartCollectionRule) = Unit
            override suspend fun deleteCollection(collectionId: Long) = Unit
            override suspend fun syncCollectionFromYouTube(collectionId: Long) = Result.success(0)
        }

        val fakeDownloadRepo = object : DownloadRepository {
            override fun observeDownloads(): Flow<List<DownloadItem>> = downloadsFlow
            override fun observeCompletedVideoIds(): Flow<Set<String>> = flowOf(setOf("vid_1"))
            override suspend fun getDownload(videoId: String): DownloadItem? = null
            override suspend fun startDownload(video: VideoItem, quality: VideoQualityPreference) = Unit
            override suspend fun pauseDownload(videoId: String) = Unit
            override suspend fun resumeDownload(videoId: String) = Unit
            override suspend fun cancelOrDeleteDownload(videoId: String) = Unit
            override suspend fun getTotalDownloadsSizeBytes(): Long = 25_000_000L
        }

        val fakeSettingsRepo = object : SettingsRepository {
            override val settings: Flow<AppSettings> = flowOf(AppSettings())
            override suspend fun setThemeMode(mode: ThemeMode) = Unit
            override suspend fun setAccentPreset(preset: AccentPreset) = Unit
            override suspend fun setDynamicColor(enabled: Boolean) = Unit
            override suspend fun setDefaultPlaybackQuality(quality: VideoQualityPreference) = Unit
            override suspend fun setDefaultDownloadQuality(quality: VideoQualityPreference) = Unit
            override suspend fun setDownloadDirectory(uri: String?, label: String) = Unit
            override suspend fun setWifiOnlyDownloads(enabled: Boolean) = Unit
            override suspend fun setSponsorBlockEnabled(enabled: Boolean) = Unit
            override suspend fun setWatchHistoryEnabled(enabled: Boolean) = Unit
            override suspend fun setPreferOriginalAudio(enabled: Boolean) = Unit
            override suspend fun setWatchedDisplayMode(mode: WatchedDisplayMode) = Unit
            override suspend fun setWatchedThresholdPercent(percent: Int) = Unit
            override suspend fun exportBackupJson() = "{}"
            override suspend fun importBackupJson(json: String) = Result.success(0)
            override suspend fun getCacheSizeBytes() = 0L
            override suspend fun clearCache() = Unit
        }

        return LibraryViewModel(
            libraryRepository = fakeLibraryRepo,
            smartCollectionRepository = fakeSmartRepo,
            downloadRepository = fakeDownloadRepo,
            settingsRepository = fakeSettingsRepo
        )
    }

    @Test
    fun `navigates cleanly across all 5 library tabs and opens smart collection detail without crashing`() {
        val vm = buildTestEnvironment()

        composeRule.setContent {
            PureTubeTheme {
                LibraryScreen(
                    onOpenPlayer = {},
                    onOpenChannel = {},
                    onOpenSettings = {},
                    viewModel = vm
                )
            }
        }

        composeRule.onNodeWithText("Начать изучать Linux").assertIsDisplayed()
        composeRule.onNodeWithTag("smart_collection_card_1").performClick()
        composeRule.onNodeWithText("1 видео по правилам").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Назад").performClick()

        composeRule.onNodeWithTag("library_tab_DOWNLOADS").performScrollTo().performClick()
        composeRule.onNodeWithText("Занято на диске").assertIsDisplayed()

        composeRule.onNodeWithTag("library_tab_PLAYLISTS").performScrollTo().performClick()
        composeRule.onNodeWithText("Обучение").assertIsDisplayed()

        composeRule.onNodeWithTag("library_tab_WATCH_LATER").performScrollTo().performClick()
        composeRule.onNodeWithText("Linux с нуля").assertIsDisplayed()

        composeRule.onNodeWithTag("library_tab_HISTORY").performScrollTo().performClick()
        composeRule.onNodeWithText("Kotlin Coroutines").assertIsDisplayed()

        composeRule.onNodeWithTag("library_tab_SMART_COLLECTIONS").performScrollTo().performClick()
        composeRule.onNodeWithText("Начать изучать Linux").assertIsDisplayed()
    }

    @Test
    fun `opens smart collection dialog, saves rule, and opens playlist detail without crashing`() {
        var savedRule: SmartCollectionRule? = null
        val vm = buildTestEnvironment(onSmartCollectionCreated = { savedRule = it })

        composeRule.setContent {
            PureTubeTheme {
                LibraryScreen(
                    onOpenPlayer = {},
                    onOpenChannel = {},
                    onOpenSettings = {},
                    viewModel = vm
                )
            }
        }

        composeRule.onNodeWithTag("create_smart_collection_fab").performClick()
        composeRule.onNodeWithTag("smart_rule_title_input").performTextInput("Kubernetes DevOps")
        composeRule.onNodeWithTag("smart_rule_save_button").performClick()
        composeRule.waitForIdle()

        assertEquals("Kubernetes DevOps", savedRule?.title)
        composeRule.onNodeWithText("Kubernetes DevOps").assertIsDisplayed()

        composeRule.onNodeWithTag("library_tab_PLAYLISTS").performScrollTo().performClick()
        composeRule.onNodeWithText("Обучение").performClick()
        composeRule.onNodeWithText("Удерживайте для перетаскивания · 1 видео").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Назад").performClick()
        composeRule.onNodeWithText("Обучение").assertIsDisplayed()
    }

    @Test
    fun `real Room database DAOs for library and smart collections execute without crashing`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PureTubeDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        try {
            val now = System.currentTimeMillis()
            db.channelDao().upsertChannel(
                ChannelEntity(
                    channelId = "ch_linux",
                    name = "Linux Pro",
                    url = "https://www.youtube.com/channel/ch_linux",
                    avatarUrl = "",
                    isSubscribed = true,
                    subscribedAt = now
                )
            )
            db.videoDao().upsertVideo(
                VideoEntity(
                    videoId = "v_k8s",
                    title = "Kubernetes Deep Dive",
                    url = "https://www.youtube.com/watch?v=v_k8s",
                    channelId = "ch_linux",
                    channelName = "Linux Pro",
                    channelUrl = "",
                    channelAvatarUrl = "",
                    thumbnailUrl = "",
                    durationSec = 1800L,
                    viewCount = 1000L,
                    uploadedAtText = "сегодня",
                    uploadedAtEpoch = now,
                    isShort = false,
                    sourceType = "subscription",
                    cachedAt = now
                )
            )
            db.watchLaterDao().insert(WatchLaterEntity("v_k8s", now))
            db.historyDao().upsertHistory(WatchHistoryEntity("v_k8s", 300L, 1800L, 1, now))
            val plId = db.playlistDao().insertPlaylist(PlaylistEntity(title = "DevOps", createdAt = now, updatedAt = now, syncId = "pl_1"))
            db.playlistDao().insertPlaylistItem(PlaylistItemEntity(plId, "v_k8s", 0, now))

            val starter = SmartCollectionTemplates.presets.first()
            val scId = db.smartCollectionDao().upsert(
                SmartCollectionRule(
                    title = starter.title,
                    description = starter.description,
                    keywords = starter.keywords,
                    syncId = "sc_starter"
                ).toEntity(now)
            )

            assertTrue(scId > 0L)
            assertEquals(1, db.smartCollectionDao().count())
            assertEquals(1, db.watchLaterDao().observeWatchLaterVideos().first().size)
            assertEquals(1, db.playlistDao().observePlaylistVideos(plId).first().size)
            assertEquals(1, db.historyDao().observeAllHistory().first().size)
        } finally {
            db.close()
        }
    }
}
