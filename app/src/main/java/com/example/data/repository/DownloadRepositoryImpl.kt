package com.example.data.repository

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.example.data.local.SettingsDataStore
import com.example.data.local.dao.DownloadDao
import com.example.data.local.dao.VideoDao
import com.example.data.local.entity.DownloadEntity
import com.example.domain.model.DownloadItem
import com.example.domain.model.DownloadStatus
import com.example.domain.model.VideoItem
import com.example.domain.model.VideoQualityPreference
import com.example.domain.repository.DownloadRepository
import com.example.worker.VideoDownloadWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloadRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val downloadDao: DownloadDao,
    private val videoDao: VideoDao,
    private val settingsDataStore: SettingsDataStore,
    private val workManager: WorkManager
) : DownloadRepository {

    override fun observeDownloads(): Flow<List<DownloadItem>> =
        downloadDao.observeAllDownloads().map { list -> list.map { it.toDomain() } }

    override fun observeCompletedVideoIds(): Flow<Set<String>> =
        downloadDao.observeCompletedVideoIds().map { it.toSet() }

    override suspend fun getDownload(videoId: String): DownloadItem? =
        downloadDao.getDownload(videoId)?.toDomain()

    override suspend fun startDownload(video: VideoItem, quality: VideoQualityPreference) {
        if (videoDao.getVideoById(video.id) == null) {
            videoDao.upsertVideo(video.toEntity())
        }
        val now = System.currentTimeMillis()
        downloadDao.upsertDownload(
            DownloadEntity(
                videoId = video.id,
                title = video.title,
                channelName = video.channelName,
                channelId = video.channelId,
                thumbnailUrl = video.thumbnailUrl,
                durationSec = video.durationSec,
                status = DownloadStatus.QUEUED.name,
                progress = 0,
                totalBytes = 0L,
                downloadedBytes = 0L,
                filePath = null,
                quality = quality.label,
                errorMessage = null,
                createdAt = now,
                updatedAt = now
            )
        )
        enqueueWorker(video.id, quality)
    }

    override suspend fun pauseDownload(videoId: String) {
        workManager.cancelUniqueWork(workName(videoId))
        val current = downloadDao.getDownload(videoId) ?: return
        downloadDao.updateProgress(
            videoId = videoId,
            status = DownloadStatus.PAUSED.name,
            progress = current.progress,
            downloadedBytes = current.downloadedBytes,
            totalBytes = current.totalBytes,
            updatedAt = System.currentTimeMillis(),
            errorMessage = null
        )
    }

    override suspend fun resumeDownload(videoId: String) {
        val current = downloadDao.getDownload(videoId) ?: return
        val quality = VideoQualityPreference.entries.firstOrNull { it.label == current.quality }
            ?: VideoQualityPreference.Q720P
        downloadDao.updateProgress(
            videoId = videoId,
            status = DownloadStatus.QUEUED.name,
            progress = current.progress,
            downloadedBytes = current.downloadedBytes,
            totalBytes = current.totalBytes,
            updatedAt = System.currentTimeMillis(),
            errorMessage = null
        )
        enqueueWorker(videoId, quality)
    }

    override suspend fun cancelOrDeleteDownload(videoId: String) {
        workManager.cancelUniqueWork(workName(videoId))
        val current = downloadDao.getDownload(videoId)
        current?.filePath?.let { path ->
            runCatching {
                if (path.startsWith("content://")) {
                    DocumentFile.fromSingleUri(context, Uri.parse(path))?.delete()
                } else {
                    File(path).delete()
                }
            }
        }
        downloadDao.deleteDownload(videoId)
    }

    override suspend fun getTotalDownloadsSizeBytes(): Long = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            val downloads = downloadDao.observeAllDownloads().first()
            downloads.filter { it.status == DownloadStatus.COMPLETED.name }
                .sumOf { entity ->
                    val path = entity.filePath
                    if (path != null && !path.startsWith("content://")) {
                        val f = File(path)
                        if (f.exists()) f.length() else entity.totalBytes
                    } else {
                        entity.totalBytes
                    }
                }
        }.getOrDefault(0L)
    }

    private suspend fun enqueueWorker(videoId: String, quality: VideoQualityPreference) {
        val settings = settingsDataStore.settings.first()
        val networkType = if (settings.wifiOnlyDownloads) {
            NetworkType.UNMETERED
        } else {
            NetworkType.CONNECTED
        }

        val input = Data.Builder()
            .putString(VideoDownloadWorker.KEY_VIDEO_ID, videoId)
            .putString(VideoDownloadWorker.KEY_QUALITY_NAME, quality.name)
            .build()

        val request = OneTimeWorkRequestBuilder<VideoDownloadWorker>()
            .setInputData(input)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(networkType)
                    .build()
            )
            .build()

        workManager.enqueueUniqueWork(
            workName(videoId),
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    private fun workName(videoId: String) = "download_$videoId"
}
