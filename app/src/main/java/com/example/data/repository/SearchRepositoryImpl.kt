package com.example.data.repository

import com.example.data.local.dao.SearchHistoryDao
import com.example.data.local.entity.SearchHistoryEntity
import com.example.domain.gateway.YouTubeExtractorGateway
import com.example.domain.model.SearchFilter
import com.example.domain.model.SearchResultItem
import com.example.domain.model.SearchResultsPage
import com.example.domain.repository.SearchRepository
import com.example.domain.usecase.FilterShortsUseCase
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SearchRepositoryImpl @Inject constructor(
    private val searchHistoryDao: SearchHistoryDao,
    private val extractorGateway: YouTubeExtractorGateway,
    private val filterShortsUseCase: FilterShortsUseCase
) : SearchRepository {

    override fun observeSearchHistory(): Flow<List<String>> =
        searchHistoryDao.observeQueries()

    override suspend fun saveSearchQuery(query: String) {
        val cleaned = query.trim()
        if (cleaned.isNotEmpty()) {
            searchHistoryDao.insert(SearchHistoryEntity(cleaned, System.currentTimeMillis()))
        }
    }

    override suspend fun deleteSearchQuery(query: String) {
        searchHistoryDao.delete(query)
    }

    override suspend fun clearSearchHistory() {
        searchHistoryDao.clearAll()
    }

    override suspend fun getSuggestions(query: String): List<String> =
        extractorGateway.getSearchSuggestions(query).getOrDefault(emptyList())

    override suspend fun search(
        query: String,
        filter: SearchFilter,
        nextPageToken: String?
    ): Result<SearchResultsPage> {
        return extractorGateway.search(query, filter, nextPageToken).map { page ->
            if (!filter.hideShorts) page
            else {
                page.copy(
                    items = page.items.filter { item ->
                        item !is SearchResultItem.Video || !filterShortsUseCase.isShort(item.item)
                    }
                )
            }
        }
    }
}
