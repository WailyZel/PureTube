package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class ThemeMode(val label: String) {
    DARK("Графит (Тёмная)"),
    OLED("OLED Чёрная"),
    MIDNIGHT("Полночь (Синяя)"),
    LIGHT("Светлая"),
    SYSTEM("Системная")
}

@Serializable
enum class AccentPreset(
    val label: String,
    val darkHex: Long,
    val lightHex: Long
) {
    CORAL("Коралл", 0xFFE5484D, 0xFFD9383E),
    COBALT("Кобальт", 0xFF3B82F6, 0xFF2563EB),
    EMERALD("Изумруд", 0xFF10B981, 0xFF059669),
    AMBER("Янтарь", 0xFFF59E0B, 0xFFD97706),
    TEAL("Бирюза", 0xFF14B8A6, 0xFF0D9488),
    SLATE("Сталь", 0xFF94A3B8, 0xFF475569)
}

@Serializable
enum class WatchedDisplayMode(val label: String, val subtitle: String) {
    DIM_AND_BADGE("Затемнять с бейджем", "Показывать отметку просмотра и опускать ниже в ленте"),
    LOWER("Только опускать вниз", "Без затемнения карточки, но ниже непросмотренных"),
    HIDE_FULLY_WATCHED("Скрывать просмотренные", "Убирать полностью просмотренные видео из лент"),
    HIDE_ALL_WATCHED("Скрывать все начатые", "Убирать из лент даже частично просмотренные видео")
}

@Serializable
enum class VideoQualityPreference(val label: String, val targetHeight: Int) {
    Q1080P("1080p", 1080),
    Q720P("720p", 720),
    Q480P("480p", 480),
    Q360P("360p", 360),
    AUDIO_ONLY("Только аудио", 0)
}

@Serializable
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accentPreset: AccentPreset = AccentPreset.CORAL,
    val dynamicColor: Boolean = false,
    val defaultPlaybackQuality: VideoQualityPreference = VideoQualityPreference.Q1080P,
    val defaultDownloadQuality: VideoQualityPreference = VideoQualityPreference.Q720P,
    val downloadDirectoryUri: String? = null,
    val downloadDirectoryLabel: String = "Папка приложения (Downloads)",
    val wifiOnlyDownloads: Boolean = true,
    val sponsorBlockEnabled: Boolean = true,
    val watchHistoryEnabled: Boolean = true,
    val preferOriginalAudio: Boolean = true,
    val watchedDisplayMode: WatchedDisplayMode = WatchedDisplayMode.DIM_AND_BADGE,
    val watchedThresholdPercent: Int = 85
)

@Serializable
data class BackupData(
    val version: Int = 2,
    val exportedAt: Long,
    val channels: List<ChannelItem>,
    val watchLaterVideoIds: List<String>,
    val playlists: List<BackupPlaylist>,
    val smartCollections: List<SmartCollectionRule> = emptyList(),
    val settings: AppSettings? = null
)

@Serializable
data class BackupPlaylist(
    val title: String,
    val videoIds: List<String>
)
