package com.example.data.remote

import com.example.domain.gateway.YouTubeExtractorGateway
import com.example.domain.model.AudioStreamOption
import com.example.domain.model.AudioTrackRole
import com.example.domain.model.ChannelDetails
import com.example.domain.model.ChannelItem
import com.example.domain.model.PageResult
import com.example.domain.model.RemotePlaylistItem
import com.example.domain.model.SearchDateFilter
import com.example.domain.model.SearchDurationFilter
import com.example.domain.model.SearchFilter
import com.example.domain.model.SearchResultItem
import com.example.domain.model.SearchResultsPage
import com.example.domain.model.SearchSortBy
import com.example.domain.model.SearchType
import com.example.domain.model.SubtitleOption
import com.example.domain.model.VideoDetails
import com.example.domain.model.VideoItem
import com.example.domain.model.VideoStreamOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.SubtitlesStream
import org.schabi.newpipe.extractor.stream.VideoStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * NewPipeExtractor-backed implementation of [YouTubeExtractorGateway].
 * All extraction/parsing details are isolated here so YouTube breaking changes
 * require updating only this file.
 */
@Singleton
class NewPipeExtractorGateway @Inject constructor() : YouTubeExtractorGateway {

    private val youtube = ServiceList.YouTube

    private data class CachedChannelPage(
        val handler: ListLinkHandler,
        val page: Page
    )

    private data class CachedSearchPage(
        val handler: SearchQueryHandler,
        val page: Page
    )

    private val channelPageCache = ConcurrentHashMap<String, CachedChannelPage>()
    private val searchPageCache = ConcurrentHashMap<String, CachedSearchPage>()

    override suspend fun getVideoDetails(videoUrlOrId: String): Result<VideoDetails> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = normalizeVideoUrl(videoUrlOrId)
                val info = StreamInfo.getInfo(youtube, url)
                val videoId = extractVideoId(info.url.ifBlank { url })
                val isShort = info.isShortFormContent ||
                    url.contains("/shorts/", ignoreCase = true) ||
                    info.duration in 1L..179L

                val videoItem = VideoItem(
                    id = videoId,
                    title = info.name.orEmpty(),
                    url = info.url.ifBlank { url },
                    thumbnailUrl = bestImageUrl(info.thumbnails),
                    durationSec = info.duration,
                    viewCount = info.viewCount,
                    uploadedAtText = info.textualUploadDate.orEmpty(),
                    uploadedAtEpoch = info.uploadDate?.offsetDateTime()?.toInstant()?.toEpochMilli() ?: 0L,
                    channelId = extractChannelId(info.uploaderUrl.orEmpty()),
                    channelName = info.uploaderName.orEmpty(),
                    channelUrl = info.uploaderUrl.orEmpty(),
                    channelAvatarUrl = bestImageUrl(info.uploaderAvatars),
                    isShort = isShort
                )

                val videoOnly = info.videoOnlyStreams
                    .orEmpty()
                    .filter { it.isUrl && it.content.isNotBlank() }
                    .map { it.toOption(isVideoOnly = true) }
                    .sortedWith(
                        compareByDescending<VideoStreamOption> { it.height }
                            .thenByDescending { it.codec.startsWith("avc", ignoreCase = true) }
                            .thenByDescending { it.fps }
                    )

                val muxed = info.videoStreams
                    .orEmpty()
                    .filter { it.isUrl && it.content.isNotBlank() }
                    .map { it.toOption(isVideoOnly = false) }
                    .sortedByDescending { it.height }

                // Sort audio streams: Original first, then non-dubbed, then Dubbed, then bitrate
                val audio = info.audioStreams
                    .orEmpty()
                    .filter { it.isUrl && it.content.isNotBlank() }
                    .map { it.toAudioOption() }
                    .sortedWith(
                        compareBy<AudioStreamOption> {
                            when (it.trackRole) {
                                AudioTrackRole.ORIGINAL -> 0
                                AudioTrackRole.UNKNOWN -> 1
                                AudioTrackRole.SECONDARY -> 2
                                AudioTrackRole.DUBBED -> 3
                                AudioTrackRole.DESCRIPTIVE -> 4
                            }
                        }
                            .thenByDescending { it.mimeType.contains("mp4", ignoreCase = true) }
                            .thenByDescending { it.bitrate }
                    )

                val subtitles = info.subtitles
                    .orEmpty()
                    .filter { it.isUrl && it.content.isNotBlank() }
                    .map { it.toSubtitleOption() }

                val related = info.relatedItems
                    .orEmpty()
                    .filterIsInstance<StreamInfoItem>()
                    .map { it.toDomain(sourceType = "related") }

                VideoDetails(
                    video = videoItem,
                    description = info.description?.content.orEmpty(),
                    subscriberCount = info.uploaderSubscriberCount,
                    likeCount = info.likeCount,
                    videoStreams = videoOnly,
                    audioStreams = audio,
                    muxedStreams = muxed,
                    subtitles = subtitles,
                    relatedVideos = related,
                    dashMpdUrl = info.dashMpdUrl.orEmpty(),
                    hlsUrl = info.hlsUrl.orEmpty()
                )
            }
        }

    override suspend fun getChannelDetails(channelUrlOrId: String): Result<ChannelDetails> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = normalizeChannelUrl(channelUrlOrId)
                val info = ChannelInfo.getInfo(youtube, url)
                val channelId = extractChannelId(info.url.ifBlank { url }).ifBlank { info.id }

                val channel = ChannelItem(
                    id = channelId,
                    name = info.name.orEmpty(),
                    url = info.url.ifBlank { url },
                    avatarUrl = bestImageUrl(info.avatars),
                    bannerUrl = bestImageUrl(info.banners),
                    subscriberCount = info.subscriberCount,
                    description = info.description.orEmpty()
                )

                val videosTab = findTab(info.tabs, ChannelTabs.VIDEOS) ?: info.tabs.firstOrNull()
                val playlistsTab = findTab(info.tabs, ChannelTabs.PLAYLISTS)
                val coursesTab = findTab(info.tabs, ChannelTabs.COURSES)
                val podcastsTab = findTab(info.tabs, ChannelTabs.PODCASTS)
                val liveTab = findTab(info.tabs, ChannelTabs.LIVESTREAMS)

                coroutineScope {
                    val videosDeferred = async {
                        if (videosTab == null) {
                            PageResult(emptyList(), null)
                        } else {
                            runCatching {
                                val tabInfo = ChannelTabInfo.getInfo(youtube, videosTab)
                                val nextToken = tabInfo.nextPage?.let { page ->
                                    val token = UUID.randomUUID().toString()
                                    channelPageCache[token] = CachedChannelPage(videosTab, page)
                                    token
                                }
                                val mapped = tabInfo.relatedItems
                                    .filterIsInstance<StreamInfoItem>()
                                    .map { item ->
                                        item.toDomain(
                                            fallbackChannelId = channelId,
                                            fallbackChannelName = channel.name,
                                            fallbackChannelUrl = channel.url,
                                            fallbackAvatarUrl = channel.avatarUrl,
                                            sourceType = "subscription"
                                        )
                                    }
                                PageResult(mapped, nextToken)
                            }.getOrDefault(PageResult(emptyList(), null))
                        }
                    }

                    val playlistsDeferred = async { fetchTabPlaylists(playlistsTab, "PLAYLIST") }
                    val coursesDeferred = async { fetchTabPlaylists(coursesTab, "COURSE") }
                    val podcastsDeferred = async { fetchTabPlaylists(podcastsTab, "PODCAST") }
                    val liveDeferred = async {
                        if (liveTab == null) emptyList() else runCatching {
                            ChannelTabInfo.getInfo(youtube, liveTab).relatedItems
                                .filterIsInstance<StreamInfoItem>()
                                .map {
                                    it.toDomain(
                                        fallbackChannelId = channelId,
                                        fallbackChannelName = channel.name,
                                        fallbackChannelUrl = channel.url,
                                        fallbackAvatarUrl = channel.avatarUrl,
                                        sourceType = "channel"
                                    )
                                }
                        }.getOrDefault(emptyList())
                    }

                    ChannelDetails(
                        channel = channel,
                        videos = videosDeferred.await(),
                        playlists = playlistsDeferred.await(),
                        courses = coursesDeferred.await(),
                        podcasts = podcastsDeferred.await(),
                        livestreams = liveDeferred.await()
                    )
                }
            }
        }

    private fun findTab(tabs: List<ListLinkHandler>, targetFilter: String): ListLinkHandler? =
        tabs.firstOrNull { tab ->
            tab.contentFilters.any { it.equals(targetFilter, ignoreCase = true) }
        }

    private fun fetchTabPlaylists(tab: ListLinkHandler?, typeTag: String): List<RemotePlaylistItem> {
        tab ?: return emptyList()
        return runCatching {
            val tabInfo = ChannelTabInfo.getInfo(youtube, tab)
            tabInfo.relatedItems
                .filterIsInstance<PlaylistInfoItem>()
                .map { it.toDomain(typeTag) }
        }.getOrDefault(emptyList())
    }

    override suspend fun getChannelVideosPage(
        channelUrlOrId: String,
        nextPageToken: String?
    ): Result<PageResult<VideoItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val cached = nextPageToken?.let { channelPageCache.remove(it) }
                ?: return@runCatching PageResult(emptyList(), null)

            val more: ListExtractor.InfoItemsPage<InfoItem> =
                ChannelTabInfo.getMoreItems(youtube, cached.handler, cached.page)
            val newToken = more.nextPage?.let { page ->
                val token = UUID.randomUUID().toString()
                channelPageCache[token] = CachedChannelPage(cached.handler, page)
                token
            }
            val channelId = extractChannelId(channelUrlOrId)
            val items = more.items
                .filterIsInstance<StreamInfoItem>()
                .map { it.toDomain(fallbackChannelId = channelId, sourceType = "subscription") }
            PageResult(items, newToken)
        }
    }

    override suspend fun getPlaylistVideos(playlistUrl: String): Result<List<VideoItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val info = PlaylistInfo.getInfo(youtube, playlistUrl)
                info.relatedItems
                    .filterIsInstance<StreamInfoItem>()
                    .map { it.toDomain(sourceType = "playlist") }
            }
        }

    override suspend fun search(
        query: String,
        filter: SearchFilter,
        nextPageToken: String?
    ): Result<SearchResultsPage> = withContext(Dispatchers.IO) {
        runCatching {
            if (nextPageToken != null) {
                val cached = searchPageCache.remove(nextPageToken)
                    ?: return@runCatching SearchResultsPage(emptyList(), null)
                val more = SearchInfo.getMoreItems(youtube, cached.handler, cached.page)
                val newToken = more.nextPage?.let { page ->
                    val token = UUID.randomUUID().toString()
                    searchPageCache[token] = CachedSearchPage(cached.handler, page)
                    token
                }
                val filtered = applyLocalSearchFilters(more.items.mapNotNull(::mapInfoItem), filter)
                return@runCatching SearchResultsPage(filtered, newToken)
            }

            val contentFilter = when (filter.type) {
                SearchType.VIDEOS -> listOf(YoutubeSearchQueryHandlerFactory.VIDEOS)
                SearchType.CHANNELS -> listOf(YoutubeSearchQueryHandlerFactory.CHANNELS)
                SearchType.PLAYLISTS -> listOf(YoutubeSearchQueryHandlerFactory.PLAYLISTS)
            }
            val sortFilter = when (filter.sortBy) {
                SearchSortBy.RELEVANCE -> ""
                SearchSortBy.DATE -> "upload_date"
                SearchSortBy.VIEWS -> "view_count"
            }

            val queryHandler = youtube.searchQHFactory.fromQuery(query, contentFilter, sortFilter)
            val searchInfo = SearchInfo.getInfo(youtube, queryHandler)
            val newToken = searchInfo.nextPage?.let { page ->
                val token = UUID.randomUUID().toString()
                searchPageCache[token] = CachedSearchPage(queryHandler, page)
                token
            }
            val mapped = searchInfo.relatedItems.mapNotNull(::mapInfoItem)
            SearchResultsPage(
                items = applyLocalSearchFilters(mapped, filter),
                nextPageToken = newToken
            )
        }
    }

    override suspend fun getSearchSuggestions(query: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (query.isBlank()) return@runCatching emptyList()
                youtube.suggestionExtractor.suggestionList(query)
                    .orEmpty()
                    .distinct()
                    .take(8)
            }
        }

    override suspend fun resolveChannelFromUrl(url: String): Result<ChannelItem> =
        withContext(Dispatchers.IO) {
            runCatching {
                val normalized = normalizeChannelUrl(url)
                val info = ChannelInfo.getInfo(youtube, normalized)
                val channelId = extractChannelId(info.url.ifBlank { normalized }).ifBlank { info.id }
                ChannelItem(
                    id = channelId,
                    name = info.name.orEmpty(),
                    url = info.url.ifBlank { normalized },
                    avatarUrl = bestImageUrl(info.avatars),
                    bannerUrl = bestImageUrl(info.banners),
                    subscriberCount = info.subscriberCount,
                    description = info.description.orEmpty()
                )
            }
        }

    private fun applyLocalSearchFilters(
        items: List<SearchResultItem>,
        filter: SearchFilter
    ): List<SearchResultItem> {
        val now = System.currentTimeMillis()
        return items.filter { result ->
            if (result !is SearchResultItem.Video) return@filter true
            val v = result.item
            if (filter.hideShorts && (v.isShort || v.durationSec in 1L..179L || v.url.contains("/shorts/", true))) {
                return@filter false
            }
            val durationOk = when (filter.duration) {
                SearchDurationFilter.ANY -> true
                SearchDurationFilter.MEDIUM -> v.durationSec in 180L..1200L
                SearchDurationFilter.LONG -> v.durationSec > 1200L
            }
            val dateOk = when (filter.date) {
                SearchDateFilter.ANY -> true
                SearchDateFilter.TODAY -> v.uploadedAtEpoch == 0L || v.uploadedAtEpoch >= now - 24L * 3600L * 1000L
                SearchDateFilter.THIS_WEEK -> v.uploadedAtEpoch == 0L || v.uploadedAtEpoch >= now - 7L * 24L * 3600L * 1000L
                SearchDateFilter.THIS_MONTH -> v.uploadedAtEpoch == 0L || v.uploadedAtEpoch >= now - 30L * 24L * 3600L * 1000L
            }
            durationOk && dateOk
        }.let { list ->
            when (filter.sortBy) {
                SearchSortBy.RELEVANCE -> list
                SearchSortBy.DATE -> list.sortedByDescending {
                    (it as? SearchResultItem.Video)?.item?.uploadedAtEpoch ?: 0L
                }
                SearchSortBy.VIEWS -> list.sortedByDescending {
                    (it as? SearchResultItem.Video)?.item?.viewCount ?: 0L
                }
            }
        }
    }

    private fun mapInfoItem(item: InfoItem): SearchResultItem? = when (item) {
        is StreamInfoItem -> SearchResultItem.Video(item.toDomain(sourceType = "search"))
        is ChannelInfoItem -> SearchResultItem.Channel(
            ChannelItem(
                id = extractChannelId(item.url),
                name = item.name.orEmpty(),
                url = item.url.orEmpty(),
                avatarUrl = bestImageUrl(item.thumbnails),
                subscriberCount = item.subscriberCount,
                description = item.description.orEmpty()
            )
        )
        is PlaylistInfoItem -> SearchResultItem.Playlist(item.toDomain("PLAYLIST"))
        else -> null
    }

    private fun StreamInfoItem.toDomain(
        fallbackChannelId: String = "",
        fallbackChannelName: String = "",
        fallbackChannelUrl: String = "",
        fallbackAvatarUrl: String = "",
        sourceType: String = "feed"
    ): VideoItem {
        val rawUrl = url.orEmpty()
        val videoId = extractVideoId(rawUrl)
        val uploaderUrlSafe = uploaderUrl.orEmpty().ifBlank { fallbackChannelUrl }
        val resolvedChannelId = extractChannelId(uploaderUrlSafe).ifBlank { fallbackChannelId }
        val shortFlag = isShortFormContent ||
            rawUrl.contains("/shorts/", ignoreCase = true) ||
            duration in 1L..179L

        return VideoItem(
            id = videoId,
            title = name.orEmpty(),
            url = rawUrl.ifBlank { "https://www.youtube.com/watch?v=$videoId" },
            thumbnailUrl = bestImageUrl(thumbnails),
            durationSec = duration,
            viewCount = viewCount,
            uploadedAtText = textualUploadDate.orEmpty(),
            uploadedAtEpoch = uploadDate?.offsetDateTime()?.toInstant()?.toEpochMilli() ?: 0L,
            channelId = resolvedChannelId,
            channelName = uploaderName.orEmpty().ifBlank { fallbackChannelName },
            channelUrl = uploaderUrlSafe,
            channelAvatarUrl = bestImageUrl(uploaderAvatars).ifBlank { fallbackAvatarUrl },
            isShort = shortFlag,
            sourceType = sourceType
        )
    }

    private fun PlaylistInfoItem.toDomain(typeTag: String): RemotePlaylistItem {
        val rawUrl = url.orEmpty()
        val id = rawUrl.substringAfter("list=", rawUrl)
        return RemotePlaylistItem(
            id = id,
            title = name.orEmpty(),
            url = rawUrl,
            thumbnailUrl = bestImageUrl(thumbnails),
            uploaderName = uploaderName.orEmpty(),
            streamCount = streamCount,
            playlistType = typeTag
        )
    }

    private fun VideoStream.toOption(isVideoOnly: Boolean): VideoStreamOption {
        val parsedHeight = if (height > 0) height else {
            resolution.orEmpty().filter { it.isDigit() }.toIntOrNull() ?: 360
        }
        return VideoStreamOption(
            url = content,
            resolution = resolution.orEmpty().ifBlank { "${parsedHeight}p" },
            height = parsedHeight,
            fps = fps,
            mimeType = format?.mimeType ?: "video/mp4",
            isVideoOnly = isVideoOnly,
            bitrate = bitrate,
            codec = codec.orEmpty()
        )
    }

    private fun AudioStream.toAudioOption(): AudioStreamOption {
        val role = when (audioTrackType) {
            AudioTrackType.ORIGINAL -> AudioTrackRole.ORIGINAL
            AudioTrackType.DUBBED -> AudioTrackRole.DUBBED
            AudioTrackType.DESCRIPTIVE -> AudioTrackRole.DESCRIPTIVE
            AudioTrackType.SECONDARY -> AudioTrackRole.SECONDARY
            null -> AudioTrackRole.UNKNOWN
        }
        return AudioStreamOption(
            url = content,
            bitrate = averageBitrate,
            mimeType = format?.mimeType ?: "audio/mp4",
            language = audioLocale?.language,
            trackId = audioTrackId.orEmpty(),
            trackName = audioTrackName.orEmpty(),
            trackRole = role,
            codec = codec.orEmpty()
        )
    }

    private fun SubtitlesStream.toSubtitleOption(): SubtitleOption = SubtitleOption(
        url = content,
        languageCode = languageTag.orEmpty().ifBlank { locale?.language ?: "und" },
        displayName = displayLanguageName.orEmpty().ifBlank { locale?.displayLanguage ?: "Subtitles" },
        mimeType = format?.mimeType ?: "text/vtt",
        isAutoGenerated = isAutoGenerated
    )

    private fun bestImageUrl(images: List<org.schabi.newpipe.extractor.Image>?): String {
        if (images.isNullOrEmpty()) return ""
        return images.maxByOrNull { it.width * it.height }?.url ?: images.first().url
    }

    companion object {
        fun normalizeVideoUrl(urlOrId: String): String {
            val trimmed = urlOrId.trim()
            return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                trimmed
            } else {
                "https://www.youtube.com/watch?v=$trimmed"
            }
        }

        fun normalizeChannelUrl(urlOrId: String): String {
            val trimmed = urlOrId.trim()
            return when {
                trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
                trimmed.startsWith("@") -> "https://www.youtube.com/$trimmed"
                trimmed.startsWith("UC") -> "https://www.youtube.com/channel/$trimmed"
                else -> "https://www.youtube.com/channel/$trimmed"
            }
        }

        fun extractVideoId(url: String): String {
            val trimmed = url.trim()
            return when {
                trimmed.contains("v=") -> trimmed.substringAfter("v=").substringBefore("&")
                trimmed.contains("youtu.be/") -> trimmed.substringAfter("youtu.be/").substringBefore("?")
                trimmed.contains("/shorts/") -> trimmed.substringAfter("/shorts/").substringBefore("?")
                else -> trimmed
            }
        }

        fun extractChannelId(url: String): String {
            val trimmed = url.trim()
            return when {
                trimmed.contains("/channel/") -> trimmed.substringAfter("/channel/").substringBefore("/").substringBefore("?")
                trimmed.contains("/@") -> "@" + trimmed.substringAfter("/@").substringBefore("/").substringBefore("?")
                trimmed.contains("/c/") -> trimmed.substringAfter("/c/").substringBefore("/").substringBefore("?")
                trimmed.contains("/user/") -> trimmed.substringAfter("/user/").substringBefore("/").substringBefore("?")
                else -> trimmed
            }
        }
    }
}
