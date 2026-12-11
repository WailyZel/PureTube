package com.example.data.repository

import android.content.Context
import com.example.data.local.SettingsDataStore
import com.example.data.local.dao.ChannelDao
import com.example.data.local.dao.PlaylistDao
import com.example.data.local.dao.SmartCollectionDao
import com.example.data.local.dao.VideoDao
import com.example.data.local.dao.WatchLaterDao
import com.example.data.local.entity.PlaylistEntity
import com.example.data.local.entity.PlaylistItemEntity
import com.example.data.local.entity.WatchLaterEntity
import com.example.data.remote.CloudSyncManager
import com.example.domain.model.AccentPreset
import com.example.domain.model.AppSettings
import com.example.domain.model.BackupData
import com.example.domain.model.BackupPlaylist
import com.example.domain.model.ThemeMode
import com.example.domain.model.VideoQualityPreference
import com.example.domain.model.WatchedDisplayMode
import com.example.domain.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dataStore: SettingsDataStore,
    private val channelDao: ChannelDao,
    private val videoDao: VideoDao,
    private val watchLaterDao: WatchLaterDao,
    private val playlistDao: PlaylistDao,
    private val smartCollectionDao: SmartCollectionDao,
    private val cloudSyncManager: CloudSyncManager,
    private val json: Json
) : SettingsRepository {

    override val settings: Flow<AppSettings> = dataStore.settings

    override suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.setThemeMode(mode)
        cloudSyncManager.pushSettings()
    }

    override suspend fun setAccentPreset(preset: AccentPreset) {
        dataStore.setAccentPreset(preset)
        cloudSyncManager.pushSettings()
    }

    override suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.setDynamicColor(enabled)
        cloudSyncManager.pushSettings()
    }

    override suspend fun setDefaultPlaybackQuality(quality: VideoQualityPreference) {
        dataStore.setDefaultPlaybackQuality(quality)
        cloudSyncManager.pushSettings()
    }

    override suspend fun setDefaultDownloadQuality(quality: VideoQualityPreference) {
        dataStore.setDefaultDownloadQuality(quality)
        cloudSyncManager.pushSettings()
    }

    override suspend fun setDownloadDirectory(uri: String?, label: String) =
        dataStore.setDownloadDirectory(uri, label)

    override suspend fun setWifiOnlyDownloads(enabled: Boolean) {
        dataStore.setWifiOnlyDownloads(enabled)
        cloudSyncManager.pushSettings()
    }

    override suspend fun setSponsorBlockEnabled(enabled: Boolean) {
        dataStore.setSponsorBlockEnabled(enabled)
        cloudSyncManager.pushSettings()
    }

    override suspend fun setWatchHistoryEnabled(enabled: Boolean) {
        dataStore.setWatchHistoryEnabled(enabled)
        cloudSyncManager.pushSettings()
    }

    override suspend fun setPreferOriginalAudio(enabled: Boolean) {
        dataStore.setPreferOriginalAudio(enabled)
        cloudSyncManager.pushSettings()
    }

    override suspend fun setWatchedDisplayMode(mode: WatchedDisplayMode) {
        dataStore.setWatchedDisplayMode(mode)
        cloudSyncManager.pushSettings()
    }

    override suspend fun setWatchedThresholdPercent(percent: Int) {
        dataStore.setWatchedThresholdPercent(percent)
        cloudSyncManager.pushSettings()
    }

    override suspend fun exportBackupJson(): String {
        val channels = channelDao.getSubscribedChannels().map { it.toDomain() }
        val watchLater = watchLaterDao.observeWatchLaterIds().first()
        val playlists = playlistDao.getPlaylistsSnapshot().map { pl ->
            val items = playlistDao.getPlaylistItems(pl.playlistId)
            BackupPlaylist(title = pl.title, videoIds = items.map { it.videoId })
        }
        val smartCollections = smartCollectionDao.getCollectionsSnapshot().map { it.toDomain() }
        val currentSettings = dataStore.settings.first()
        val backup = BackupData(
            exportedAt = System.currentTimeMillis(),
            channels = channels,
            watchLaterVideoIds = watchLater,
            playlists = playlists,
            smartCollections = smartCollections,
            settings = currentSettings
        )
        return json.encodeToString(backup)
    }

    override suspend fun importBackupJson(rawJson: String): Result<Int> = runCatching {
        val backup = json.decodeFromString<BackupData>(rawJson)
        val now = System.currentTimeMillis()
        backup.channels.forEach { ch ->
            channelDao.upsertChannel(ch.toEntity(isSubscribed = true, subscribedAt = ch.subscribedAt.takeIf { it > 0 } ?: now))
        }
        backup.watchLaterVideoIds.forEach { id ->
            watchLaterDao.insert(WatchLaterEntity(id, now))
        }
        backup.playlists.forEach { bpl ->
            val plId = playlistDao.insertPlaylist(PlaylistEntity(title = bpl.title, createdAt = now, updatedAt = now))
            bpl.videoIds.forEachIndexed { idx, vid ->
                playlistDao.insertPlaylistItem(PlaylistItemEntity(plId, vid, idx, now))
            }
        }
        backup.smartCollections.forEach { rule ->
            smartCollectionDao.upsert(rule.copy(id = 0L).toEntity(now))
        }
        backup.settings?.let { s ->
            dataStore.setThemeMode(s.themeMode)
            dataStore.setAccentPreset(s.accentPreset)
            dataStore.setDynamicColor(s.dynamicColor)
            dataStore.setDefaultPlaybackQuality(s.defaultPlaybackQuality)
            dataStore.setDefaultDownloadQuality(s.defaultDownloadQuality)
            dataStore.setWifiOnlyDownloads(s.wifiOnlyDownloads)
            dataStore.setSponsorBlockEnabled(s.sponsorBlockEnabled)
            dataStore.setWatchHistoryEnabled(s.watchHistoryEnabled)
            dataStore.setPreferOriginalAudio(s.preferOriginalAudio)
            dataStore.setWatchedDisplayMode(s.watchedDisplayMode)
            dataStore.setWatchedThresholdPercent(s.watchedThresholdPercent)
        }
        backup.channels.size
    }

    override suspend fun getCacheSizeBytes(): Long = withContext(Dispatchers.IO) {
        dirSize(context.cacheDir) + (context.externalCacheDir?.let(::dirSize) ?: 0L)
    }

    override suspend fun clearCache() {
        withContext(Dispatchers.IO) {
            context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
            context.externalCacheDir?.listFiles()?.forEach { it.deleteRecursively() }
        }
        videoDao.clearNonPinnedCache()
    }

    private fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
