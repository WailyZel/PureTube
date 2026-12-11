package com.example.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.domain.model.AccentPreset
import com.example.domain.model.AppSettings
import com.example.domain.model.AuthUser
import com.example.domain.model.CloudSyncStatus
import com.example.domain.model.ThemeMode
import com.example.domain.model.VideoQualityPreference
import com.example.domain.model.WatchedDisplayMode
import com.example.domain.repository.AuthRepository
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

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val cacheSizeBytes: Long = 0L,
    val message: String? = null,
    val currentUser: AuthUser? = null,
    val syncStatus: CloudSyncStatus = CloudSyncStatus.Idle
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val authRepository: AuthRepository
) : ViewModel() {

    private val cacheSizeBytes = MutableStateFlow(0L)
    private val message = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsRepository.settings.catch {
            if (it is CancellationException) throw it
            emit(AppSettings())
        },
        cacheSizeBytes,
        message,
        authRepository.currentUser.catch {
            if (it is CancellationException) throw it
            emit(null)
        },
        authRepository.syncStatus
    ) { settings, cacheSize, msg, user, sync ->
        SettingsUiState(settings, cacheSize, msg, user, sync)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SettingsUiState()
    )

    init {
        refreshCacheSize()
    }

    fun refreshCacheSize() {
        launchSafe {
            cacheSizeBytes.value = settingsRepository.getCacheSizeBytes()
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        launchSafe { settingsRepository.setThemeMode(mode) }
    }

    fun setAccentPreset(preset: AccentPreset) {
        launchSafe { settingsRepository.setAccentPreset(preset) }
    }

    fun setDynamicColor(enabled: Boolean) {
        launchSafe { settingsRepository.setDynamicColor(enabled) }
    }

    fun setPreferOriginalAudio(enabled: Boolean) {
        launchSafe { settingsRepository.setPreferOriginalAudio(enabled) }
    }

    fun setWatchedDisplayMode(mode: WatchedDisplayMode) {
        launchSafe { settingsRepository.setWatchedDisplayMode(mode) }
    }

    fun setWatchedThresholdPercent(percent: Int) {
        launchSafe { settingsRepository.setWatchedThresholdPercent(percent) }
    }

    fun setDefaultPlaybackQuality(quality: VideoQualityPreference) {
        launchSafe { settingsRepository.setDefaultPlaybackQuality(quality) }
    }

    fun setDefaultDownloadQuality(quality: VideoQualityPreference) {
        launchSafe { settingsRepository.setDefaultDownloadQuality(quality) }
    }

    fun setDownloadDirectory(uri: String?, label: String) {
        launchSafe { settingsRepository.setDownloadDirectory(uri, label) }
    }

    fun setWifiOnlyDownloads(enabled: Boolean) {
        launchSafe { settingsRepository.setWifiOnlyDownloads(enabled) }
    }

    fun setSponsorBlockEnabled(enabled: Boolean) {
        launchSafe { settingsRepository.setSponsorBlockEnabled(enabled) }
    }

    fun setWatchHistoryEnabled(enabled: Boolean) {
        launchSafe { settingsRepository.setWatchHistoryEnabled(enabled) }
    }

    fun clearCache() {
        launchSafe {
            settingsRepository.clearCache()
            cacheSizeBytes.value = settingsRepository.getCacheSizeBytes()
            message.value = "Кэш очищен"
        }
    }

    suspend fun exportBackupJson(): String = settingsRepository.exportBackupJson()

    fun importBackupJson(json: String) {
        launchSafe {
            settingsRepository.importBackupJson(json)
                .onSuccess { count -> message.value = "Импортировано каналов: $count" }
                .onFailure { message.value = "Неверный формат файла резервной копии" }
        }
    }

    fun clearMessage() {
        message.value = null
    }

    fun syncNow() {
        launchSafe {
            authRepository.syncNow()
                .onSuccess { message.value = "Данные синхронизированы с облаком" }
                .onFailure { message.value = it.localizedMessage ?: "Ошибка синхронизации" }
        }
    }

    fun signOut() {
        launchSafe {
            authRepository.signOut()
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
