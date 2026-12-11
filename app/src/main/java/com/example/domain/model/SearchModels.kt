package com.example.domain.model

enum class SearchType(val label: String) {
    VIDEOS("Видео"),
    CHANNELS("Каналы"),
    PLAYLISTS("Плейлисты")
}

enum class SearchDurationFilter(val label: String) {
    ANY("Любая"),
    MEDIUM("3–20 мин"),
    LONG("Более 20 мин")
}

enum class SearchDateFilter(val label: String) {
    ANY("За всё время"),
    TODAY("Сегодня"),
    THIS_WEEK("На этой неделе"),
    THIS_MONTH("В этом месяце")
}

enum class SearchSortBy(val label: String) {
    RELEVANCE("По релевантности"),
    DATE("По дате"),
    VIEWS("По просмотрам")
}

data class SearchFilter(
    val type: SearchType = SearchType.VIDEOS,
    val duration: SearchDurationFilter = SearchDurationFilter.ANY,
    val date: SearchDateFilter = SearchDateFilter.ANY,
    val sortBy: SearchSortBy = SearchSortBy.RELEVANCE,
    val hideShorts: Boolean = true
)

sealed interface SearchResultItem {
    data class Video(val item: VideoItem) : SearchResultItem
    data class Channel(val item: ChannelItem) : SearchResultItem
    data class Playlist(val item: RemotePlaylistItem) : SearchResultItem
}

data class SearchResultsPage(
    val items: List<SearchResultItem>,
    val nextPageToken: String? = null
)
