package com.example.data.repository

import com.example.data.local.SettingsDataStore
import com.example.data.local.dao.ChannelDao
import com.example.data.local.dao.SmartCollectionDao
import com.example.data.local.dao.WatchLaterDao
import com.example.data.remote.CloudSyncManager
import com.example.domain.model.SearchFilter
import com.example.domain.model.SearchResultItem
import com.example.domain.model.SearchType
import com.example.domain.model.SmartCollectionRule
import com.example.domain.model.SmartCollectionTemplates
import com.example.domain.model.SmartCollectionWithVideos
import com.example.domain.repository.SearchRepository
import com.example.domain.repository.SmartCollectionRepository
import com.example.domain.repository.VideoRepository
import com.example.domain.usecase.EvaluateSmartCollectionUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SmartCollectionRepositoryImpl @Inject constructor(
    private val smartCollectionDao: SmartCollectionDao,
    private val videoRepository: VideoRepository,
    private val channelDao: ChannelDao,
    private val watchLaterDao: WatchLaterDao,
    private val searchRepository: SearchRepository,
    private val settingsDataStore: SettingsDataStore,
    private val evaluateSmartCollection: EvaluateSmartCollectionUseCase,
    private val cloudSyncManager: CloudSyncManager
) : SmartCollectionRepository {

    private val seedMutex = Mutex()

    override fun observeCollectionsWithVideos(): Flow<List<SmartCollectionWithVideos>> = combine(
        smartCollectionDao.observeCollections(),
        videoRepository.observeCachedVideos(),
        channelDao.observeSubscribedChannels(),
        watchLaterDao.observeWatchLaterIds(),
        settingsDataStore.settings
    ) { entities, allVideos, channels, watchLaterIds, settings ->
        val subIds = channels.map { it.channelId }.toSet()
        val wlSet = watchLaterIds.toSet()
        val thresholdFraction = settings.watchedThresholdPercent / 100f

        entities.map { entity ->
            val rule = entity.toDomain()
            val matched = evaluateSmartCollection(
                rule = rule,
                allVideos = allVideos,
                subscribedChannelIds = subIds,
                watchLaterIds = wlSet,
                watchedThresholdFraction = thresholdFraction
            )
            SmartCollectionWithVideos(rule = rule, videos = matched)
        }
    }

    override fun observeCollectionWithVideos(collectionId: Long): Flow<SmartCollectionWithVideos?> = combine(
        smartCollectionDao.observeCollection(collectionId),
        videoRepository.observeCachedVideos(),
        channelDao.observeSubscribedChannels(),
        watchLaterDao.observeWatchLaterIds(),
        settingsDataStore.settings
    ) { entity, allVideos, channels, watchLaterIds, settings ->
        entity ?: return@combine null
        val subIds = channels.map { it.channelId }.toSet()
        val wlSet = watchLaterIds.toSet()
        val thresholdFraction = settings.watchedThresholdPercent / 100f
        val rule = entity.toDomain()
        val matched = evaluateSmartCollection(
            rule = rule,
            allVideos = allVideos,
            subscribedChannelIds = subIds,
            watchLaterIds = wlSet,
            watchedThresholdFraction = thresholdFraction
        )
        SmartCollectionWithVideos(rule = rule, videos = matched)
    }

    override suspend fun seedDefaultsIfEmpty() {
        seedMutex.withLock {
            runCatching {
                if (settingsDataStore.isSmartCollectionsSeeded()) return
                if (smartCollectionDao.count() == 0) {
                    val now = System.currentTimeMillis()
                    val starters = SmartCollectionTemplates.presets.take(2)
                    starters.forEachIndexed { idx, tpl ->
                        val syncId = "sc_${tpl.title.hashCode().toUInt().toString(16)}"
                        val rule = SmartCollectionRule(
                            title = tpl.title,
                            description = tpl.description,
                            keywords = tpl.keywords,
                            channelFilter = tpl.channelFilter,
                            watchFilter = tpl.watchFilter,
                            sourceScope = tpl.sourceScope,
                            minDurationMin = tpl.minDurationMin,
                            createdAt = now - idx * 1000L,
                            updatedAt = now - idx * 1000L,
                            syncId = syncId
                        )
                        val insertedId = smartCollectionDao.upsert(rule.toEntity(now = now - idx * 1000L))
                        cloudSyncManager.syncSmartCollection(insertedId)
                    }
                }
                settingsDataStore.markSmartCollectionsSeeded()
            }
        }
    }

    override suspend fun createCollection(rule: SmartCollectionRule): Long {
        val now = System.currentTimeMillis()
        val syncId = rule.syncId.ifBlank {
            "sc_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        }
        val id = smartCollectionDao.upsert(rule.copy(id = 0L, syncId = syncId).toEntity(now))
        cloudSyncManager.syncSmartCollection(id)
        return id
    }

    override suspend fun updateCollection(rule: SmartCollectionRule) {
        val existing = if (rule.id > 0L) smartCollectionDao.getCollectionById(rule.id) else null
        val syncId = rule.syncId.ifBlank {
            existing?.syncId?.ifBlank { null }
                ?: "sc_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        }
        smartCollectionDao.upsert(rule.copy(syncId = syncId).toEntity(System.currentTimeMillis()))
        if (rule.id > 0L) {
            cloudSyncManager.syncSmartCollection(rule.id)
        }
    }

    override suspend fun deleteCollection(collectionId: Long) {
        val syncId = smartCollectionDao.getCollectionById(collectionId)?.syncId.orEmpty()
        smartCollectionDao.delete(collectionId)
        cloudSyncManager.deleteSmartCollection(syncId)
    }

    override suspend fun syncCollectionFromYouTube(collectionId: Long): Result<Int> = runCatching {
        val rule = smartCollectionDao.getCollectionById(collectionId)?.toDomain()
            ?: return@runCatching 0
        val queryParts = buildList {
            if (rule.channelFilter.isNotBlank()) add(rule.channelFilter.trim())
            if (rule.keywords.isNotEmpty()) add(rule.keywords.take(2).joinToString(" "))
        }
        val query = queryParts.joinToString(" ").trim()
        if (query.isBlank()) return@runCatching 0

        val page = searchRepository.search(
            query = query,
            filter = SearchFilter(
                type = SearchType.VIDEOS,
                hideShorts = true
            )
        ).getOrThrow()

        val foundVideos = page.items.filterIsInstance<SearchResultItem.Video>().map { it.item }
        if (foundVideos.isNotEmpty()) {
            videoRepository.cacheVideos(foundVideos, sourceType = "smart_search")
        }
        foundVideos.size
    }
}
