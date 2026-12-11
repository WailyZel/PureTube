package com.example.ui.screens.subscriptions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.domain.model.AppSettings
import com.example.domain.model.ChannelItem
import com.example.domain.model.UserPlaylist
import com.example.domain.model.VideoItem
import com.example.domain.model.VideoQualityPreference
import com.example.domain.model.WatchedDisplayMode
import com.example.domain.repository.ChannelRepository
import com.example.domain.repository.DownloadRepository
import com.example.domain.repository.LibraryRepository
import com.example.domain.repository.SettingsRepository
import com.example.domain.repository.VideoRepository
import com.example.domain.usecase.ImportExportSubscriptionsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SubscriptionsUiState(
    val channels: List<ChannelItem> = emptyList(),
    val videos: List<VideoItem> = emptyList(),
    val isRefreshing: Boolean = false,
    val isImporting: Boolean = false,
    val statusMessage: String? = null,
    val playlists: List<UserPlaylist> = emptyList(),
    val defaultDownloadQuality: VideoQualityPreference = VideoQualityPreference.Q720P,
    val watchedDisplayMode: WatchedDisplayMode = WatchedDisplayMode.DIM_AND_BADGE
)

@HiltViewModel
class SubscriptionsViewModel @Inject constructor(
    private val channelRepository: ChannelRepository,
    private val videoRepository: VideoRepository,
    private val libraryRepository: LibraryRepository,
    private val downloadRepository: DownloadRepository,
    private val settingsRepository: SettingsRepository,
    private val importExportUseCase: ImportExportSubscriptionsUseCase
) : ViewModel() {

    private val isRefreshing = MutableStateFlow(false)
    private val isImporting = MutableStateFlow(false)
    private val statusMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SubscriptionsUiState> = combine(
        channelRepository.observeSubscribedChannels().catch {
            if (it is CancellationException) throw it
            emit(emptyList())
        },
        channelRepository.observeSubscriptionFeedVideos().catch {
            if (it is CancellationException) throw it
            emit(emptyList())
        },
        isRefreshing,
        isImporting,
        statusMessage,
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
        val channels = args[0] as List<ChannelItem>
        @Suppress("UNCHECKED_CAST")
        val rawVideos = args[1] as List<VideoItem>
        val refreshing = args[2] as Boolean
        val importing = args[3] as Boolean
        val msg = args[4] as String?
        @Suppress("UNCHECKED_CAST")
        val playlists = args[5] as List<UserPlaylist>
        val settings = args[6] as com.example.domain.model.AppSettings

        val threshold = settings.watchedThresholdPercent / 100f
        val filteredVideos = rawVideos.filter { video ->
            val completed = video.isWatched || video.watchedProgress >= threshold
            val started = video.watchedProgress >= 0.05f
            when (settings.watchedDisplayMode) {
                WatchedDisplayMode.HIDE_FULLY_WATCHED -> !completed
                WatchedDisplayMode.HIDE_ALL_WATCHED -> !completed && !started
                WatchedDisplayMode.DIM_AND_BADGE, WatchedDisplayMode.LOWER -> true
            }
        }.let { list ->
            if (settings.watchedDisplayMode == WatchedDisplayMode.LOWER) {
                list.sortedBy { it.isWatched || it.watchedProgress >= threshold }
            } else list
        }

        SubscriptionsUiState(
            channels = channels,
            videos = filteredVideos,
            isRefreshing = refreshing,
            isImporting = importing,
            statusMessage = msg,
            playlists = playlists,
            defaultDownloadQuality = settings.defaultDownloadQuality,
            watchedDisplayMode = settings.watchedDisplayMode
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SubscriptionsUiState()
    )

    fun refresh() {
        viewModelScope.launch {
            isRefreshing.value = true
            try {
                channelRepository.refreshAllSubscriptions()
                    .onFailure {
                        statusMessage.value = it.localizedMessage ?: "Ошибка обновления подписок"
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                statusMessage.value = e.localizedMessage ?: "Ошибка обновления подписок"
            } finally {
                isRefreshing.value = false
            }
        }
    }

    fun importFromText(rawText: String) {
        if (rawText.isBlank()) return
        viewModelScope.launch {
            isImporting.value = true
            try {
                val result = importExportUseCase.importFromText(rawText)
                channelRepository.refreshAllSubscriptions()
                statusMessage.value = buildString {
                    append("Импортировано каналов: ${result.importedCount}")
                    if (result.failedUrls.isNotEmpty()) {
                        append(" (не удалось: ${result.failedUrls.size})")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                statusMessage.value = e.localizedMessage ?: "Не удалось импортировать подписки"
            } finally {
                isImporting.value = false
            }
        }
    }

    fun buildExportCsv(): String =
        importExportUseCase.exportToTakeoutCsv(uiState.value.channels)

    fun clearStatusMessage() {
        statusMessage.value = null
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

    fun toggleChannelNotifications(channelId: String, channelName: String) {
        launchSafe {
            val enabled = channelRepository.toggleNotifications(channelId)
            statusMessage.value = if (enabled) {
                "Уведомления для «$channelName» включены"
            } else {
                "Уведомления для «$channelName» отключены"
            }
        }
    }

    private inline fun launchSafe(crossinline block: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { block() }.onFailure {
                if (it is CancellationException) throw it
            }
        }
    }
}
