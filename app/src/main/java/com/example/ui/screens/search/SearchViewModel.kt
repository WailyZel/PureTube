package com.example.ui.screens.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.domain.model.AppSettings
import com.example.domain.model.ChannelItem
import com.example.domain.model.SearchDateFilter
import com.example.domain.model.SearchDurationFilter
import com.example.domain.model.SearchFilter
import com.example.domain.model.SearchResultItem
import com.example.domain.model.SearchSortBy
import com.example.domain.model.SearchType
import com.example.domain.model.UserPlaylist
import com.example.domain.model.VideoItem
import com.example.domain.model.VideoQualityPreference
import com.example.domain.model.WatchedDisplayMode
import com.example.domain.repository.ChannelRepository
import com.example.domain.repository.DownloadRepository
import com.example.domain.repository.LibraryRepository
import com.example.domain.repository.SearchRepository
import com.example.domain.repository.SettingsRepository
import com.example.domain.repository.VideoRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SearchUiState(
    val query: String = "",
    val isSearchActive: Boolean = false,
    val filter: SearchFilter = SearchFilter(),
    val suggestions: List<String> = emptyList(),
    val searchHistory: List<String> = emptyList(),
    val results: List<SearchResultItem> = emptyList(),
    val nextPageToken: String? = null,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val errorMessage: String? = null,
    val playlists: List<UserPlaylist> = emptyList(),
    val defaultDownloadQuality: VideoQualityPreference = VideoQualityPreference.Q720P,
    val watchedDisplayMode: WatchedDisplayMode = WatchedDisplayMode.DIM_AND_BADGE
)

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val searchRepository: SearchRepository,
    private val channelRepository: ChannelRepository,
    private val videoRepository: VideoRepository,
    private val libraryRepository: LibraryRepository,
    private val downloadRepository: DownloadRepository,
    settingsRepository: SettingsRepository
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val isSearchActive = MutableStateFlow(false)
    private val filter = MutableStateFlow(SearchFilter())
    private val suggestions = MutableStateFlow<List<String>>(emptyList())
    private val results = MutableStateFlow<List<SearchResultItem>>(emptyList())
    private val nextPageToken = MutableStateFlow<String?>(null)
    private val isLoading = MutableStateFlow(false)
    private val isLoadingMore = MutableStateFlow(false)
    private val errorMessage = MutableStateFlow<String?>(null)

    private var suggestionJob: Job? = null

    val uiState: StateFlow<SearchUiState> = combine(
        query,
        isSearchActive,
        filter,
        suggestions,
        searchRepository.observeSearchHistory().catch {
            if (it is CancellationException) throw it
            emit(emptyList())
        },
        results,
        nextPageToken,
        isLoading,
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
        val settings = args[11] as AppSettings
        SearchUiState(
            query = args[0] as String,
            isSearchActive = args[1] as Boolean,
            filter = args[2] as SearchFilter,
            suggestions = args[3] as List<String>,
            searchHistory = args[4] as List<String>,
            results = args[5] as List<SearchResultItem>,
            nextPageToken = args[6] as String?,
            isLoading = args[7] as Boolean,
            isLoadingMore = args[8] as Boolean,
            errorMessage = args[9] as String?,
            playlists = args[10] as List<UserPlaylist>,
            defaultDownloadQuality = settings.defaultDownloadQuality,
            watchedDisplayMode = settings.watchedDisplayMode
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SearchUiState()
    )

    fun onQueryChanged(newQuery: String) {
        query.value = newQuery
        isSearchActive.value = false
        suggestionJob?.cancel()
        if (newQuery.isBlank()) {
            suggestions.value = emptyList()
            return
        }
        suggestionJob = viewModelScope.launch {
            delay(250)
            runCatching {
                suggestions.value = searchRepository.getSuggestions(newQuery)
            }.onFailure {
                if (it is CancellationException) throw it
            }
        }
    }

    fun submitSearch(overrideQuery: String? = null) {
        val q = (overrideQuery ?: query.value).trim()
        if (q.isEmpty()) return
        query.value = q
        isSearchActive.value = true
        suggestions.value = emptyList()

        viewModelScope.launch {
            isLoading.value = true
            errorMessage.value = null
            try {
                searchRepository.saveSearchQuery(q)
                searchRepository.search(q, filter.value, null)
                    .onSuccess { page ->
                        results.value = page.items
                        nextPageToken.value = page.nextPageToken
                    }
                    .onFailure { e ->
                        errorMessage.value = e.localizedMessage ?: "Ошибка поиска"
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                errorMessage.value = e.localizedMessage ?: "Ошибка поиска"
            } finally {
                isLoading.value = false
            }
        }
    }

    fun loadMore() {
        val token = nextPageToken.value ?: return
        if (isLoadingMore.value || isLoading.value) return
        viewModelScope.launch {
            isLoadingMore.value = true
            try {
                searchRepository.search(query.value, filter.value, token)
                    .onSuccess { page ->
                        results.value = results.value + page.items
                        nextPageToken.value = page.nextPageToken
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            } finally {
                isLoadingMore.value = false
            }
        }
    }

    fun updateFilter(
        type: SearchType = filter.value.type,
        duration: SearchDurationFilter = filter.value.duration,
        date: SearchDateFilter = filter.value.date,
        sortBy: SearchSortBy = filter.value.sortBy,
        hideShorts: Boolean = filter.value.hideShorts
    ) {
        filter.value = SearchFilter(type, duration, date, sortBy, hideShorts)
        if (query.value.isNotBlank() && isSearchActive.value) {
            submitSearch()
        }
    }

    fun deleteHistoryQuery(q: String) {
        launchSafe { searchRepository.deleteSearchQuery(q) }
    }

    fun clearHistory() {
        launchSafe { searchRepository.clearSearchHistory() }
    }

    fun toggleSubscribe(channel: ChannelItem) {
        launchSafe { channelRepository.toggleSubscribe(channel) }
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
        launchSafe {
            videoRepository.markNotInterested(videoId)
            results.value = results.value.filterNot {
                it is SearchResultItem.Video && it.item.id == videoId
            }
        }
    }

    fun hideChannel(channelId: String, channelName: String) {
        launchSafe {
            videoRepository.hideChannel(channelId, channelName)
            results.value = results.value.filterNot {
                it is SearchResultItem.Video && it.item.channelId == channelId
            }
        }
    }

    fun toggleWatched(video: VideoItem) {
        launchSafe {
            val nextWatched = !(video.isWatched || video.watchedProgress >= 0.05f)
            if (nextWatched) {
                libraryRepository.markAsWatched(video)
            } else {
                libraryRepository.markAsUnwatched(video.id)
            }
            results.value = results.value.map { item ->
                if (item is SearchResultItem.Video && item.item.id == video.id) {
                    SearchResultItem.Video(
                        item.item.copy(
                            isWatched = nextWatched,
                            watchedPositionSec = if (nextWatched) item.item.durationSec.coerceAtLeast(1L) else 0L
                        )
                    )
                } else item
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
