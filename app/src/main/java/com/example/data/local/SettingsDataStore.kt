package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AccentPreset
import com.example.domain.model.AppSettings
import com.example.domain.model.ThemeMode
import com.example.domain.model.VideoQualityPreference
import com.example.domain.model.WatchedDisplayMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "puretube_settings")

@Singleton
class SettingsDataStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_PRESET = stringPreferencesKey("accent_preset")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val DEFAULT_PLAYBACK_QUALITY = stringPreferencesKey("default_playback_quality")
        val DEFAULT_DOWNLOAD_QUALITY = stringPreferencesKey("default_download_quality")
        val DOWNLOAD_DIR_URI = stringPreferencesKey("download_dir_uri")
        val DOWNLOAD_DIR_LABEL = stringPreferencesKey("download_dir_label")
        val WIFI_ONLY_DOWNLOADS = booleanPreferencesKey("wifi_only_downloads")
        val SPONSOR_BLOCK_ENABLED = booleanPreferencesKey("sponsor_block_enabled")
        val WATCH_HISTORY_ENABLED = booleanPreferencesKey("watch_history_enabled")
        val PREFER_ORIGINAL_AUDIO = booleanPreferencesKey("prefer_original_audio")
        val WATCHED_DISPLAY_MODE = stringPreferencesKey("watched_display_mode")
        val WATCHED_THRESHOLD_PERCENT = intPreferencesKey("watched_threshold_percent")
        val SMART_COLLECTIONS_SEEDED = booleanPreferencesKey("smart_collections_seeded")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.DARK,
            accentPreset = prefs[Keys.ACCENT_PRESET]?.let { runCatching { AccentPreset.valueOf(it) }.getOrNull() }
                ?: AccentPreset.CORAL,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: false,
            defaultPlaybackQuality = prefs[Keys.DEFAULT_PLAYBACK_QUALITY]?.let {
                runCatching { VideoQualityPreference.valueOf(it) }.getOrNull()
            } ?: VideoQualityPreference.Q1080P,
            defaultDownloadQuality = prefs[Keys.DEFAULT_DOWNLOAD_QUALITY]?.let {
                runCatching { VideoQualityPreference.valueOf(it) }.getOrNull()
            } ?: VideoQualityPreference.Q720P,
            downloadDirectoryUri = prefs[Keys.DOWNLOAD_DIR_URI],
            downloadDirectoryLabel = prefs[Keys.DOWNLOAD_DIR_LABEL] ?: "Папка приложения (Downloads)",
            wifiOnlyDownloads = prefs[Keys.WIFI_ONLY_DOWNLOADS] ?: true,
            sponsorBlockEnabled = prefs[Keys.SPONSOR_BLOCK_ENABLED] ?: true,
            watchHistoryEnabled = prefs[Keys.WATCH_HISTORY_ENABLED] ?: true,
            preferOriginalAudio = prefs[Keys.PREFER_ORIGINAL_AUDIO] ?: true,
            watchedDisplayMode = prefs[Keys.WATCHED_DISPLAY_MODE]?.let {
                runCatching { WatchedDisplayMode.valueOf(it) }.getOrNull()
            } ?: WatchedDisplayMode.DIM_AND_BADGE,
            watchedThresholdPercent = (prefs[Keys.WATCHED_THRESHOLD_PERCENT] ?: 85).coerceIn(50, 99)
        )
    }

    suspend fun isSmartCollectionsSeeded(): Boolean =
        context.dataStore.data.first()[Keys.SMART_COLLECTIONS_SEEDED] ?: false

    suspend fun markSmartCollectionsSeeded() {
        context.dataStore.edit { it[Keys.SMART_COLLECTIONS_SEEDED] = true }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setAccentPreset(preset: AccentPreset) {
        context.dataStore.edit { it[Keys.ACCENT_PRESET] = preset.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun setDefaultPlaybackQuality(quality: VideoQualityPreference) {
        context.dataStore.edit { it[Keys.DEFAULT_PLAYBACK_QUALITY] = quality.name }
    }

    suspend fun setDefaultDownloadQuality(quality: VideoQualityPreference) {
        context.dataStore.edit { it[Keys.DEFAULT_DOWNLOAD_QUALITY] = quality.name }
    }

    suspend fun setDownloadDirectory(uri: String?, label: String) {
        context.dataStore.edit {
            if (uri == null) {
                it.remove(Keys.DOWNLOAD_DIR_URI)
            } else {
                it[Keys.DOWNLOAD_DIR_URI] = uri
            }
            it[Keys.DOWNLOAD_DIR_LABEL] = label
        }
    }

    suspend fun setWifiOnlyDownloads(enabled: Boolean) {
        context.dataStore.edit { it[Keys.WIFI_ONLY_DOWNLOADS] = enabled }
    }

    suspend fun setSponsorBlockEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SPONSOR_BLOCK_ENABLED] = enabled }
    }

    suspend fun setWatchHistoryEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.WATCH_HISTORY_ENABLED] = enabled }
    }

    suspend fun setPreferOriginalAudio(enabled: Boolean) {
        context.dataStore.edit { it[Keys.PREFER_ORIGINAL_AUDIO] = enabled }
    }

    suspend fun setWatchedDisplayMode(mode: WatchedDisplayMode) {
        context.dataStore.edit { it[Keys.WATCHED_DISPLAY_MODE] = mode.name }
    }

    suspend fun setWatchedThresholdPercent(percent: Int) {
        context.dataStore.edit { it[Keys.WATCHED_THRESHOLD_PERCENT] = percent.coerceIn(50, 99) }
    }
}
