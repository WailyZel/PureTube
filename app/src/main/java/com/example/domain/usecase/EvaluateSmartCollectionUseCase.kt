package com.example.domain.usecase

import com.example.domain.model.SmartCollectionRule
import com.example.domain.model.SmartSourceScope
import com.example.domain.model.SmartWatchFilter
import com.example.domain.model.VideoItem
import javax.inject.Inject

/**
 * Evaluates a user-defined [SmartCollectionRule] dynamically against cached videos
 * (subscriptions, watch later, history, search results, and related videos).
 */
class EvaluateSmartCollectionUseCase @Inject constructor(
    private val filterShorts: FilterShortsUseCase
) {
    operator fun invoke(
        rule: SmartCollectionRule,
        allVideos: List<VideoItem>,
        subscribedChannelIds: Set<String>,
        watchLaterIds: Set<String>,
        watchedThresholdFraction: Float = 0.85f
    ): List<VideoItem> {
        val cleanKeywords = rule.keywords.map { it.trim().lowercase() }.filter { it.isNotBlank() }
        val cleanChannel = rule.channelFilter.trim().lowercase()

        return filterShorts.filter(allVideos)
            .distinctBy { it.id }
            .filter { video ->
                val matchesScope = when (rule.sourceScope) {
                    SmartSourceScope.ALL_LOCAL -> true
                    SmartSourceScope.SUBSCRIPTIONS_ONLY ->
                        video.channelId in subscribedChannelIds || video.sourceType == "subscription"
                    SmartSourceScope.WATCH_LATER_ONLY ->
                        video.id in watchLaterIds || video.isInWatchLater
                }
                if (!matchesScope) return@filter false

                val isCompleted = video.isWatched || video.watchedProgress >= watchedThresholdFraction
                val isStarted = video.watchedProgress >= 0.05f && !isCompleted
                val matchesWatch = when (rule.watchFilter) {
                    SmartWatchFilter.ANY -> true
                    SmartWatchFilter.UNWATCHED_ONLY -> !isCompleted && video.watchedProgress < 0.05f
                    SmartWatchFilter.IN_PROGRESS -> isStarted
                    SmartWatchFilter.WATCHED_ONLY -> isCompleted
                }
                if (!matchesWatch) return@filter false

                if (rule.minDurationMin > 0 && video.durationSec < rule.minDurationMin * 60L) {
                    return@filter false
                }
                if (rule.maxDurationMin > 0 && video.durationSec > rule.maxDurationMin * 60L) {
                    return@filter false
                }

                if (cleanChannel.isNotEmpty()) {
                    val channelMatched = video.channelName.lowercase().contains(cleanChannel) ||
                        video.channelId.lowercase() == cleanChannel
                    if (!channelMatched) return@filter false
                }

                if (cleanKeywords.isNotEmpty()) {
                    val haystack = buildString {
                        append(video.title.lowercase())
                        append('\n')
                        append(video.channelName.lowercase())
                        if (video.description.isNotBlank()) {
                            append('\n')
                            append(video.description.lowercase())
                        }
                    }
                    val anyKeywordHit = cleanKeywords.any { kw -> haystack.contains(kw) }
                    if (!anyKeywordHit) return@filter false
                }

                true
            }
            .sortedWith(
                compareBy<VideoItem> {
                    it.isWatched || it.watchedProgress >= watchedThresholdFraction
                }.thenByDescending { it.uploadedAtEpoch }
            )
    }
}
