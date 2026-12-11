package com.example.worker

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.documentfile.provider.DocumentFile
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.example.PureTubeApp
import com.example.R
import com.example.data.local.SettingsDataStore
import com.example.data.local.dao.DownloadDao
import com.example.domain.gateway.YouTubeExtractorGateway
import com.example.domain.model.AudioStreamOption
import com.example.domain.model.AudioTrackRole
import com.example.domain.model.DownloadStatus
import com.example.domain.model.VideoQualityPreference
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@HiltWorker
class VideoDownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val downloadDao: DownloadDao,
    private val extractorGateway: YouTubeExtractorGateway,
    private val okHttpClient: OkHttpClient,
    private val settingsDataStore: SettingsDataStore
) : CoroutineWorker(appContext, workerParams) {

    private val segmentDownloader = ParallelSegmentDownloader(
        okHttpClient = okHttpClient,
        userAgent = USER_AGENT
    )

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val videoId = inputData.getString(KEY_VIDEO_ID) ?: return@withContext Result.failure()
        val qualityName = inputData.getString(KEY_QUALITY_NAME) ?: VideoQualityPreference.Q720P.name
        val quality = runCatching { VideoQualityPreference.valueOf(qualityName) }
            .getOrDefault(VideoQualityPreference.Q720P)

        val entity = downloadDao.getDownload(videoId) ?: return@withContext Result.failure()
        val notificationId = videoId.hashCode()
        val processId = "dl_$videoId"
        val isAudioOnly = quality == VideoQualityPreference.AUDIO_ONLY

        runCatching {
            setForeground(createForegroundInfo(notificationId, entity.title, 0))
        }.onFailure { err ->
            if (err is CancellationException) throw err
        }
        downloadDao.updateProgress(
            videoId = videoId,
            status = DownloadStatus.DOWNLOADING.name,
            progress = 0,
            downloadedBytes = 0L,
            totalBytes = 0L,
            updatedAt = System.currentTimeMillis()
        )

        val downloadsDir = File(applicationContext.filesDir, "downloads").apply { mkdirs() }
        val safeTitle = entity.title.replace(Regex("[^a-zA-Z0-9а-яА-ЯёЁ _-]"), "_").take(50).ifBlank { videoId }
        val extension = if (isAudioOnly) "m4a" else "mp4"
        val tempOutputFile = File(downloadsDir, "${videoId}_$safeTitle.$extension")

        try {
            // 1. Primary fast path: in-process NewPipeExtractor + 8x parallel HTTP/2 segmented download
            //    with simultaneous video+audio download & native MediaMuxer (no Python cold start).
            val fastSuccess = runCatching {
                downloadWithFastParallelOkHttp(
                    videoId = videoId,
                    quality = quality,
                    targetFile = tempOutputFile,
                    notificationId = notificationId,
                    title = entity.title
                )
                tempOutputFile.exists() && tempOutputFile.length() > 0L &&
                    hasValidTracks(tempOutputFile, isAudioOnly)
            }.onFailure { err ->
                if (err is CancellationException) throw err
            }.getOrDefault(false)

            if (isStopped) throw CancellationException("Download stopped")

            // 2. Fallback: yt-dlp with larger HTTP chunks and 8 concurrent fragments
            if (!fastSuccess) {
                if (tempOutputFile.exists()) tempOutputFile.delete()
                ensureYoutubeDlInitialized()
                val videoUrl = "https://www.youtube.com/watch?v=$videoId"
                val h = quality.targetHeight
                val formatSelector = when {
                    isAudioOnly -> "bestaudio[acodec^=mp4a]/bestaudio[ext=m4a]/bestaudio"
                    else ->
                        "bestvideo[height<=${h}][vcodec^=avc1]+bestaudio[acodec^=mp4a]/" +
                            "bestvideo[height<=${h}][ext=mp4][vcodec!^=av01]+bestaudio[ext=m4a]/" +
                            "best[height<=${h}][ext=mp4]/best[ext=mp4]/best"
                }

                val request = YoutubeDLRequest(videoUrl).apply {
                    addOption("--no-mtime")
                    addOption("--no-playlist")
                    addOption("--http-chunk-size", "10M")
                    addOption("--concurrent-fragments", "8")
                    addOption("-N", "8")
                    addOption("--buffer-size", "64K")
                    addOption("--socket-timeout", "15")
                    addOption("--retries", "3")
                    addOption("--fragment-retries", "3")
                    addOption("-f", formatSelector)
                    if (isAudioOnly) {
                        addOption("-x")
                        addOption("--audio-format", "m4a")
                    } else {
                        addOption("--merge-output-format", "mp4")
                    }
                    addOption("-o", tempOutputFile.absolutePath)
                }

                var lastYtPct = -1
                YoutubeDL.getInstance().execute(request, processId) { progress, _, _ ->
                    if (isStopped) {
                        runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }
                        return@execute
                    }
                    val pct = progress.toInt().coerceIn(0, 99)
                    if (pct != lastYtPct) {
                        lastYtPct = pct
                        updateNotification(notificationId, entity.title, pct)
                    }
                }

                if (!tempOutputFile.exists() || tempOutputFile.length() == 0L || !hasValidTracks(tempOutputFile, isAudioOnly)) {
                    throw IllegalStateException("Скачанный файл повреждён или не содержит медиадорожек")
                }
            }

            if (isStopped) throw CancellationException("Download stopped")

            val finalSize = tempOutputFile.length()
            val finalLocation = exportToCustomFolderIfNeeded(tempOutputFile, safeTitle, extension)

            downloadDao.markCompleted(
                videoId = videoId,
                filePath = finalLocation,
                fileSize = finalSize,
                updatedAt = System.currentTimeMillis()
            )
            showCompletedNotification(notificationId, entity.title)
            Result.success()
        } catch (ce: CancellationException) {
            runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }
            throw ce
        } catch (e: Exception) {
            if (!isStopped) {
                downloadDao.updateProgress(
                    videoId = videoId,
                    status = DownloadStatus.FAILED.name,
                    progress = 0,
                    downloadedBytes = 0L,
                    totalBytes = 0L,
                    updatedAt = System.currentTimeMillis(),
                    errorMessage = e.localizedMessage ?: "Ошибка скачивания"
                )
            }
            Result.failure()
        }
    }

    private suspend fun downloadWithFastParallelOkHttp(
        videoId: String,
        quality: VideoQualityPreference,
        targetFile: File,
        notificationId: Int,
        title: String
    ) {
        val details = extractorGateway.getVideoDetails(videoId).getOrThrow()
        val preferOriginal = settingsDataStore.settings.first().preferOriginalAudio
        val selectedAudio = pickPreferredAudio(details.audioStreams, preferOriginal)

        if (quality == VideoQualityPreference.AUDIO_ONLY) {
            val audioUrl = selectedAudio?.url
                ?: details.muxedStreams.firstOrNull()?.url
                ?: throw IllegalStateException("Нет доступного аудиопотока")
            val lastPct = AtomicInteger(-1)
            val lastDbReportMs = AtomicLong(0L)
            segmentDownloader.downloadToFile(
                url = audioUrl,
                destFile = targetFile,
                isCancelled = { isStopped }
            ) { downloaded, total ->
                val pct = ((downloaded * 100L) / total.coerceAtLeast(1L)).toInt().coerceIn(0, 99)
                val now = System.currentTimeMillis()
                val prevMs = lastDbReportMs.get()
                if (pct != lastPct.get() && (now - prevMs >= DB_REPORT_THROTTLE_MS || downloaded >= total) && lastDbReportMs.compareAndSet(prevMs, now)) {
                    lastPct.set(pct)
                    reportProgress(videoId, notificationId, title, pct, downloaded, total)
                }
            }
            return
        }

        val h = quality.targetHeight
        val videoCandidates = details.videoStreams.filter {
            it.mimeType.contains("mp4", ignoreCase = true) ||
                it.codec.contains("avc", ignoreCase = true)
        }
        val selectedVideo = videoCandidates
            .filter { it.height <= h }
            .maxByOrNull { it.height }
            ?: videoCandidates.minByOrNull { it.height }

        if (selectedVideo != null && selectedAudio != null &&
            (selectedAudio.mimeType.contains("mp4", ignoreCase = true) ||
                selectedAudio.codec.contains("mp4a", ignoreCase = true))
        ) {
            val tempVideo = File(targetFile.parentFile, "${videoId}_v.tmp")
            val tempAudio = File(targetFile.parentFile, "${videoId}_a.tmp")
            try {
                val videoDown = AtomicLong(0L)
                val videoTotal = AtomicLong(0L)
                val audioDown = AtomicLong(0L)
                val audioTotal = AtomicLong(0L)
                val lastPct = AtomicInteger(-1)
                val lastDbReportMs = AtomicLong(0L)

                suspend fun publishCombinedProgress() {
                    val vT = videoTotal.get()
                    val aT = audioTotal.get()
                    val total = (vT + aT).coerceAtLeast(1L)
                    val down = videoDown.get() + audioDown.get()
                    val pct = ((down * 95L) / total).toInt().coerceIn(0, 95)
                    val now = System.currentTimeMillis()
                    val prevMs = lastDbReportMs.get()
                    if (pct != lastPct.get() && (now - prevMs >= DB_REPORT_THROTTLE_MS || down >= total) && lastDbReportMs.compareAndSet(prevMs, now)) {
                        lastPct.set(pct)
                        reportProgress(videoId, notificationId, title, pct, down, total)
                    }
                }

                coroutineScope {
                    val vJob = async(Dispatchers.IO) {
                        segmentDownloader.downloadToFile(
                            url = selectedVideo.url,
                            destFile = tempVideo,
                            isCancelled = { isStopped }
                        ) { d, t ->
                            videoDown.set(d)
                            videoTotal.set(t)
                            publishCombinedProgress()
                        }
                    }
                    val aJob = async(Dispatchers.IO) {
                        segmentDownloader.downloadToFile(
                            url = selectedAudio.url,
                            destFile = tempAudio,
                            isCancelled = { isStopped }
                        ) { d, t ->
                            audioDown.set(d)
                            audioTotal.set(t)
                            publishCombinedProgress()
                        }
                    }
                    awaitAll(vJob, aJob)
                }

                val combinedBytes = tempVideo.length() + tempAudio.length()
                reportProgress(videoId, notificationId, title, 96, combinedBytes, combinedBytes)
                muxVideoAndAudio(tempVideo, tempAudio, targetFile)
                if (targetFile.exists() && targetFile.length() > 0L && hasValidTracks(targetFile, audioOnly = false)) {
                    return
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                if (targetFile.exists()) targetFile.delete()
            } finally {
                tempVideo.delete()
                tempAudio.delete()
            }
        }

        // Fallback to muxed MP4 stream via parallel segment downloader
        val muxed = details.muxedStreams
            .filter { it.mimeType.contains("mp4", ignoreCase = true) && it.height <= h }
            .maxByOrNull { it.height }
            ?: details.muxedStreams.maxByOrNull { it.height }
            ?: throw IllegalStateException("Нет доступных потоков для скачивания")

        val lastPct = AtomicInteger(-1)
        val lastDbReportMs = AtomicLong(0L)
        segmentDownloader.downloadToFile(
            url = muxed.url,
            destFile = targetFile,
            isCancelled = { isStopped }
        ) { downloaded, total ->
            val pct = ((downloaded * 100L) / total.coerceAtLeast(1L)).toInt().coerceIn(0, 99)
            val now = System.currentTimeMillis()
            val prevMs = lastDbReportMs.get()
            if (pct != lastPct.get() && (now - prevMs >= DB_REPORT_THROTTLE_MS || downloaded >= total) && lastDbReportMs.compareAndSet(prevMs, now)) {
                lastPct.set(pct)
                reportProgress(videoId, notificationId, title, pct, downloaded, total)
            }
        }
    }

    private fun pickPreferredAudio(
        streams: List<AudioStreamOption>,
        preferOriginal: Boolean
    ): AudioStreamOption? {
        if (streams.isEmpty()) return null
        return streams.sortedWith(
            compareByDescending<AudioStreamOption> {
                if (preferOriginal) {
                    when (it.trackRole) {
                        AudioTrackRole.ORIGINAL -> 3
                        AudioTrackRole.UNKNOWN -> 2
                        AudioTrackRole.SECONDARY -> 1
                        AudioTrackRole.DUBBED, AudioTrackRole.DESCRIPTIVE -> 0
                    }
                } else {
                    if (it.language?.startsWith("ru", ignoreCase = true) == true) 4
                    else if (it.trackRole == AudioTrackRole.ORIGINAL) 3
                    else 1
                }
            }
                .thenByDescending {
                    it.mimeType.contains("mp4", ignoreCase = true) ||
                        it.codec.contains("mp4a", ignoreCase = true)
                }
                .thenByDescending { it.bitrate }
        ).firstOrNull()
    }

    private suspend fun reportProgress(
        videoId: String,
        notificationId: Int,
        title: String,
        pct: Int,
        downloaded: Long,
        total: Long
    ) {
        updateNotification(notificationId, title, pct)
        downloadDao.updateProgress(
            videoId = videoId,
            status = DownloadStatus.DOWNLOADING.name,
            progress = pct,
            downloadedBytes = downloaded,
            totalBytes = total,
            updatedAt = System.currentTimeMillis()
        )
    }

    private fun muxVideoAndAudio(videoFile: File, audioFile: File, outputFile: File) {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null

        try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            audioExtractor.setDataSource(audioFile.absolutePath)

            val videoTrackIdx = (0 until videoExtractor.trackCount).firstOrNull { i ->
                videoExtractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
                    ?.startsWith("video/") == true
            } ?: throw IllegalStateException("Видеодорожка не найдена")

            val audioTrackIdx = (0 until audioExtractor.trackCount).firstOrNull { i ->
                audioExtractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
                    ?.startsWith("audio/") == true
            } ?: throw IllegalStateException("Аудиодорожка не найдена")

            videoExtractor.selectTrack(videoTrackIdx)
            audioExtractor.selectTrack(audioTrackIdx)

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val muxVideoTrack = muxer.addTrack(videoExtractor.getTrackFormat(videoTrackIdx))
            val muxAudioTrack = muxer.addTrack(audioExtractor.getTrackFormat(audioTrackIdx))
            muxer.start()

            val buffer = ByteBuffer.allocateDirect(2 * 1024 * 1024)
            val bufferInfo = MediaCodec.BufferInfo()

            copyTrackSamples(videoExtractor, muxer, muxVideoTrack, buffer, bufferInfo)
            copyTrackSamples(audioExtractor, muxer, muxAudioTrack, buffer, bufferInfo)

            muxer.stop()
        } finally {
            runCatching { muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
        }
    }

    private fun copyTrackSamples(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        trackIndex: Int,
        buffer: ByteBuffer,
        bufferInfo: MediaCodec.BufferInfo
    ) {
        while (true) {
            if (isStopped) throw CancellationException("Muxing cancelled")
            bufferInfo.offset = 0
            bufferInfo.size = extractor.readSampleData(buffer, 0)
            if (bufferInfo.size < 0) break
            bufferInfo.presentationTimeUs = extractor.sampleTime
            bufferInfo.flags = extractor.sampleFlags
            muxer.writeSampleData(trackIndex, buffer, bufferInfo)
            extractor.advance()
        }
    }

    private fun hasValidTracks(file: File, audioOnly: Boolean): Boolean {
        if (!file.exists() || file.length() <= 0L) return false
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            var hasVideo = false
            var hasAudio = false
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) hasVideo = true
                if (mime.startsWith("audio/")) hasAudio = true
            }
            if (audioOnly) hasAudio else (hasVideo && hasAudio)
        } catch (_: Exception) {
            false
        } finally {
            runCatching { extractor.release() }
        }
    }

    private suspend fun exportToCustomFolderIfNeeded(
        localFile: File,
        safeTitle: String,
        extension: String
    ): String {
        val treeUriStr = settingsDataStore.settings.first().downloadDirectoryUri ?: return localFile.absolutePath
        return runCatching {
            val treeUri = Uri.parse(treeUriStr)
            val dir = DocumentFile.fromTreeUri(applicationContext, treeUri) ?: return localFile.absolutePath
            val mimeType = if (extension == "m4a") "audio/mp4" else "video/mp4"
            val doc = dir.createFile(mimeType, "$safeTitle.$extension") ?: return localFile.absolutePath
            var copiedBytes = 0L
            applicationContext.contentResolver.openOutputStream(doc.uri)?.use { out ->
                FileInputStream(localFile).use { input ->
                    copiedBytes = input.copyTo(out)
                }
                out.flush()
            } ?: return localFile.absolutePath
            if (copiedBytes <= 0L) {
                runCatching { doc.delete() }
                return localFile.absolutePath
            }
            localFile.delete()
            doc.uri.toString()
        }.getOrDefault(localFile.absolutePath)
    }

    @Synchronized
    private fun ensureYoutubeDlInitialized() {
        if (!ytDlInitialized) {
            YoutubeDL.getInstance().init(applicationContext)
            runCatching { FFmpeg.getInstance().init(applicationContext) }
            ytDlInitialized = true
        }
    }

    private fun createForegroundInfo(notificationId: Int, title: String, progress: Int): ForegroundInfo {
        val notification = buildNotification(title, progress, ongoing = true)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    private fun updateNotification(notificationId: Int, title: String, progress: Int) {
        runCatching {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            manager.notify(notificationId, buildNotification(title, progress, ongoing = true))
        }
    }

    private fun showCompletedNotification(notificationId: Int, title: String) {
        runCatching {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val notification = NotificationCompat.Builder(applicationContext, PureTubeApp.CHANNEL_DOWNLOADS)
                .setSmallIcon(R.drawable.ic_stat_puretube)
                .setContentTitle("Скачивание завершено")
                .setContentText(title)
                .setAutoCancel(true)
                .build()
            manager.notify(notificationId, notification)
        }
    }

    private fun buildNotification(title: String, progress: Int, ongoing: Boolean): Notification =
        NotificationCompat.Builder(applicationContext, PureTubeApp.CHANNEL_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_stat_puretube)
            .setContentTitle("Загрузка: $title")
            .setContentText("$progress%")
            .setProgress(100, progress, progress == 0)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .build()

    companion object {
        const val KEY_VIDEO_ID = "video_id"
        const val KEY_QUALITY_NAME = "quality_name"
        private const val DB_REPORT_THROTTLE_MS = 450L
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"

        @Volatile
        private var ytDlInitialized = false
    }
}
