package com.example

import com.example.domain.model.HomeFilter
import com.example.domain.model.VideoItem
import com.example.domain.usecase.BuildRecommendationsUseCase
import com.example.domain.usecase.FilterShortsUseCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PureTubeDomainTest {

    private val filterShorts = FilterShortsUseCase()
    private val buildRecommendations = BuildRecommendationsUseCase(filterShorts)

    private fun sampleVideo(
        id: String,
        durationSec: Long = 600L,
        url: String = "https://www.youtube.com/watch?v=$id",
        title: String = "Video $id",
        channelId: String = "ch1",
        isShort: Boolean = false,
        isWatched: Boolean = false,
        sourceType: String = "subscription"
    ) = VideoItem(
        id = id,
        title = title,
        url = url,
        thumbnailUrl = "",
        durationSec = durationSec,
        viewCount = 1000L,
        uploadedAtText = "сегодня",
        uploadedAtEpoch = System.currentTimeMillis(),
        channelId = channelId,
        channelName = "Channel",
        channelUrl = "",
        channelAvatarUrl = "",
        isShort = isShort,
        isWatched = isWatched,
        sourceType = sourceType
    )

    @Test
    fun `filterShorts excludes short durations, shorts URLs, and short flags`() {
        val shortByDuration = sampleVideo("s1", durationSec = 179L)
        val shortByFlag = sampleVideo("s2", durationSec = 400L, isShort = true)
        val shortByUrl = sampleVideo("s3", durationSec = 400L, url = "https://youtube.com/shorts/s3")
        val shortByHashtag = sampleVideo("s4", durationSec = 400L, title = "Cool clip #shorts")
        val validVideo = sampleVideo("v1", durationSec = 180L)

        assertTrue(filterShorts.isShort(shortByDuration))
        assertTrue(filterShorts.isShort(shortByFlag))
        assertTrue(filterShorts.isShort(shortByUrl))
        assertTrue(filterShorts.isShort(shortByHashtag))
        assertFalse(filterShorts.isShort(validVideo))

        val filtered = filterShorts.filter(listOf(shortByDuration, shortByFlag, shortByUrl, shortByHashtag, validVideo))
        assertEquals(listOf("v1"), filtered.map { it.id })
    }

    @Test
    fun `buildRecommendations deduplicates, hides channels, excludes shorts, and pushes watched down`() {
        val v1Watched = sampleVideo("v1", isWatched = true, sourceType = "subscription")
        val v2Unwatched = sampleVideo("v2", isWatched = false, sourceType = "related")
        val v2Duplicate = sampleVideo("v2", isWatched = false, sourceType = "subscription")
        val v3Short = sampleVideo("v3", durationSec = 45L)
        val v4HiddenChannel = sampleVideo("v4", channelId = "ch_blocked")
        val v5NotInterested = sampleVideo("v5")

        val result = buildRecommendations(
            subscriptionVideos = listOf(v1Watched, v2Duplicate, v3Short),
            relatedVideos = listOf(v2Unwatched, v4HiddenChannel, v5NotInterested),
            frequentChannelVideos = emptyList(),
            hiddenChannelIds = setOf("ch_blocked"),
            notInterestedIds = setOf("v5"),
            filter = HomeFilter.ALL
        )

        assertEquals(listOf("v2", "v1"), result.map { it.id })
    }

    @Test
    fun `parseTimestampToSeconds parses mm ss and hh mm ss`() {
        assertEquals(83L, com.example.ui.components.parseTimestampToSeconds("01:23"))
        assertEquals(3912L, com.example.ui.components.parseTimestampToSeconds("1:05:12"))
        assertEquals(-1L, com.example.ui.components.parseTimestampToSeconds("invalid"))
    }

    @Test
    fun `audioStreamOption formats original and dubbed display titles cleanly`() {
        val original = com.example.domain.model.AudioStreamOption(
            url = "https://example.com/a",
            bitrate = 128000,
            mimeType = "audio/mp4",
            language = "ru",
            trackId = "ru.4",
            trackName = "Русский",
            trackRole = com.example.domain.model.AudioTrackRole.ORIGINAL
        )
        val dubbed = original.copy(
            language = "en",
            trackId = "en.3",
            trackName = "English",
            trackRole = com.example.domain.model.AudioTrackRole.DUBBED
        )
        assertEquals("Русский (Оригинал)", original.displayTitle)
        assertEquals("English (Дубляж)", dubbed.displayTitle)
    }

    @Test
    fun `buildRecommendations respects watchedDisplayMode hide options and custom threshold`() {
        val fullWatched = sampleVideo("full", isWatched = true, durationSec = 1000L)
            .copy(watchedPositionSec = 1000L)
        val partialWatched = sampleVideo("partial", isWatched = false, durationSec = 1000L)
            .copy(watchedPositionSec = 800L)
        val fresh = sampleVideo("fresh", isWatched = false, durationSec = 1000L)
            .copy(watchedPositionSec = 0L)

        val hideFull = buildRecommendations(
            subscriptionVideos = listOf(fullWatched, partialWatched, fresh),
            relatedVideos = emptyList(),
            frequentChannelVideos = emptyList(),
            hiddenChannelIds = emptySet(),
            notInterestedIds = emptySet(),
            filter = HomeFilter.ALL,
            watchedDisplayMode = com.example.domain.model.WatchedDisplayMode.HIDE_FULLY_WATCHED,
            watchedThresholdPercent = 85
        )
        assertEquals(listOf("partial", "fresh"), hideFull.map { it.id })

        val hideAll = buildRecommendations(
            subscriptionVideos = listOf(fullWatched, partialWatched, fresh),
            relatedVideos = emptyList(),
            frequentChannelVideos = emptyList(),
            hiddenChannelIds = emptySet(),
            notInterestedIds = emptySet(),
            filter = HomeFilter.ALL,
            watchedDisplayMode = com.example.domain.model.WatchedDisplayMode.HIDE_ALL_WATCHED,
            watchedThresholdPercent = 85
        )
        assertEquals(listOf("fresh"), hideAll.map { it.id })

        // Lower threshold (75%) promotes partialWatched (80%) to fully watched
        val loweredThreshold = buildRecommendations(
            subscriptionVideos = listOf(partialWatched, fresh),
            relatedVideos = emptyList(),
            frequentChannelVideos = emptyList(),
            hiddenChannelIds = emptySet(),
            notInterestedIds = emptySet(),
            filter = HomeFilter.ALL,
            watchedDisplayMode = com.example.domain.model.WatchedDisplayMode.HIDE_FULLY_WATCHED,
            watchedThresholdPercent = 75
        )
        assertEquals(listOf("fresh"), loweredThreshold.map { it.id })
    }

    @Test
    fun `evaluateSmartCollectionUseCase matches keywords, channel, duration, and unfinished status`() {
        val evaluator = com.example.domain.usecase.EvaluateSmartCollectionUseCase(filterShorts)
        val k8sVideo = sampleVideo("k1", title = "Kubernetes ingress deep dive", durationSec = 1200L)
            .copy(channelName = "DevOps Pro", description = "Production Helm & cluster setup")
        val dockerAuthorVideo = sampleVideo("d1", title = "Docker Compose на практике", durationSec = 900L)
            .copy(channelName = "Alex Tech", isWatched = false, watchedPositionSec = 315L)
        val dockerOtherAuthor = sampleVideo("d2", title = "Docker для новичков", durationSec = 900L)
            .copy(channelName = "Random Channel")
        val unfinishedShort = sampleVideo("u1", title = "Linux bash basics", durationSec = 180L)
            .copy(watchedPositionSec = 72L, isWatched = false)

        val k8sRule = com.example.domain.model.SmartCollectionRule(
            id = 1L,
            title = "K8s",
            keywords = listOf("kubernetes", "helm"),
            watchFilter = com.example.domain.model.SmartWatchFilter.UNWATCHED_ONLY
        )
        val k8sMatched = evaluator(
            rule = k8sRule,
            allVideos = listOf(k8sVideo, dockerAuthorVideo, dockerOtherAuthor),
            subscribedChannelIds = emptySet(),
            watchLaterIds = emptySet()
        )
        assertEquals(listOf("k1"), k8sMatched.map { it.id })

        val authorDockerRule = com.example.domain.model.SmartCollectionRule(
            id = 2L,
            title = "Alex Docker",
            keywords = listOf("docker"),
            channelFilter = "alex"
        )
        val authorMatched = evaluator(
            rule = authorDockerRule,
            allVideos = listOf(k8sVideo, dockerAuthorVideo, dockerOtherAuthor),
            subscribedChannelIds = emptySet(),
            watchLaterIds = emptySet()
        )
        assertEquals(listOf("d1"), authorMatched.map { it.id })

        val inProgressRule = com.example.domain.model.SmartCollectionRule(
            id = 3L,
            title = "Недосмотренные",
            watchFilter = com.example.domain.model.SmartWatchFilter.IN_PROGRESS,
            minDurationMin = 10
        )
        val inProgressMatched = evaluator(
            rule = inProgressRule,
            allVideos = listOf(k8sVideo, dockerAuthorVideo, unfinishedShort),
            subscribedChannelIds = emptySet(),
            watchLaterIds = emptySet()
        )
        assertEquals(listOf("d1"), inProgressMatched.map { it.id })
    }
}
