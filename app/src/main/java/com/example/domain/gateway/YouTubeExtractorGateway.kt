package com.example.domain.gateway

import com.example.domain.model.ChannelDetails
import com.example.domain.model.ChannelItem
import com.example.domain.model.PageResult
import com.example.domain.model.SearchFilter
import com.example.domain.model.SearchResultsPage
import com.example.domain.model.SponsorSegment
import com.example.domain.model.VideoDetails
import com.example.domain.model.VideoItem

/**
 * Isolated gateway for all YouTube data extraction & stream resolution.
 * Swapping or updating NewPipeExtractor only touches its implementation in data/remote.
 */
interface YouTubeExtractorGateway {
    suspend fun getVideoDetails(videoUrlOrId: String): Result<VideoDetails>
    suspend fun getChannelDetails(channelUrlOrId: String): Result<ChannelDetails>
    suspend fun getChannelVideosPage(channelUrlOrId: String, nextPageToken: String?): Result<PageResult<VideoItem>>
    suspend fun getPlaylistVideos(playlistUrl: String): Result<List<VideoItem>>
    suspend fun search(query: String, filter: SearchFilter, nextPageToken: String? = null): Result<SearchResultsPage>
    suspend fun getSearchSuggestions(query: String): Result<List<String>>
    suspend fun resolveChannelFromUrl(url: String): Result<ChannelItem>
}

interface SponsorBlockGateway {
    suspend fun getSkipSegments(videoId: String): List<SponsorSegment>
}
