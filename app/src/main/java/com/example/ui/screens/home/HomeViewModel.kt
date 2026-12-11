package com.example.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.domain.model.AppSettings
import com.example.domain.model.HomeFilter
import com.example.domain.model.UserPlaylist
import com.example.domain.model.VideoItem
import com.example.domain.model.VideoQualityPreference
import com.example.domain.model.WatchedDisplayMode
import com.example.domain.repository.ChannelRepository
import com.example.domain.repository.DownloadRepository
import com.example.domain.repository.LibraryRepository
import com.example.domain.repository.SettingsRepository
import com.example.domain.repository.VideoRepository
import com.example.domain.usecase.BuildRecommendationsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val videos: List<VideoItem> = emptyList(),
    val selectedFilter: HomeFilter = HomeFilter.ALL,
    val isInitialLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val errorMessage: String? = null,
    val playlists: List<UserPlaylist> = emptyList(),
    val defaultDownloadQuality: VideoQualityPreference = VideoQualityPreference.Q720P,
    val watchedDisplayMode: WatchedDisplayMode = WatchedDisplayMode.DIM_AND_BADGE
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val videoRepository: VideoRepository,
    private val channelRepository: ChannelRepository,
    private val libraryRepository: LibraryRepository,
    private val downloadRepository: DownloadRepository,
    private val settingsRepository: SettingsRepository,
    private val buildRecommendations: BuildRecommendationsUseCase
) : ViewModel() {

    private val selectedFilter = MutableStateFlow(HomeFilter.ALL)
    private val isRefreshing = MutableStateFlow(false)
    private val isInitialLoading = MutableStateFlow(true)
    private val isLoadingMore = MutableStateFlow(false)
    private val errorMessage = MutableStateFlow<String?>(null)

    private val feedDataFlow = combine(
        videoRepository.observeCachedVideos().catch {
            if (it is CancellationException) throw it
            emit(emptyList())
        },
        libraryRepository.observeFrequentChannelIds(limit = 5).catch {
            if (it is CancellationException) throw it
            emit(emptyList())
        },
        videoRepository.observeHiddenChannelIds().catch {
            if (it is CancellationException) throw it
            emit(emptySet())
        },
        videoRepository.observeNotInterestedIds().catch {
            if (it is CancellationException) throw it
            emit(emptySet())
        },
        selectedFilter,
        settingsRepository.settings.catch {
            if (it is CancellationException) throw it
            emit(AppSettings())
        }
    ) { args ->
        @Suppress("UNCHECKED_CAST")
        val cachedVideos = args[0] as List<VideoItem>
        @Suppress("UNCHECKED_CAST")
        val frequentChannelIds = args[1] as List<String>
        @Suppress("UNCHECKED_CAST")
        val hiddenIds = args[2] as Set<String>
        @Suppress("UNCHECKED_CAST")
        val notInterestedIds = args[3] as Set<String>
        val filter = args[4] as HomeFilter
        val settings = args[5] as AppSettings

        val subVideos = cachedVideos.filter { it.sourceType == "subscription" }
        val relatedVideos = cachedVideos.filter { it.sourceType == "related" }
        val frequentVideos = cachedVideos.filter { it.channelId in frequentChannelIds }
        buildRecommendations(
            subscriptionVideos = subVideos,
            relatedVideos = relatedVideos,
            frequentChannelVideos = frequentVideos,
            hiddenChannelIds = hiddenIds,
            notInterestedIds = notInterestedIds,
            filter = filter,
            watchedDisplayMode = settings.watchedDisplayMode,
            watchedThresholdPercent = settings.watchedThresholdPercent
        )
    }.catch { e ->
        if (e is CancellationException) throw e
        errorMessage.value = e.localizedMessage ?: "Ошибка загрузки ленты"
        emit(emptyList())
    }

    val uiState: StateFlow<HomeUiState> = combine(
        feedDataFlow,
        selectedFilter,
        isInitialLoading,
        isRefreshing,
        isLoadingMore,
        errorMessage,
        libraryRepository.observePlaylists().catch {
            if (it is CancellationException) throw it
            emit(emptyList())
        },
        settingsRepository.settings.catch {
            if (it is CancellationException) throw it
            emit(AppSettings())
        }
    ) { args ->
        @Suppress("UNCHECKED_CAST")
        val videos = args[0] as List<VideoItem>
        val filter = args[1] as HomeFilter
        val initLoading = args[2] as Boolean
        val refreshing = args[3] as Boolean
        val loadingMore = args[4] as Boolean
        val error = args[5] as String?
        @Suppress("UNCHECKED_CAST")
        val playlists = args[6] as List<UserPlaylist>
        val settings = args[7] as com.example.domain.model.AppSettings

        HomeUiState(
            videos = videos,
            selectedFilter = filter,
            isInitialLoading = initLoading && videos.isEmpty(),
            isRefreshing = refreshing,
            isLoadingMore = loadingMore,
            errorMessage = if (videos.isEmpty()) error else null,
            playlists = playlists,
            defaultDownloadQuality = settings.defaultDownloadQuality,
            watchedDisplayMode = settings.watchedDisplayMode
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = HomeUiState()
    )

    init {
        refreshFeed(isPullToRefresh = false)
    }

    fun selectFilter(filter: HomeFilter) {
        selectedFilter.value = filter
    }

    fun refreshFeed(isPullToRefresh: Boolean = true) {
        viewModelScope.launch {
            if (isPullToRefresh) isRefreshing.value = true
            errorMessage.value = null
            try {
                channelRepository.refreshAllSubscriptions()
                val recentIds = libraryRepository.observeRecentlyWatchedIds(limit = 3).first()
                if (recentIds.isNotEmpty()) {
                    videoRepository.fetchRelatedForVideos(recentIds)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                errorMessage.value = e.localizedMessage ?: "Проверьте подключение к сети"
            } finally {
                isInitialLoading.value = false
                isRefreshing.value = false
            }
        }
    }

    fun loadMoreRecommendations() {
        if (isLoadingMore.value || isRefreshing.value) return
        viewModelScope.launch {
            isLoadingMore.value = true
            try {
                val seedIds = uiState.value.videos.takeLast(5).map { it.id }.take(2)
                if (seedIds.isNotEmpty()) {
                    videoRepository.fetchRelatedForVideos(seedIds)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Keep existing feed on pagination failure
            } finally {
                isLoadingMore.value = false
            }
        }
    }

    fun toggleWatched(video: VideoItem) {
        launchSafe {
            if (video.isWatched || video.watchedProgress >= 0.05f) {
                libraryRepository.markAsUnwatched(video.id)
            } else {
                libraryRepository.markAsWatched(video)
            }
        }
    }

    fun toggleWatchLater(video: VideoItem) {
        launchSafe { libraryRepository.toggleWatchLater(video) }
    }

    fun addToPlaylist(playlistId: Long, video: VideoItem) {
        launchSafe { libraryRepository.addVideoToPlaylist(playlistId, video) }
    }

    fun createPlaylistAndAdd(title: String, video: VideoItem) {
        launchSafe {
            val id = libraryRepository.createPlaylist(title)
            libraryRepository.addVideoToPlaylist(id, video)
        }
    }

    fun startDownload(video: VideoItem, quality: VideoQualityPreference) {
        launchSafe { downloadRepository.startDownload(video, quality) }
    }

    fun markNotInterested(videoId: String) {
        launchSafe { videoRepository.markNotInterested(videoId) }
    }

    fun hideChannel(channelId: String, channelName: String) {
        launchSafe { videoRepository.hideChannel(channelId, channelName) }
    }

    private inline fun launchSafe(crossinline block: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { block() }.onFailure {
                if (it is CancellationException) throw it
            }
        }
    }
}
