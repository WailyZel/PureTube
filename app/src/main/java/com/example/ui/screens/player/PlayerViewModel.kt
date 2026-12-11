package com.example.ui.screens.player

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.domain.gateway.SponsorBlockGateway
import com.example.domain.model.AppSettings
import com.example.domain.model.AudioStreamOption
import com.example.domain.model.AudioTrackRole
import com.example.domain.model.DownloadItem
import com.example.domain.model.DownloadStatus
import com.example.domain.model.SponsorSegment
import com.example.domain.model.SubtitleOption
import com.example.domain.model.UserPlaylist
import com.example.domain.model.VideoDetails
import com.example.domain.model.VideoItem
import com.example.domain.model.VideoQualityPreference
import com.example.domain.model.VideoStreamOption
import com.example.domain.repository.ChannelRepository
import com.example.domain.repository.DownloadRepository
import com.example.domain.repository.LibraryRepository
import com.example.domain.repository.SettingsRepository
import com.example.domain.repository.VideoRepository
import com.example.player.PlaybackUiSnapshot
import com.example.player.PlayerEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class PlayerUiState(
    val videoId: String = "",
    val video: VideoItem? = null,
    val details: VideoDetails? = null,
    val isSubscribed: Boolean = false,
    val isInWatchLater: Boolean = false,
    val downloadItem: DownloadItem? = null,
    val isOfflinePlayback: Boolean = false,
    val availableQualities: List<VideoStreamOption> = emptyList(),
    val selectedQuality: VideoStreamOption? = null,
    val availableAudioTracks: List<AudioStreamOption> = emptyList(),
    val selectedAudioTrack: AudioStreamOption? = null,
    val availableSubtitles: List<SubtitleOption> = emptyList(),
    val selectedSubtitle: SubtitleOption? = null,
    val sponsorSegments: List<SponsorSegment> = emptyList(),
    val sponsorSkippedBanner: String? = null,
    val playback: PlaybackUiSnapshot = PlaybackUiSnapshot(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val playlists: List<UserPlaylist> = emptyList(),
    val defaultDownloadQuality: VideoQualityPreference = VideoQualityPreference.Q720P
)

@HiltViewModel
class PlayerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    val playerEngine: PlayerEngine,
    private val videoRepository: VideoRepository,
    private val channelRepository: ChannelRepository,
    private val libraryRepository: LibraryRepository,
    private val downloadRepository: DownloadRepository,
    private val settingsRepository: SettingsRepository,
    private val sponsorBlockGateway: SponsorBlockGateway
) : ViewModel() {

    private var currentVideoId: String = checkNotNull(savedStateHandle["videoId"])

    private val localState = MutableStateFlow(PlayerUiState(videoId = currentVideoId))
    private val skippedSegmentUuids = mutableSetOf<String>()

    val uiState: StateFlow<PlayerUiState> = combine(
        localState,
        playerEngine.snapshot,
        libraryRepository.observeWatchLaterIds().catch {
            if (it is CancellationException) throw it
            emit(emptySet())
        },
        downloadRepository.observeDownloads().catch {
            if (it is CancellationException) throw it
            emit(emptyList())
        },
        libraryRepository.observePlaylists().catch {
            if (it is CancellationException) throw it
            emit(emptyList())
        },
        settingsRepository.settings.catch {
            if (it is CancellationException) throw it
            emit(AppSettings())
        }
    ) { args ->
        val base = args[0] as PlayerUiState
        val playback = args[1] as PlaybackUiSnapshot
        @Suppress("UNCHECKED_CAST")
        val watchLaterIds = args[2] as Set<String>
        @Suppress("UNCHECKED_CAST")
        val downloads = args[3] as List<DownloadItem>
        @Suppress("UNCHECKED_CAST")
        val playlists = args[4] as List<UserPlaylist>
        val settings = args[5] as AppSettings

        base.copy(
            playback = playback,
            isInWatchLater = base.videoId in watchLaterIds,
            downloadItem = downloads.firstOrNull { it.videoId == base.videoId },
            playlists = playlists,
            defaultDownloadQuality = settings.defaultDownloadQuality
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = PlayerUiState(videoId = currentVideoId)
    )

    init {
        loadVideo(currentVideoId)
        startProgressTicker()
    }

    fun switchVideo(videoId: String) {
        if (videoId == currentVideoId && localState.value.video != null) return
        currentVideoId = videoId
        skippedSegmentUuids.clear()
        loadVideo(videoId)
    }

    fun retry() {
        loadVideo(currentVideoId, forceReloadPlayback = true)
    }

    private fun loadVideo(videoId: String, forceReloadPlayback: Boolean = false) {
        viewModelScope.launch {
            val engineSnap = playerEngine.snapshot.value
            val alreadyPlayingThisVideo = !forceReloadPlayback &&
                engineSnap.currentVideoId == videoId &&
                playerEngine.getOrCreatePlayer().mediaItemCount > 0

            localState.value = PlayerUiState(
                videoId = videoId,
                video = if (alreadyPlayingThisVideo) engineSnap.currentVideo else null,
                isLoading = !alreadyPlayingThisVideo
            )

            try {
                val settings = settingsRepository.settings.first()
                val cached = videoRepository.getCachedVideo(videoId)
                val download = downloadRepository.getDownload(videoId)

                val localPath = download?.takeIf { it.status == DownloadStatus.COMPLETED }?.filePath
                val offlineAvailable = localPath != null && (
                    localPath.startsWith("content://") || File(localPath).exists()
                )

                val resolvedVideo = cached ?: engineSnap.currentVideo
                if (offlineAvailable && resolvedVideo != null && localPath != null) {
                    val subscribed = channelRepository.isSubscribed(resolvedVideo.channelId)
                    localState.value = localState.value.copy(
                        video = resolvedVideo,
                        isSubscribed = subscribed,
                        isOfflinePlayback = true,
                        isLoading = false
                    )
                    if (!alreadyPlayingThisVideo) {
                        playerEngine.playOfflineFile(
                            video = resolvedVideo,
                            filePath = localPath,
                            startPositionSec = resolvedVideo.watchedPositionSec
                        )
                    }
                    if (settings.sponsorBlockEnabled) {
                        launch {
                            runCatching { sponsorBlockGateway.getSkipSegments(videoId) }
                                .onSuccess { segments ->
                                    localState.value = localState.value.copy(sponsorSegments = segments)
                                }
                                .onFailure { if (it is CancellationException) throw it }
                        }
                    }
                    return@launch
                }

                if (settings.sponsorBlockEnabled) {
                    launch {
                        runCatching { sponsorBlockGateway.getSkipSegments(videoId) }
                            .onSuccess { segments ->
                                localState.value = localState.value.copy(sponsorSegments = segments)
                            }
                            .onFailure { if (it is CancellationException) throw it }
                    }
                }

                videoRepository.getVideoDetails(videoId)
                    .onSuccess { details ->
                        val subscribed = channelRepository.isSubscribed(details.video.channelId)
                        val allStreams = (details.videoStreams + details.muxedStreams)
                            .distinctBy { "${it.height}_${it.fps}" }
                            .sortedByDescending { it.height }

                        val preferredHeight = settings.defaultPlaybackQuality.targetHeight
                        val initialStream = allStreams
                            .filter { it.height <= preferredHeight }
                            .maxByOrNull { it.height }
                            ?: allStreams.lastOrNull()

                        val audioTracks = deduplicateAudioTracks(details.audioStreams)
                        val bestAudio = selectDefaultAudioTrack(audioTracks, settings.preferOriginalAudio)
                        val resumeSec = cached?.watchedPositionSec ?: 0L

                        localState.value = localState.value.copy(
                            video = details.video,
                            details = details,
                            isSubscribed = subscribed,
                            isOfflinePlayback = false,
                            availableQualities = allStreams,
                            selectedQuality = initialStream,
                            availableAudioTracks = audioTracks,
                            selectedAudioTrack = bestAudio,
                            availableSubtitles = details.subtitles,
                            isLoading = false,
                            errorMessage = null
                        )

                        if (!alreadyPlayingThisVideo) {
                            playerEngine.playStream(
                                video = details.video,
                                videoStream = initialStream,
                                audioStream = bestAudio,
                                subtitle = null,
                                startPositionMs = resumeSec * 1000L
                            )
                        }
                    }
                    .onFailure { e ->
                        if (!alreadyPlayingThisVideo) {
                            localState.value = localState.value.copy(
                                video = cached,
                                isLoading = false,
                                errorMessage = e.localizedMessage ?: "Видео недоступно"
                            )
                        } else {
                            localState.value = localState.value.copy(isLoading = false)
                        }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                localState.value = localState.value.copy(
                    isLoading = false,
                    errorMessage = e.localizedMessage ?: "Ошибка загрузки видео"
                )
            }
        }
    }

    private fun deduplicateAudioTracks(streams: List<AudioStreamOption>): List<AudioStreamOption> {
        if (streams.isEmpty()) return emptyList()
        return streams
            .groupBy { opt ->
                opt.trackId.ifBlank {
                    "${opt.language.orEmpty()}_${opt.trackRole.name}_${opt.trackName}"
                }
            }
            .values
            .mapNotNull { group ->
                group.maxWithOrNull(
                    compareBy<AudioStreamOption> {
                        it.mimeType.contains("mp4", ignoreCase = true) ||
                            it.codec.contains("mp4a", ignoreCase = true)
                    }.thenBy { it.bitrate }
                )
            }
            .sortedWith(
                compareBy<AudioStreamOption> { track ->
                    when (track.trackRole) {
                        AudioTrackRole.ORIGINAL -> 0
                        AudioTrackRole.UNKNOWN -> 1
                        AudioTrackRole.SECONDARY -> 2
                        AudioTrackRole.DUBBED -> 3
                        AudioTrackRole.DESCRIPTIVE -> 4
                    }
                }.thenBy { track ->
                    if (track.language?.startsWith("ru", ignoreCase = true) == true) 0 else 1
                }
            )
    }

    private fun selectDefaultAudioTrack(
        tracks: List<AudioStreamOption>,
        preferOriginal: Boolean
    ): AudioStreamOption? {
        if (tracks.isEmpty()) return null
        if (preferOriginal) {
            return tracks.firstOrNull { it.trackRole == AudioTrackRole.ORIGINAL }
                ?: tracks.firstOrNull { it.trackRole != AudioTrackRole.DUBBED && it.trackRole != AudioTrackRole.DESCRIPTIVE }
                ?: tracks.firstOrNull()
        }
        // When dubbed preference is allowed, prioritize Russian track first, then original
        return tracks.firstOrNull { it.language?.startsWith("ru", ignoreCase = true) == true }
            ?: tracks.firstOrNull { it.trackRole == AudioTrackRole.ORIGINAL }
            ?: tracks.firstOrNull()
    }

    fun selectQuality(option: VideoStreamOption) {
        val details = localState.value.details ?: return
        val currentPos = playerEngine.getOrCreatePlayer().currentPosition
        val audio = localState.value.selectedAudioTrack ?: localState.value.availableAudioTracks.firstOrNull()
        localState.value = localState.value.copy(selectedQuality = option)
        playerEngine.playStream(
            video = details.video,
            videoStream = option,
            audioStream = audio,
            subtitle = localState.value.selectedSubtitle,
            startPositionMs = currentPos
        )
    }

    fun selectAudioTrack(option: AudioStreamOption) {
        val details = localState.value.details ?: return
        val currentPos = playerEngine.getOrCreatePlayer().currentPosition
        localState.value = localState.value.copy(selectedAudioTrack = option)
        playerEngine.playStream(
            video = details.video,
            videoStream = localState.value.selectedQuality,
            audioStream = option,
            subtitle = localState.value.selectedSubtitle,
            startPositionMs = currentPos
        )
    }

    fun selectSubtitle(subtitle: SubtitleOption?) {
        val details = localState.value.details ?: return
        val currentPos = playerEngine.getOrCreatePlayer().currentPosition
        val audio = localState.value.selectedAudioTrack ?: localState.value.availableAudioTracks.firstOrNull()
        localState.value = localState.value.copy(selectedSubtitle = subtitle)
        playerEngine.playStream(
            video = details.video,
            videoStream = localState.value.selectedQuality,
            audioStream = audio,
            subtitle = subtitle,
            startPositionMs = currentPos
        )
    }

    fun setPlaybackSpeed(speed: Float) {
        playerEngine.setPlaybackSpeed(speed)
    }

    fun togglePlayPause() = playerEngine.togglePlayPause()
    fun seekBy(deltaMs: Long) = playerEngine.seekBy(deltaMs)
    fun seekTo(positionMs: Long) = playerEngine.seekTo(positionMs)

    fun toggleSubscribe() {
        val v = localState.value.video ?: return
        if (v.channelId.isBlank()) return
        launchSafe {
            val channel = com.example.domain.model.ChannelItem(
                id = v.channelId,
                name = v.channelName,
                url = v.channelUrl,
                avatarUrl = v.channelAvatarUrl,
                subscriberCount = localState.value.details?.subscriberCount ?: -1L
            )
            val subscribed = channelRepository.toggleSubscribe(channel)
            localState.value = localState.value.copy(isSubscribed = subscribed)
        }
    }

    fun toggleWatchLater() {
        val v = localState.value.video ?: return
        launchSafe { libraryRepository.toggleWatchLater(v) }
    }

    fun addToPlaylist(playlistId: Long) {
        val v = localState.value.video ?: return
        launchSafe { libraryRepository.addVideoToPlaylist(playlistId, v) }
    }

    fun createPlaylistAndAdd(title: String) {
        val v = localState.value.video ?: return
        launchSafe {
            val id = libraryRepository.createPlaylist(title)
            libraryRepository.addVideoToPlaylist(id, v)
        }
    }

    fun startDownload(quality: VideoQualityPreference) {
        val v = localState.value.video ?: return
        launchSafe { downloadRepository.startDownload(v, quality) }
    }

    private inline fun launchSafe(crossinline block: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { block() }.onFailure {
                if (it is CancellationException) throw it
            }
        }
    }

    fun dismissSponsorBanner() {
        localState.value = localState.value.copy(sponsorSkippedBanner = null)
    }

    private fun startProgressTicker() {
        viewModelScope.launch {
            var tickCount = 0
            while (isActive) {
                delay(500)
                playerEngine.refreshProgress()
                val snap = playerEngine.snapshot.value
                val currentSec = snap.currentPositionMs / 1000f

                if (snap.isPlaying) {
                    val segment = localState.value.sponsorSegments.firstOrNull { seg ->
                        seg.uuid !in skippedSegmentUuids &&
                            currentSec >= seg.startSec &&
                            currentSec < seg.endSec - 0.5f
                    }
                    if (segment != null) {
                        skippedSegmentUuids.add(segment.uuid)
                        playerEngine.seekTo((segment.endSec * 1000L).toLong())
                        localState.value = localState.value.copy(
                            sponsorSkippedBanner = "Пропущен сегмент (${segment.category})"
                        )
                    }
                }

                tickCount++
                if (tickCount % 10 == 0 && snap.isPlaying && snap.currentPositionMs > 2000L) {
                    runCatching {
                        val video = localState.value.video
                        val historyEnabled = settingsRepository.settings.first().watchHistoryEnabled
                        if (video != null && historyEnabled) {
                            libraryRepository.recordWatchProgress(video, snap.currentPositionMs / 1000L)
                        }
                    }.onFailure { if (it is CancellationException) throw it }
                }
            }
        }
    }
}
