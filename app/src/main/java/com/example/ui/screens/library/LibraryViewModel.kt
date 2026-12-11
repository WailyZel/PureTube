package com.example.ui.screens.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.domain.model.AppSettings
import com.example.domain.model.DownloadItem
import com.example.domain.model.SmartCollectionRule
import com.example.domain.model.SmartCollectionWithVideos
import com.example.domain.model.UserPlaylist
import com.example.domain.model.UserPlaylistWithVideos
import com.example.domain.model.VideoItem
import com.example.domain.model.VideoQualityPreference
import com.example.domain.model.WatchedDisplayMode
import com.example.domain.repository.DownloadRepository
import com.example.domain.repository.LibraryRepository
import com.example.domain.repository.SettingsRepository
import com.example.domain.repository.SmartCollectionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class LibraryTab(val label: String) {
    SMART_COLLECTIONS("Умные коллекции"),
    DOWNLOADS("Скачанные"),
    PLAYLISTS("Сохранённые"),
    WATCH_LATER("Смотреть позже"),
    HISTORY("История")
}

data class LibraryUiState(
    val selectedTab: LibraryTab = LibraryTab.SMART_COLLECTIONS,
    val smartCollections: List<SmartCollectionWithVideos> = emptyList(),
    val activeSmartCollection: SmartCollectionWithVideos? = null,
    val isSyncingSmartCollection: Boolean = false,
    val smartCollectionMessage: String? = null,
    val downloads: List<DownloadItem> = emptyList(),
    val totalDownloadsBytes: Long = 0L,
    val playlists: List<UserPlaylist> = emptyList(),
    val activePlaylistDetail: UserPlaylistWithVideos? = null,
    val watchLaterVideos: List<VideoItem> = emptyList(),
    val historyVideos: List<VideoItem> = emptyList(),
    val watchHistoryEnabled: Boolean = true,
    val defaultDownloadQuality: VideoQualityPreference = VideoQualityPreference.Q720P,
    val watchedDisplayMode: WatchedDisplayMode = WatchedDisplayMode.DIM_AND_BADGE
)

private data class SmartCollectionsSlice(
    val collections: List<SmartCollectionWithVideos>,
    val active: SmartCollectionWithVideos?,
    val isSyncing: Boolean,
    val message: String?
)

private data class MediaLibrarySlice(
    val downloads: List<DownloadItem>,
    val totalBytes: Long,
    val playlists: List<UserPlaylist>,
    val activePlaylist: UserPlaylistWithVideos?,
    val watchLater: List<VideoItem>,
    val history: List<VideoItem>
)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val smartCollectionRepository: SmartCollectionRepository,
    private val downloadRepository: DownloadRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val selectedTab = MutableStateFlow(LibraryTab.SMART_COLLECTIONS)
    private val selectedPlaylistId = MutableStateFlow<Long?>(null)
    private val selectedSmartCollectionId = MutableStateFlow<Long?>(null)
    private val isSyncingSmartCollection = MutableStateFlow(false)
    private val smartCollectionMessage = MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch {
            runCatching { smartCollectionRepository.seedDefaultsIfEmpty() }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val activePlaylistFlow: Flow<UserPlaylistWithVideos?> = selectedPlaylistId
        .flatMapLatest { id ->
            if (id == null) flowOf(null)
            else libraryRepository.observePlaylistWithVideos(id).catch {
                if (it is CancellationException) throw it
                emit(null)
            }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val activeSmartCollectionFlow: Flow<SmartCollectionWithVideos?> = selectedSmartCollectionId
        .flatMapLatest { id ->
            if (id == null) flowOf(null)
            else smartCollectionRepository.observeCollectionWithVideos(id).catch {
                if (it is CancellationException) throw it
                emit(null)
            }
        }

    private val downloadsFlow: Flow<List<DownloadItem>> = downloadRepository.observeDownloads()
        .catch {
            if (it is CancellationException) throw it
            emit(emptyList())
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val totalDownloadsBytesFlow: Flow<Long> = downloadsFlow
        .mapLatest { downloadRepository.getTotalDownloadsSizeBytes() }
        .catch {
            if (it is CancellationException) throw it
            emit(0L)
        }

    private val smartCollectionsSliceFlow: Flow<SmartCollectionsSlice> = combine(
        smartCollectionRepository.observeCollectionsWithVideos().catch {
            if (it is CancellationException) throw it
            emit(emptyList())
        },
        activeSmartCollectionFlow,
        isSyncingSmartCollection,
        smartCollectionMessage
    ) { smartCols, activeSmartCol, syncingSmart, smartMsg ->
        SmartCollectionsSlice(
            collections = smartCols,
            active = activeSmartCol,
            isSyncing = syncingSmart,
            message = smartMsg
        )
    }

    private val mediaSlice1Flow: Flow<Triple<List<DownloadItem>, Long, List<UserPlaylist>>> = combine(
        downloadsFlow,
        totalDownloadsBytesFlow,
        libraryRepository.observePlaylists().catch {
            if (it is CancellationException) throw it
            emit(emptyList())
        }
    ) { downloads, totalBytes, playlists ->
        Triple(downloads, totalBytes, playlists)
    }

    private val mediaSlice2Flow: Flow<Triple<UserPlaylistWithVideos?, List<VideoItem>, List<VideoItem>>> = combine(
        activePlaylistFlow,
        libraryRepository.observeWatchLater().catch {
            if (it is CancellationException) throw it
            emit(emptyList())
        },
        libraryRepository.observeHistory().catch {
            if (it is CancellationException) throw it
            emit(emptyList())
        }
    ) { activePl, watchLater, history ->
        Triple(activePl, watchLater, history)
    }

    private val mediaLibrarySliceFlow: Flow<MediaLibrarySlice> = combine(
        mediaSlice1Flow,
        mediaSlice2Flow
    ) { s1, s2 ->
        MediaLibrarySlice(
            downloads = s1.first,
            totalBytes = s1.second,
            playlists = s1.third,
            activePlaylist = s2.first,
            watchLater = s2.second,
            history = s2.third
        )
    }

    val uiState: StateFlow<LibraryUiState> = combine(
        selectedTab,
        smartCollectionsSliceFlow,
        mediaLibrarySliceFlow,
        settingsRepository.settings.catch {
            if (it is CancellationException) throw it
            emit(AppSettings())
        }
    ) { tab, smartSlice, mediaSlice, settings ->
        LibraryUiState(
            selectedTab = tab,
            smartCollections = smartSlice.collections,
            activeSmartCollection = smartSlice.active,
            isSyncingSmartCollection = smartSlice.isSyncing,
            smartCollectionMessage = smartSlice.message,
            downloads = mediaSlice.downloads,
            totalDownloadsBytes = mediaSlice.totalBytes,
            playlists = mediaSlice.playlists,
            activePlaylistDetail = mediaSlice.activePlaylist,
            watchLaterVideos = mediaSlice.watchLater,
            historyVideos = mediaSlice.history,
            watchHistoryEnabled = settings.watchHistoryEnabled,
            defaultDownloadQuality = settings.defaultDownloadQuality,
            watchedDisplayMode = settings.watchedDisplayMode
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = LibraryUiState()
    )

    fun selectTab(tab: LibraryTab) {
        selectedTab.value = tab
    }

    fun openSmartCollection(id: Long) {
        selectedSmartCollectionId.value = id
    }

    fun closeSmartCollection() {
        selectedSmartCollectionId.value = null
    }

    fun saveSmartCollection(rule: SmartCollectionRule) {
        viewModelScope.launch {
            try {
                if (rule.id == 0L) {
                    val createdId = smartCollectionRepository.createCollection(rule)
                    if (rule.keywords.isNotEmpty() || rule.channelFilter.isNotBlank()) {
                        isSyncingSmartCollection.value = true
                        smartCollectionRepository.syncCollectionFromYouTube(createdId)
                    }
                } else {
                    smartCollectionRepository.updateCollection(rule)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                smartCollectionMessage.value = e.localizedMessage ?: "Не удалось сохранить коллекцию"
            } finally {
                isSyncingSmartCollection.value = false
            }
        }
    }

    fun deleteSmartCollection(id: Long) {
        viewModelScope.launch {
            if (selectedSmartCollectionId.value == id) {
                selectedSmartCollectionId.value = null
            }
            runCatching { smartCollectionRepository.deleteCollection(id) }
                .onFailure { if (it is CancellationException) throw it }
        }
    }

    fun syncSmartCollection(id: Long) {
        viewModelScope.launch {
            isSyncingSmartCollection.value = true
            try {
                smartCollectionRepository.syncCollectionFromYouTube(id)
                    .onSuccess { count ->
                        smartCollectionMessage.value = if (count > 0) {
                            "Добавлено видео из YouTube: $count"
                        } else {
                            "Новых видео по заданным правилам не найдено"
                        }
                    }
                    .onFailure {
                        smartCollectionMessage.value = it.localizedMessage ?: "Не удалось выполнить поиск"
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                smartCollectionMessage.value = e.localizedMessage ?: "Не удалось выполнить поиск"
            } finally {
                isSyncingSmartCollection.value = false
            }
        }
    }

    fun clearSmartCollectionMessage() {
        smartCollectionMessage.value = null
    }

    fun toggleWatched(video: VideoItem) {
        viewModelScope.launch {
            runCatching {
                if (video.isWatched || video.watchedProgress >= 0.05f) {
                    libraryRepository.markAsUnwatched(video.id)
                } else {
                    libraryRepository.markAsWatched(video)
                }
            }
        }
    }

    fun pauseDownload(videoId: String) {
        viewModelScope.launch { runCatching { downloadRepository.pauseDownload(videoId) } }
    }

    fun resumeDownload(videoId: String) {
        viewModelScope.launch { runCatching { downloadRepository.resumeDownload(videoId) } }
    }

    fun deleteDownload(videoId: String) {
        viewModelScope.launch { runCatching { downloadRepository.cancelOrDeleteDownload(videoId) } }
    }

    fun openPlaylist(playlistId: Long) {
        selectedPlaylistId.value = playlistId
    }

    fun closePlaylist() {
        selectedPlaylistId.value = null
    }

    fun createPlaylist(title: String) {
        if (title.isBlank()) return
        viewModelScope.launch { runCatching { libraryRepository.createPlaylist(title) } }
    }

    fun renamePlaylist(playlistId: Long, newTitle: String) {
        if (newTitle.isBlank()) return
        viewModelScope.launch { runCatching { libraryRepository.renamePlaylist(playlistId, newTitle) } }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            if (selectedPlaylistId.value == playlistId) selectedPlaylistId.value = null
            runCatching { libraryRepository.deletePlaylist(playlistId) }
        }
    }

    fun removeVideoFromPlaylist(playlistId: Long, videoId: String) {
        viewModelScope.launch { runCatching { libraryRepository.removeVideoFromPlaylist(playlistId, videoId) } }
    }

    fun reorderPlaylist(playlistId: Long, orderedIds: List<String>) {
        viewModelScope.launch { runCatching { libraryRepository.reorderPlaylistVideos(playlistId, orderedIds) } }
    }

    fun removeFromWatchLater(videoId: String) {
        viewModelScope.launch { runCatching { libraryRepository.removeFromWatchLater(videoId) } }
    }

    fun toggleWatchLater(video: VideoItem) {
        viewModelScope.launch { runCatching { libraryRepository.toggleWatchLater(video) } }
    }

    fun addToPlaylist(playlistId: Long, video: VideoItem) {
        viewModelScope.launch { runCatching { libraryRepository.addVideoToPlaylist(playlistId, video) } }
    }

    fun createPlaylistAndAdd(title: String, video: VideoItem) {
        viewModelScope.launch {
            runCatching {
                val id = libraryRepository.createPlaylist(title)
                libraryRepository.addVideoToPlaylist(id, video)
            }
        }
    }

    fun startDownload(video: VideoItem, quality: VideoQualityPreference) {
        viewModelScope.launch { runCatching { downloadRepository.startDownload(video, quality) } }
    }

    fun clearHistory() {
        viewModelScope.launch { runCatching { libraryRepository.clearHistory() } }
    }

    fun setWatchHistoryEnabled(enabled: Boolean) {
        viewModelScope.launch { runCatching { settingsRepository.setWatchHistoryEnabled(enabled) } }
    }
}
