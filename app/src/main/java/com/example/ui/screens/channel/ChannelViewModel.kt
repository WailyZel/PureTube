package com.example.ui.screens.channel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.domain.model.AppSettings
import com.example.domain.model.ChannelItem
import com.example.domain.model.RemotePlaylistItem
import com.example.domain.model.UserPlaylist
import com.example.domain.model.VideoItem
import com.example.domain.model.VideoQualityPreference
import com.example.domain.model.WatchedDisplayMode
import com.example.domain.repository.ChannelRepository
import com.example.domain.repository.DownloadRepository
import com.example.domain.repository.LibraryRepository
import com.example.domain.repository.SettingsRepository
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

enum class ChannelContentTab(val label: String) {
    VIDEOS("Видео"),
    PLAYLISTS("Плейлисты"),
    COURSES("Курсы"),
    PODCASTS("Подкасты"),
    LIVESTREAMS("Трансляции")
}

data class ChannelUiState(
    val channel: ChannelItem? = null,
    val videos: List<VideoItem> = emptyList(),
    val playlists: List<RemotePlaylistItem> = emptyList(),
    val courses: List<RemotePlaylistItem> = emptyList(),
    val podcasts: List<RemotePlaylistItem> = emptyList(),
    val livestreams: List<VideoItem> = emptyList(),
    val selectedTab: ChannelContentTab = ChannelContentTab.VIDEOS,
    val nextPageToken: String? = null,
    val isLoading: Boolean = true,
    val isLoadingMore: Boolean = false,
    val errorMessage: String? = null,
    val openedRemotePlaylist: RemotePlaylistItem? = null,
    val openedRemotePlaylistVideos: List<VideoItem> = emptyList(),
    val isPlaylistLoading: Boolean = false,
    val userPlaylists: List<UserPlaylist> = emptyList(),
    val defaultDownloadQuality: VideoQualityPreference = VideoQualityPreference.Q720P,
    val watchedDisplayMode: WatchedDisplayMode = WatchedDisplayMode.DIM_AND_BADGE
) {
    val availableTabs: List<ChannelContentTab>
        get() = buildList {
            add(ChannelContentTab.VIDEOS)
            add(ChannelContentTab.PLAYLISTS)
            if (courses.isNotEmpty()) add(ChannelContentTab.COURSES)
            if (podcasts.isNotEmpty()) add(ChannelContentTab.PODCASTS)
            if (livestreams.isNotEmpty()) add(ChannelContentTab.LIVESTREAMS)
        }
}

@HiltViewModel
class ChannelViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val channelRepository: ChannelRepository,
    private val libraryRepository: LibraryRepository,
    private val downloadRepository: DownloadRepository,
    settingsRepository: SettingsRepository
) : ViewModel() {

    private val channelId: String = checkNotNull(savedStateHandle["channelId"])

    private val localState = MutableStateFlow(ChannelUiState())

    val uiState: StateFlow<ChannelUiState> = combine(
        localState,
        libraryRepository.observePlaylists().catch {
            if (it is CancellationException) throw it
            emit(emptyList())
        },
        settingsRepository.settings.catch {
            if (it is CancellationException) throw it
            emit(AppSettings())
        }
    ) { state, userPlaylists, settings ->
        state.copy(
            userPlaylists = userPlaylists,
            defaultDownloadQuality = settings.defaultDownloadQuality,
            watchedDisplayMode = settings.watchedDisplayMode
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ChannelUiState()
    )

    init {
        loadChannel()
    }

    fun loadChannel() {
        viewModelScope.launch {
            localState.value = localState.value.copy(isLoading = true, errorMessage = null)
            try {
                channelRepository.getChannelDetails(channelId)
                    .onSuccess { details ->
                        localState.value = localState.value.copy(
                            channel = details.channel,
                            videos = details.videos.items,
                            playlists = details.playlists,
                            courses = details.courses,
                            podcasts = details.podcasts,
                            livestreams = details.livestreams,
                            nextPageToken = details.videos.nextPageToken,
                            isLoading = false
                        )
                    }
                    .onFailure { e ->
                        localState.value = localState.value.copy(
                            isLoading = false,
                            errorMessage = e.localizedMessage ?: "Не удалось загрузить канал"
                        )
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                localState.value = localState.value.copy(
                    isLoading = false,
                    errorMessage = e.localizedMessage ?: "Не удалось загрузить канал"
                )
            }
        }
    }

    fun selectTab(tab: ChannelContentTab) {
        localState.value = localState.value.copy(selectedTab = tab)
    }

    fun loadMoreVideos() {
        val token = localState.value.nextPageToken ?: return
        val chUrl = localState.value.channel?.url?.ifBlank { channelId } ?: channelId
        if (localState.value.isLoadingMore) return

        viewModelScope.launch {
            localState.value = localState.value.copy(isLoadingMore = true)
            try {
                channelRepository.loadMoreChannelVideos(chUrl, token)
                    .onSuccess { page ->
                        localState.value = localState.value.copy(
                            videos = (localState.value.videos + page.items).distinctBy { it.id },
                            nextPageToken = page.nextPageToken,
                            isLoadingMore = false
                        )
                    }
                    .onFailure {
                        localState.value = localState.value.copy(isLoadingMore = false)
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                localState.value = localState.value.copy(isLoadingMore = false)
            }
        }
    }

    fun toggleSubscribe() {
        val channel = localState.value.channel ?: return
        launchSafe {
            val subscribed = channelRepository.toggleSubscribe(channel)
            localState.value = localState.value.copy(
                channel = channel.copy(
                    isSubscribed = subscribed,
                    notificationsEnabled = if (subscribed) channel.notificationsEnabled else false
                )
            )
        }
    }

    fun toggleNotifications() {
        val channel = localState.value.channel ?: return
        if (!channel.isSubscribed) return
        launchSafe {
            val enabled = channelRepository.toggleNotifications(channel.id)
            localState.value = localState.value.copy(
                channel = channel.copy(notificationsEnabled = enabled)
            )
        }
    }

    fun openRemotePlaylist(playlist: RemotePlaylistItem) {
        localState.value = localState.value.copy(
            openedRemotePlaylist = playlist,
            openedRemotePlaylistVideos = emptyList(),
            isPlaylistLoading = true
        )
        viewModelScope.launch {
            try {
                val videos = channelRepository.getPlaylistVideos(playlist.url).getOrDefault(emptyList())
                localState.value = localState.value.copy(
                    openedRemotePlaylistVideos = videos,
                    isPlaylistLoading = false
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                localState.value = localState.value.copy(isPlaylistLoading = false)
            }
        }
    }

    fun closeRemotePlaylist() {
        localState.value = localState.value.copy(
            openedRemotePlaylist = null,
            openedRemotePlaylistVideos = emptyList()
        )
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

    fun toggleWatched(video: VideoItem) {
        launchSafe {
            val nextWatched = !(video.isWatched || video.watchedProgress >= 0.05f)
            if (nextWatched) {
                libraryRepository.markAsWatched(video)
            } else {
                libraryRepository.markAsUnwatched(video.id)
            }
            val updateList: (List<VideoItem>) -> List<VideoItem> = { list ->
                list.map { item ->
                    if (item.id == video.id) {
                        item.copy(
                            isWatched = nextWatched,
                            watchedPositionSec = if (nextWatched) item.durationSec.coerceAtLeast(1L) else 0L
                        )
                    } else item
                }
            }
            localState.value = localState.value.copy(
                videos = updateList(localState.value.videos),
                livestreams = updateList(localState.value.livestreams),
                openedRemotePlaylistVideos = updateList(localState.value.openedRemotePlaylistVideos)
            )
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
