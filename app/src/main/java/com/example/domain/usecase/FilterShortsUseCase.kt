package com.example.domain.usecase

import com.example.domain.model.VideoItem
import javax.inject.Inject

/**
 * Strictly excludes YouTube Shorts from feeds and search results:
 * - explicit extractor short-form flag
 * - /shorts/ URL pattern
 * - duration strictly under 3 minutes (1..179 seconds)
 * - #shorts hashtag marker
 */
class FilterShortsUseCase @Inject constructor() {

    fun isShort(video: VideoItem): Boolean {
        if (video.isShort) return true
        if (video.url.contains("/shorts/", ignoreCase = true)) return true
        if (video.durationSec in 1L until MIN_LONG_VIDEO_SECONDS) return true
        if (video.title.contains("#shorts", ignoreCase = true) ||
            video.title.contains("#short", ignoreCase = true)
        ) {
            return true
        }
        return false
    }

    fun filter(videos: List<VideoItem>): List<VideoItem> =
        videos.filterNot(::isShort)

    companion object {
        const val MIN_LONG_VIDEO_SECONDS = 180L
    }
}
