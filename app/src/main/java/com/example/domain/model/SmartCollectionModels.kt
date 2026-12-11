package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class SmartWatchFilter(val label: String) {
    ANY("Все"),
    UNWATCHED_ONLY("Непросмотренные"),
    IN_PROGRESS("Недосмотренные"),
    WATCHED_ONLY("Просмотренные")
}

@Serializable
enum class SmartSourceScope(val label: String) {
    ALL_LOCAL("Все источники"),
    SUBSCRIPTIONS_ONLY("Только подписки"),
    WATCH_LATER_ONLY("Смотреть позже")
}

@Serializable
data class SmartCollectionRule(
    val id: Long = 0L,
    val title: String,
    val description: String = "",
    val keywords: List<String> = emptyList(),
    val channelFilter: String = "",
    val watchFilter: SmartWatchFilter = SmartWatchFilter.ANY,
    val sourceScope: SmartSourceScope = SmartSourceScope.ALL_LOCAL,
    val minDurationMin: Int = 0,
    val maxDurationMin: Int = 0,
    val isPinned: Boolean = true,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val syncId: String = ""
)

data class SmartCollectionWithVideos(
    val rule: SmartCollectionRule,
    val videos: List<VideoItem>
)

data class SmartCollectionTemplate(
    val label: String,
    val title: String,
    val description: String,
    val keywords: List<String>,
    val channelFilter: String = "",
    val watchFilter: SmartWatchFilter = SmartWatchFilter.ANY,
    val sourceScope: SmartSourceScope = SmartSourceScope.ALL_LOCAL,
    val minDurationMin: Int = 0
)

object SmartCollectionTemplates {
    val presets: List<SmartCollectionTemplate> = listOf(
        SmartCollectionTemplate(
            label = "Недосмотренные",
            title = "Видео, которые я не досмотрел",
            description = "Автосбор всех видео на паузе от 5% до 85% просмотра",
            keywords = emptyList(),
            watchFilter = SmartWatchFilter.IN_PROGRESS
        ),
        SmartCollectionTemplate(
            label = "Изучить Linux",
            title = "Начать изучать Linux",
            description = "Гайды по Linux, Ubuntu, Bash и администрированию",
            keywords = listOf("linux", "ubuntu", "debian", "arch", "bash", "линукс"),
            watchFilter = SmartWatchFilter.UNWATCHED_ONLY
        ),
        SmartCollectionTemplate(
            label = "Kubernetes",
            title = "Видео, которые упоминают Kubernetes",
            description = "Ролики про Kubernetes, k8s, Helm и оркестрацию",
            keywords = listOf("kubernetes", "k8s", "helm", "кубернетес", "kubectl")
        ),
        SmartCollectionTemplate(
            label = "Автор про Docker",
            title = "Видео выбранного автора про Docker",
            description = "Фильтр по автору и теме Docker / контейнеры",
            keywords = listOf("docker", "compose", "контейнер"),
            channelFilter = ""
        ),
        SmartCollectionTemplate(
            label = "Текущий проект",
            title = "Видео по моему текущему проекту",
            description = "Подборка по ключевым словам рабочего проекта",
            keywords = listOf("kotlin", "compose", "android"),
            watchFilter = SmartWatchFilter.UNWATCHED_ONLY
        )
    )
}
