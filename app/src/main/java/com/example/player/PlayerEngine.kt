package com.example.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.SingleSampleMediaSource
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.domain.model.AudioStreamOption
import com.example.domain.model.SubtitleOption
import com.example.domain.model.VideoItem
import com.example.domain.model.VideoStreamOption
import com.google.common.util.concurrent.MoreExecutors
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

data class PlaybackUiSnapshot(
    val currentVideoId: String? = null,
    val currentVideo: VideoItem? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val error: String? = null
)

@Singleton
class PlayerEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient
) {
    private var exoPlayer: ExoPlayer? = null
    private var controllerBound = false

    private val _snapshot = MutableStateFlow(PlaybackUiSnapshot())
    val snapshot: StateFlow<PlaybackUiSnapshot> = _snapshot.asStateFlow()

    private val standardHttpFactory: DefaultHttpDataSource.Factory by lazy {
        DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
    }

    @OptIn(UnstableApi::class)
    private val adaptiveHttpFactory: DataSource.Factory by lazy {
        val chunkedFactory = DataSource.Factory { ChunkedYouTubeDataSource(okHttpClient) }
        val fallbackFactory = standardHttpFactory
        DataSource.Factory {
            val chunked = chunkedFactory.createDataSource()
            val standard = fallbackFactory.createDataSource()
            RoutingHttpDataSource(chunked, standard)
        }
    }

    @OptIn(UnstableApi::class)
    private val dataSourceFactory: DefaultDataSource.Factory by lazy {
        DefaultDataSource.Factory(context, adaptiveHttpFactory)
    }

    @Synchronized
    @OptIn(UnstableApi::class)
    fun getOrCreatePlayer(): ExoPlayer {
        exoPlayer?.let { return it }

        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .setUsage(C.USAGE_MEDIA)
            .build()

        // Fast startup buffering and generous forward buffer to prevent stalls
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                15_000,
                50_000,
                1_200,
                2_500
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val player = ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _snapshot.value = _snapshot.value.copy(
                    isPlaying = isPlaying,
                    isBuffering = player.playbackState == Player.STATE_BUFFERING
                )
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                _snapshot.value = _snapshot.value.copy(
                    isBuffering = playbackState == Player.STATE_BUFFERING,
                    durationMs = player.duration.coerceAtLeast(0L)
                )
            }

            override fun onPlayerError(error: PlaybackException) {
                _snapshot.value = _snapshot.value.copy(
                    isBuffering = false,
                    error = error.localizedMessage ?: "Ошибка воспроизведения"
                )
            }
        })

        exoPlayer = player
        ensureMediaSessionServiceBound()
        return player
    }

    private fun ensureMediaSessionServiceBound() {
        if (controllerBound) return
        if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) return
        controllerBound = true
        runCatching {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            val future = MediaController.Builder(context, token).buildAsync()
            future.addListener(
                { runCatching { future.get() } },
                MoreExecutors.directExecutor()
            )
        }
    }

    @OptIn(UnstableApi::class)
    fun playOfflineFile(
        video: VideoItem,
        filePath: String,
        startPositionSec: Long = 0L
    ) {
        val player = getOrCreatePlayer()
        val uri = if (filePath.startsWith("content://")) {
            Uri.parse(filePath)
        } else {
            Uri.fromFile(File(filePath))
        }
        val mediaItem = buildMediaItem(uri, video)
        _snapshot.value = _snapshot.value.copy(
            currentVideoId = video.id,
            currentVideo = video,
            isBuffering = true,
            error = null
        )
        player.setMediaItem(mediaItem)
        player.prepare()
        if (startPositionSec > 0L) {
            player.seekTo(startPositionSec * 1000L)
        }
        player.playWhenReady = true
    }

    @OptIn(UnstableApi::class)
    fun playStream(
        video: VideoItem,
        videoStream: VideoStreamOption?,
        audioStream: AudioStreamOption?,
        subtitle: SubtitleOption?,
        startPositionMs: Long
    ) {
        val player = getOrCreatePlayer()
        val progressiveFactory = ProgressiveMediaSource.Factory(dataSourceFactory)
        val metadata = buildMediaMetadata(video)

        val primarySource = when {
            videoStream == null && audioStream != null -> {
                val item = MediaItem.Builder()
                    .setUri(audioStream.url)
                    .setMediaMetadata(metadata)
                    .build()
                progressiveFactory.createMediaSource(item)
            }
            videoStream != null && videoStream.isVideoOnly && audioStream != null -> {
                val vItem = MediaItem.Builder()
                    .setUri(videoStream.url)
                    .setMediaMetadata(metadata)
                    .build()
                val aItem = MediaItem.Builder()
                    .setUri(audioStream.url)
                    .build()
                MergingMediaSource(
                    progressiveFactory.createMediaSource(vItem),
                    progressiveFactory.createMediaSource(aItem)
                )
            }
            videoStream != null -> {
                val item = MediaItem.Builder()
                    .setUri(videoStream.url)
                    .setMediaMetadata(metadata)
                    .build()
                progressiveFactory.createMediaSource(item)
            }
            else -> return
        }

        val finalSource = if (subtitle != null) {
            val subMime = when {
                subtitle.mimeType.contains("vtt", true) -> MimeTypes.TEXT_VTT
                subtitle.mimeType.contains("ttml", true) -> MimeTypes.APPLICATION_TTML
                else -> MimeTypes.APPLICATION_SUBRIP
            }
            val subConfig = MediaItem.SubtitleConfiguration.Builder(Uri.parse(subtitle.url))
                .setMimeType(subMime)
                .setLanguage(subtitle.languageCode)
                .setLabel(subtitle.displayName)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            val subSource = SingleSampleMediaSource.Factory(dataSourceFactory)
                .createMediaSource(subConfig, C.TIME_UNSET)
            MergingMediaSource(primarySource, subSource)
        } else {
            primarySource
        }

        _snapshot.value = _snapshot.value.copy(
            currentVideoId = video.id,
            currentVideo = video,
            isBuffering = true,
            error = null
        )
        player.setMediaSource(finalSource)
        player.prepare()
        if (startPositionMs > 0L) {
            player.seekTo(startPositionMs)
        }
        player.playWhenReady = true
    }

    fun refreshProgress() {
        val player = exoPlayer ?: return
        _snapshot.value = _snapshot.value.copy(
            currentPositionMs = player.currentPosition.coerceAtLeast(0L),
            durationMs = player.duration.coerceAtLeast(0L),
            isPlaying = player.isPlaying,
            isBuffering = player.playbackState == Player.STATE_BUFFERING
        )
    }

    fun togglePlayPause() {
        val player = exoPlayer ?: return
        if (player.isPlaying) player.pause() else player.play()
    }

    fun seekBy(deltaMs: Long) {
        val player = exoPlayer ?: return
        val max = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        val target = (player.currentPosition + deltaMs).coerceIn(0L, max)
        player.seekTo(target)
        refreshProgress()
    }

    fun seekTo(positionMs: Long) {
        val player = exoPlayer ?: return
        player.seekTo(positionMs.coerceAtLeast(0L))
        refreshProgress()
    }

    fun setPlaybackSpeed(speed: Float) {
        val player = exoPlayer ?: return
        player.setPlaybackSpeed(speed)
        _snapshot.value = _snapshot.value.copy(playbackSpeed = speed)
    }

    fun stopPlayback() {
        exoPlayer?.apply {
            stop()
            clearMediaItems()
        }
        _snapshot.value = PlaybackUiSnapshot()
    }

    private fun buildMediaItem(uri: Uri, video: VideoItem): MediaItem =
        MediaItem.Builder()
            .setUri(uri)
            .setMediaMetadata(buildMediaMetadata(video))
            .build()

    private fun buildMediaMetadata(video: VideoItem): MediaMetadata =
        MediaMetadata.Builder()
            .setTitle(video.title)
            .setArtist(video.channelName)
            .setArtworkUri(video.thumbnailUrl.takeIf { it.isNotBlank() }?.let(Uri::parse))
            .build()

    companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"
        private const val YOUTUBE_CHUNK_SIZE_BYTES = 1_572_864L // 1.5 MB per Range chunk
    }

    /**
     * Routes googlevideo.com progressive streams to [ChunkedYouTubeDataSource] to bypass
     * YouTube CDN throttling; delegates subtitles and other HTTP URLs to [DefaultHttpDataSource].
     */
    @OptIn(UnstableApi::class)
    private class RoutingHttpDataSource(
        private val chunkedSource: DataSource,
        private val standardSource: DataSource
    ) : DataSource {
        private var active: DataSource = standardSource

        override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
            chunkedSource.addTransferListener(transferListener)
            standardSource.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val host = dataSpec.uri.host.orEmpty()
            active = if (host.contains("googlevideo.com", ignoreCase = true)) {
                chunkedSource
            } else {
                standardSource
            }
            return active.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            active.read(buffer, offset, length)

        override fun getUri(): Uri? = active.uri

        override fun getResponseHeaders(): MutableMap<String, MutableList<String>> =
            active.responseHeaders

        override fun close() {
            active.close()
        }
    }

    /**
     * Requests bounded 1.5 MB byte-range chunks from googlevideo.com so YouTube CDN
     * serves each segment at full wire speed instead of throttling unbounded GET streams.
     */
    @OptIn(UnstableApi::class)
    private class ChunkedYouTubeDataSource(
        private val okHttpClient: OkHttpClient
    ) : BaseDataSource(/* isNetwork = */ true) {

        private var activeDataSpec: DataSpec? = null
        private var opened = false
        private var currentResponse: Response? = null
        private var currentStream: InputStream? = null

        private var currentPosition = 0L
        private var requestedBytesRemaining = C.LENGTH_UNSET.toLong()
        private var chunkBytesRemaining = 0L
        private var resolvedTotalLength = C.LENGTH_UNSET.toLong()
        private var serverIgnoredRanges = false

        override fun open(dataSpec: DataSpec): Long {
            activeDataSpec = dataSpec
            currentPosition = dataSpec.position
            requestedBytesRemaining = dataSpec.length
            resolvedTotalLength = C.LENGTH_UNSET.toLong()
            serverIgnoredRanges = false
            chunkBytesRemaining = 0L

            transferInitializing(dataSpec)
            val hasData = openNextChunk(dataSpec)
            opened = true
            transferStarted(dataSpec)

            if (!hasData) {
                return 0L
            }
            return if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                dataSpec.length
            } else if (resolvedTotalLength != C.LENGTH_UNSET.toLong()) {
                (resolvedTotalLength - currentPosition).coerceAtLeast(0L)
            } else {
                C.LENGTH_UNSET.toLong()
            }
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (requestedBytesRemaining == 0L) return C.RESULT_END_OF_INPUT
            val spec = activeDataSpec ?: return C.RESULT_END_OF_INPUT

            while (true) {
                if (currentStream == null || (!serverIgnoredRanges && chunkBytesRemaining <= 0L)) {
                    if (serverIgnoredRanges) return C.RESULT_END_OF_INPUT
                    if (resolvedTotalLength != C.LENGTH_UNSET.toLong() && currentPosition >= resolvedTotalLength) {
                        return C.RESULT_END_OF_INPUT
                    }
                    if (!openNextChunk(spec)) {
                        return C.RESULT_END_OF_INPUT
                    }
                }

                val stream = currentStream ?: return C.RESULT_END_OF_INPUT
                val toRead = if (!serverIgnoredRanges && chunkBytesRemaining > 0L) {
                    minOf(length.toLong(), chunkBytesRemaining).toInt()
                } else {
                    length
                }

                val bytesRead = stream.read(buffer, offset, toRead)
                if (bytesRead == -1) {
                    closeCurrentChunk()
                    if (serverIgnoredRanges) {
                        return C.RESULT_END_OF_INPUT
                    }
                    continue
                }

                currentPosition += bytesRead
                if (!serverIgnoredRanges && chunkBytesRemaining > 0L) {
                    chunkBytesRemaining -= bytesRead
                }
                if (requestedBytesRemaining != C.LENGTH_UNSET.toLong()) {
                    requestedBytesRemaining = (requestedBytesRemaining - bytesRead).coerceAtLeast(0L)
                }
                bytesTransferred(bytesRead)
                return bytesRead
            }
        }

        private fun openNextChunk(dataSpec: DataSpec): Boolean {
            closeCurrentChunk()
            if (requestedBytesRemaining == 0L) return false
            if (resolvedTotalLength != C.LENGTH_UNSET.toLong() && currentPosition >= resolvedTotalLength) {
                return false
            }

            val remainingToEnd = if (resolvedTotalLength != C.LENGTH_UNSET.toLong()) {
                (resolvedTotalLength - currentPosition).coerceAtLeast(0L)
            } else {
                Long.MAX_VALUE
            }
            val requestedCap = if (requestedBytesRemaining != C.LENGTH_UNSET.toLong()) {
                requestedBytesRemaining
            } else {
                Long.MAX_VALUE
            }
            val chunkSize = minOf(YOUTUBE_CHUNK_SIZE_BYTES, remainingToEnd, requestedCap)
            if (chunkSize <= 0L) return false

            val rangeEnd = currentPosition + chunkSize - 1L
            val request = Request.Builder()
                .url(dataSpec.uri.toString())
                .header("User-Agent", USER_AGENT)
                .header("Range", "bytes=$currentPosition-$rangeEnd")
                .build()

            val response = try {
                okHttpClient.newCall(request).execute()
            } catch (e: IOException) {
                throw HttpDataSource.HttpDataSourceException.createForIOException(
                    e,
                    dataSpec,
                    HttpDataSource.HttpDataSourceException.TYPE_OPEN
                )
            }

            if (response.code == 416) {
                response.close()
                return false
            }

            if (!response.isSuccessful) {
                val code = response.code
                response.close()
                throw HttpDataSource.InvalidResponseCodeException(
                    code,
                    response.message,
                    null,
                    emptyMap(),
                    dataSpec,
                    ByteArray(0)
                )
            }

            val body = response.body ?: run {
                response.close()
                return false
            }

            // Extract total media length from Content-Range: bytes start-end/total
            val contentRange = response.header("Content-Range")
            if (contentRange != null) {
                val totalStr = contentRange.substringAfterLast('/', "").trim()
                totalStr.toLongOrNull()?.let { resolvedTotalLength = it }
            }

            serverIgnoredRanges = response.code == 200
            chunkBytesRemaining = if (serverIgnoredRanges) {
                body.contentLength()
            } else {
                body.contentLength().takeIf { it > 0L } ?: chunkSize
            }
            currentResponse = response
            currentStream = body.byteStream()
            return true
        }

        private fun closeCurrentChunk() {
            runCatching { currentStream?.close() }
            runCatching { currentResponse?.close() }
            currentStream = null
            currentResponse = null
            chunkBytesRemaining = 0L
        }

        override fun getUri(): Uri? = activeDataSpec?.uri

        override fun close() {
            closeCurrentChunk()
            activeDataSpec = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }
}
