package com.example.domain.usecase

import com.example.domain.model.HomeFilter
import com.example.domain.model.VideoItem
import com.example.domain.model.WatchedDisplayMode
import javax.inject.Inject

/**
 * Locally assembles the personalized Home feed from:
 * 1) Fresh videos from subscribed channels
 * 2) Related videos to recently watched items
 * 3) Mix of videos from frequently watched channels
 * Deduplicates, removes Shorts/hidden/not-interested items, applies WatchedDisplayMode,
 * and applies the active HomeFilter chip.
 */
class BuildRecommendationsUseCase @Inject constructor(
    private val filterShorts: FilterShortsUseCase
) {
    operator fun invoke(
        subscriptionVideos: List<VideoItem>,
        relatedVideos: List<VideoItem>,
        frequentChannelVideos: List<VideoItem>,
        hiddenChannelIds: Set<String>,
        notInterestedIds: Set<String>,
        filter: HomeFilter,
        watchedDisplayMode: WatchedDisplayMode = WatchedDisplayMode.DIM_AND_BADGE,
        watchedThresholdPercent: Int = 85,
        nowEpochMs: Long = System.currentTimeMillis()
    ): List<VideoItem> {
        val thresholdFraction = (watchedThresholdPercent.coerceIn(50, 99)) / 100f

        val combined = buildList {
            val subSorted = subscriptionVideos.sortedByDescending { it.uploadedAtEpoch }
            val relList = relatedVideos
            val freqList = frequentChannelVideos

            val maxLen = maxOf(subSorted.size, relList.size, freqList.size)
            for (i in 0 until maxLen) {
                subSorted.getOrNull(i * 2)?.let(::add)
                subSorted.getOrNull(i * 2 + 1)?.let(::add)
                relList.getOrNull(i)?.let(::add)
                freqList.getOrNull(i)?.let(::add)
            }
        }

        val cleaned = filterShorts.filter(combined)
            .distinctBy { it.id }
            .filterNot { it.channelId in hiddenChannelIds || it.id in notInterestedIds }
            .filter { video ->
                val isCompleted = video.isWatched || video.watchedProgress >= thresholdFraction
                val isStarted = video.watchedProgress >= 0.05f
                when (watchedDisplayMode) {
                    WatchedDisplayMode.HIDE_FULLY_WATCHED -> !isCompleted
                    WatchedDisplayMode.HIDE_ALL_WATCHED -> !isCompleted && !isStarted
                    WatchedDisplayMode.DIM_AND_BADGE, WatchedDisplayMode.LOWER -> true
                }
            }

        val filtered = when (filter) {
            HomeFilter.ALL -> cleaned
            HomeFilter.TODAY -> {
                val dayCutoff = nowEpochMs - 24L * 60L * 60L * 1000L
                cleaned.filter {
                    it.uploadedAtEpoch >= dayCutoff ||
                        it.uploadedAtText.contains("час", ignoreCase = true) ||
                        it.uploadedAtText.contains("мин", ignoreCase = true) ||
                        it.uploadedAtText.contains("hour", ignoreCase = true) ||
                        it.uploadedAtText.contains("minute", ignoreCase = true) ||
                        it.uploadedAtText.contains("сегодня", ignoreCase = true)
                }
            }
            HomeFilter.THIS_WEEK -> {
                val weekCutoff = nowEpochMs - 7L * 24L * 60L * 60L * 1000L
                cleaned.filter {
                    it.uploadedAtEpoch >= weekCutoff ||
                        it.uploadedAtText.contains("дн", ignoreCase = true) ||
                        it.uploadedAtText.contains("день", ignoreCase = true) ||
                        it.uploadedAtText.contains("day", ignoreCase = true) ||
                        it.uploadedAtText.contains("час", ignoreCase = true) ||
                        it.uploadedAtText.contains("hour", ignoreCase = true)
                }
            }
            HomeFilter.LONG -> cleaned.filter { it.durationSec >= 20L * 60L }
            HomeFilter.UNWATCHED -> cleaned.filter {
                !it.isWatched && it.watchedProgress < thresholdFraction
            }
        }

        return filtered.sortedWith(
            compareBy<VideoItem> { it.isWatched || it.watchedProgress >= thresholdFraction }
                .thenByDescending { if (it.sourceType == "subscription") 1 else 0 }
        )
    }
}
