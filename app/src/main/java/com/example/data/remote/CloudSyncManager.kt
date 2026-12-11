package com.example.data.remote

import com.example.data.local.SettingsDataStore
import com.example.data.local.dao.ChannelDao
import com.example.data.local.dao.HistoryDao
import com.example.data.local.dao.PlaylistDao
import com.example.data.local.dao.SmartCollectionDao
import com.example.data.local.dao.VideoDao
import com.example.data.local.dao.WatchLaterDao
import com.example.data.local.entity.ChannelEntity
import com.example.data.local.entity.PlaylistEntity
import com.example.data.local.entity.PlaylistItemEntity
import com.example.data.local.entity.SmartCollectionEntity
import com.example.data.local.entity.VideoEntity
import com.example.data.local.entity.WatchHistoryEntity
import com.example.data.local.entity.WatchLaterEntity
import com.example.data.repository.toDomain
import com.example.domain.model.AccentPreset
import com.example.domain.model.CloudSyncStatus
import com.example.domain.model.SmartSourceScope
import com.example.domain.model.SmartWatchFilter
import com.example.domain.model.ThemeMode
import com.example.domain.model.VideoItem
import com.example.domain.model.VideoQualityPreference
import com.example.domain.model.WatchedDisplayMode
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import java.util.Date
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CloudSyncManager @Inject constructor(
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore,
    private val channelDao: ChannelDao,
    private val videoDao: VideoDao,
    private val historyDao: HistoryDao,
    private val watchLaterDao: WatchLaterDao,
    private val playlistDao: PlaylistDao,
    private val smartCollectionDao: SmartCollectionDao,
    private val settingsDataStore: SettingsDataStore
) {
    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (throwable !is CancellationException) {
            handleFirestoreError(throwable, OperationType.WRITE, activeUid?.let { "users/$it" }, auth)
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)

    private val _syncStatus = MutableStateFlow<CloudSyncStatus>(CloudSyncStatus.Idle)
    val syncStatus: StateFlow<CloudSyncStatus> = _syncStatus.asStateFlow()

    @Volatile
    private var activeUid: String? = null
    private var syncJob: Job? = null
    private val listeners = mutableListOf<ListenerRegistration>()

    @Synchronized
    fun startSync(user: FirebaseUser) {
        if (activeUid == user.uid && (syncJob?.isActive == true || listeners.isNotEmpty())) return
        stopSync()
        activeUid = user.uid
        _syncStatus.value = CloudSyncStatus.Syncing

        syncJob = scope.launch {
            var firstFailure: Pair<String, Throwable>? = null
            try {
                runCatching { ensureUserProfile(user) }.onFailure { err ->
                    if (err is CancellationException) throw err
                    firstFailure = "users/${user.uid}" to err
                }

                val pushFailure = pushAllLocalSnapshot(user.uid)
                if (firstFailure == null && pushFailure != null) {
                    firstFailure = pushFailure
                }

                if (isActive && activeUid == user.uid) {
                    attachListeners(user.uid)
                }

                if (firstFailure == null) {
                    _syncStatus.value = CloudSyncStatus.Synced(System.currentTimeMillis())
                } else {
                    val (failedPath, err) = firstFailure
                    handleFirestoreError(err, OperationType.WRITE, failedPath, auth)
                    _syncStatus.value = CloudSyncStatus.Error(formatFriendlyFirestoreError(err, failedPath))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                handleFirestoreError(t, OperationType.WRITE, "users/${user.uid}", auth)
                _syncStatus.value = CloudSyncStatus.Error(formatFriendlyFirestoreError(t, "users/${user.uid}"))
            }
        }
    }

    @Synchronized
    fun stopSync() {
        activeUid = null
        syncJob?.cancel()
        syncJob = null
        listeners.forEach { reg -> runCatching { reg.remove() } }
        listeners.clear()
        _syncStatus.value = CloudSyncStatus.Idle
    }

    suspend fun syncNow(): Result<Unit> {
        val user = auth.currentUser
            ?: return Result.failure(IllegalStateException("Пользователь не авторизован"))
        if (activeUid != user.uid) {
            synchronized(this) {
                activeUid = user.uid
            }
        }
        _syncStatus.value = CloudSyncStatus.Syncing
        return try {
            ensureUserProfile(user)
            val pushFailure = pushAllLocalSnapshot(user.uid)
            if (listeners.isEmpty()) {
                attachListeners(user.uid)
            }
            if (pushFailure != null) {
                val (failedPath, err) = pushFailure
                handleFirestoreError(err, OperationType.WRITE, failedPath, auth)
                _syncStatus.value = CloudSyncStatus.Error(formatFriendlyFirestoreError(err, failedPath))
                Result.failure(err)
            } else {
                _syncStatus.value = CloudSyncStatus.Synced(System.currentTimeMillis())
                Result.success(Unit)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val path = "users/${user.uid}"
            handleFirestoreError(t, OperationType.WRITE, path, auth)
            _syncStatus.value = CloudSyncStatus.Error(formatFriendlyFirestoreError(t, path))
            Result.failure(t)
        }
    }

    private suspend fun ensureUserProfile(user: FirebaseUser) {
        val uid = user.uid
        val path = "users/$uid"
        val ref = firestore.collection("users").document(uid)
        val fields = mapOf<String, Any?>(
            "uid" to uid,
            "displayName" to (user.displayName?.take(120) ?: ""),
            "email" to (user.email?.take(200) ?: ""),
            "photoUrl" to user.photoUrl?.toString()?.take(500)
        ).filterValues { it != null }.mapValues { it.value!! }

        upsertPreservingCreatedAt(ref, path, fields)
    }

    @Synchronized
    private fun attachListeners(uid: String) {
        if (activeUid != uid) return
        if (listeners.isNotEmpty()) {
            listeners.forEach { reg -> runCatching { reg.remove() } }
            listeners.clear()
        }
        val userDoc = firestore.collection("users").document(uid)

        // 1. Settings listener
        listeners += userDoc.collection("settings").document("preferences")
            .addSnapshotListener(MetadataChanges.EXCLUDE) { doc, err ->
                if (activeUid != uid) return@addSnapshotListener
                if (err != null) {
                    handleFirestoreError(err, OperationType.GET, "users/$uid/settings/preferences", auth)
                    return@addSnapshotListener
                }
                if (doc != null && doc.exists() && !doc.metadata.hasPendingWrites()) {
                    launchListenerUpdate(uid, "users/$uid/settings/preferences") { applyCloudSettings(doc) }
                }
            }

        // 2. Subscriptions listener
        listeners += userDoc.collection("subscriptions")
            .addSnapshotListener(MetadataChanges.EXCLUDE) { snap, err ->
                if (activeUid != uid) return@addSnapshotListener
                if (err != null) {
                    handleFirestoreError(err, OperationType.LIST, "users/$uid/subscriptions", auth)
                    return@addSnapshotListener
                }
                if (snap != null && !snap.metadata.hasPendingWrites()) {
                    launchListenerUpdate(uid, "users/$uid/subscriptions") { applyCloudSubscriptions(snap.documents) }
                }
            }

        // 3. Watch Later listener
        listeners += userDoc.collection("watchLater")
            .addSnapshotListener(MetadataChanges.EXCLUDE) { snap, err ->
                if (activeUid != uid) return@addSnapshotListener
                if (err != null) {
                    handleFirestoreError(err, OperationType.LIST, "users/$uid/watchLater", auth)
                    return@addSnapshotListener
                }
                if (snap != null && !snap.metadata.hasPendingWrites()) {
                    launchListenerUpdate(uid, "users/$uid/watchLater") { applyCloudWatchLater(snap.documents) }
                }
            }

        // 4. History listener
        listeners += userDoc.collection("history")
            .addSnapshotListener(MetadataChanges.EXCLUDE) { snap, err ->
                if (activeUid != uid) return@addSnapshotListener
                if (err != null) {
                    handleFirestoreError(err, OperationType.LIST, "users/$uid/history", auth)
                    return@addSnapshotListener
                }
                if (snap != null && !snap.metadata.hasPendingWrites()) {
                    launchListenerUpdate(uid, "users/$uid/history") { applyCloudHistory(snap.documents) }
                }
            }

        // 5. Playlists listener
        listeners += userDoc.collection("playlists")
            .addSnapshotListener(MetadataChanges.EXCLUDE) { snap, err ->
                if (activeUid != uid) return@addSnapshotListener
                if (err != null) {
                    handleFirestoreError(err, OperationType.LIST, "users/$uid/playlists", auth)
                    return@addSnapshotListener
                }
                if (snap != null && !snap.metadata.hasPendingWrites()) {
                    launchListenerUpdate(uid, "users/$uid/playlists") { applyCloudPlaylists(uid, snap.documents) }
                }
            }

        // 6. Smart Collections listener
        listeners += userDoc.collection("smartCollections")
            .addSnapshotListener(MetadataChanges.EXCLUDE) { snap, err ->
                if (activeUid != uid) return@addSnapshotListener
                if (err != null) {
                    handleFirestoreError(err, OperationType.LIST, "users/$uid/smartCollections", auth)
                    return@addSnapshotListener
                }
                if (snap != null && !snap.metadata.hasPendingWrites()) {
                    launchListenerUpdate(uid, "users/$uid/smartCollections") { applyCloudSmartCollections(snap.documents) }
                }
            }
    }

    private fun launchListenerUpdate(uid: String, path: String, block: suspend () -> Unit) {
        scope.launch {
            if (activeUid != uid) return@launch
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                handleFirestoreError(t, OperationType.GET, path, auth)
            }
        }
    }

    private suspend fun pushAllLocalSnapshot(uid: String): Pair<String, Throwable>? {
        var firstError: Pair<String, Throwable>? = null

        suspend fun guard(path: String, block: suspend () -> Unit) {
            runCatching { block() }.onFailure { err ->
                if (err is CancellationException) throw err
                handleFirestoreError(err, OperationType.WRITE, path, auth)
                if (firstError == null) firstError = path to err
            }
        }

        guard("users/$uid/settings/preferences") { pushSettingsForUid(uid) }

        val subs = runCatching { channelDao.getSubscribedChannels() }.getOrDefault(emptyList())
        subs.forEach { ch ->
            guard("users/$uid/subscriptions/${safeDocId(ch.channelId)}") {
                syncSubscriptionForUid(uid, ch)
            }
        }

        val wlEntries = runCatching { watchLaterDao.getWatchLaterSnapshot() }.getOrDefault(emptyList())
        if (wlEntries.isNotEmpty()) {
            val videos = getVideosByIdsChunked(wlEntries.map { it.videoId })
            wlEntries.forEach { wl ->
                val v = videos[wl.videoId] ?: return@forEach
                guard("users/$uid/watchLater/${safeDocId(wl.videoId)}") {
                    syncWatchLaterForUid(uid, v.toDomain(isInWatchLater = true), wl.addedAt)
                }
            }
        }

        val historyEntries = runCatching { historyDao.getHistorySnapshot() }.getOrDefault(emptyList())
        if (historyEntries.isNotEmpty()) {
            val videos = getVideosByIdsChunked(historyEntries.map { it.videoId })
            historyEntries.forEach { h ->
                val v = videos[h.videoId] ?: return@forEach
                guard("users/$uid/history/${safeDocId(h.videoId)}") {
                    syncHistoryForUid(uid, v.toDomain(), h.positionSec, h.watchCount, h.watchedAt)
                }
            }
        }

        val playlists = runCatching { playlistDao.getPlaylistsSnapshot() }.getOrDefault(emptyList())
        playlists.forEach { pl ->
            guard("users/$uid/playlists/${safeDocId(pl.syncId.ifBlank { pl.playlistId.toString() })}") {
                syncPlaylistForUid(uid, pl.playlistId)
            }
        }

        val collections = runCatching { smartCollectionDao.getCollectionsSnapshot() }.getOrDefault(emptyList())
        collections.forEach { sc ->
            guard("users/$uid/smartCollections/${safeDocId(sc.syncId.ifBlank { sc.collectionId.toString() })}") {
                syncSmartCollectionForUid(uid, sc.collectionId)
            }
        }

        return firstError
    }

    private suspend fun getVideosByIdsChunked(ids: List<String>): Map<String, VideoEntity> {
        if (ids.isEmpty()) return emptyMap()
        val map = linkedMapOf<String, VideoEntity>()
        ids.distinct().chunked(500).forEach { batch ->
            videoDao.getVideosByIds(batch).forEach { entity ->
                map[entity.videoId] = entity
            }
        }
        return map
    }

    // ---- Outbound push helpers called by repositories ----

    suspend fun pushSettings() {
        val uid = auth.currentUser?.uid ?: return
        runCatching { pushSettingsForUid(uid) }
            .onFailure {
                if (it is CancellationException) throw it
                handleFirestoreError(it, OperationType.WRITE, "users/$uid/settings/preferences", auth)
            }
    }

    private suspend fun pushSettingsForUid(uid: String) {
        val s = settingsDataStore.settings.first()
        val ref = firestore.collection("users").document(uid)
            .collection("settings").document("preferences")
        val payload = mapOf<String, Any>(
            "themeMode" to s.themeMode.name,
            "accentPreset" to s.accentPreset.name,
            "dynamicColor" to s.dynamicColor,
            "defaultPlaybackQuality" to s.defaultPlaybackQuality.name,
            "defaultDownloadQuality" to s.defaultDownloadQuality.name,
            "wifiOnlyDownloads" to s.wifiOnlyDownloads,
            "sponsorBlockEnabled" to s.sponsorBlockEnabled,
            "watchHistoryEnabled" to s.watchHistoryEnabled,
            "preferOriginalAudio" to s.preferOriginalAudio,
            "watchedDisplayMode" to s.watchedDisplayMode.name,
            "watchedThresholdPercent" to s.watchedThresholdPercent.coerceIn(50, 99),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        withTimeout(FIRESTORE_OP_TIMEOUT_MS) {
            ref.set(payload).await()
        }
    }

    suspend fun syncSubscription(channelId: String) {
        val uid = auth.currentUser?.uid ?: return
        val entity = channelDao.getChannelById(channelId) ?: return
        if (!entity.isSubscribed) {
            deleteSubscription(channelId)
            return
        }
        runCatching { syncSubscriptionForUid(uid, entity) }
            .onFailure {
                if (it is CancellationException) throw it
                handleFirestoreError(it, OperationType.WRITE, "users/$uid/subscriptions/$channelId", auth)
            }
    }

    private suspend fun syncSubscriptionForUid(uid: String, ch: ChannelEntity) {
        val docId = safeDocId(ch.channelId)
        val ref = firestore.collection("users").document(uid)
            .collection("subscriptions").document(docId)
        val fields = mapOf<String, Any>(
            "channelId" to docId,
            "rawChannelId" to ch.channelId.take(128),
            "name" to ch.name.take(200).ifBlank { docId },
            "url" to ch.url.take(500),
            "avatarUrl" to ch.avatarUrl.take(500),
            "subscriberCount" to ch.subscriberCount.coerceAtLeast(-1L),
            "notificationsEnabled" to ch.notificationsEnabled,
            "subscribedAt" to ch.subscribedAt.coerceAtLeast(0L)
        )
        upsertPreservingCreatedAt(ref, "users/$uid/subscriptions/$docId", fields)
    }

    suspend fun deleteSubscription(channelId: String) {
        val uid = auth.currentUser?.uid ?: return
        val docId = safeDocId(channelId)
        runCatching {
            withTimeout(FIRESTORE_OP_TIMEOUT_MS) {
                firestore.collection("users").document(uid)
                    .collection("subscriptions").document(docId)
                    .delete().await()
            }
        }.onFailure {
            if (it is CancellationException) throw it
            handleFirestoreError(it, OperationType.DELETE, "users/$uid/subscriptions/$docId", auth)
        }
    }

    suspend fun syncWatchLater(video: VideoItem, addedAt: Long = System.currentTimeMillis()) {
        val uid = auth.currentUser?.uid ?: return
        runCatching { syncWatchLaterForUid(uid, video, addedAt) }
            .onFailure {
                if (it is CancellationException) throw it
                handleFirestoreError(it, OperationType.WRITE, "users/$uid/watchLater/${video.id}", auth)
            }
    }

    private suspend fun syncWatchLaterForUid(uid: String, video: VideoItem, addedAt: Long) {
        val docId = safeDocId(video.id)
        val ref = firestore.collection("users").document(uid)
            .collection("watchLater").document(docId)
        val fields = mapOf<String, Any>(
            "videoId" to docId,
            "title" to video.title.take(300).ifBlank { docId },
            "url" to video.url.take(500),
            "thumbnailUrl" to video.thumbnailUrl.take(500),
            "durationSec" to video.durationSec.coerceAtLeast(0L),
            "viewCount" to video.viewCount.coerceAtLeast(-1L),
            "uploadedAtText" to video.uploadedAtText.take(100),
            "uploadedAtEpoch" to video.uploadedAtEpoch.coerceAtLeast(0L),
            "channelId" to video.channelId.take(128),
            "channelName" to video.channelName.take(200),
            "channelUrl" to video.channelUrl.take(500),
            "channelAvatarUrl" to video.channelAvatarUrl.take(500),
            "addedAt" to addedAt.coerceAtLeast(0L)
        )
        upsertPreservingCreatedAt(ref, "users/$uid/watchLater/$docId", fields)
    }

    suspend fun deleteWatchLater(videoId: String) {
        val uid = auth.currentUser?.uid ?: return
        val docId = safeDocId(videoId)
        runCatching {
            withTimeout(FIRESTORE_OP_TIMEOUT_MS) {
                firestore.collection("users").document(uid)
                    .collection("watchLater").document(docId)
                    .delete().await()
            }
        }.onFailure {
            if (it is CancellationException) throw it
            handleFirestoreError(it, OperationType.DELETE, "users/$uid/watchLater/$docId", auth)
        }
    }

    suspend fun syncHistory(video: VideoItem, positionSec: Long, watchCount: Int, watchedAt: Long) {
        val uid = auth.currentUser?.uid ?: return
        runCatching { syncHistoryForUid(uid, video, positionSec, watchCount, watchedAt) }
            .onFailure {
                if (it is CancellationException) throw it
                handleFirestoreError(it, OperationType.WRITE, "users/$uid/history/${video.id}", auth)
            }
    }

    private suspend fun syncHistoryForUid(
        uid: String,
        video: VideoItem,
        positionSec: Long,
        watchCount: Int,
        watchedAt: Long
    ) {
        val docId = safeDocId(video.id)
        val ref = firestore.collection("users").document(uid)
            .collection("history").document(docId)
        val fields = mapOf<String, Any>(
            "videoId" to docId,
            "title" to video.title.take(300).ifBlank { docId },
            "url" to video.url.take(500),
            "thumbnailUrl" to video.thumbnailUrl.take(500),
            "durationSec" to video.durationSec.coerceAtLeast(0L),
            "channelId" to video.channelId.take(128),
            "channelName" to video.channelName.take(200),
            "channelAvatarUrl" to video.channelAvatarUrl.take(500),
            "positionSec" to positionSec.coerceAtLeast(0L),
            "watchCount" to watchCount.coerceAtLeast(1),
            "watchedAt" to watchedAt.coerceAtLeast(0L)
        )
        upsertPreservingCreatedAt(ref, "users/$uid/history/$docId", fields)
    }

    suspend fun deleteHistory(videoId: String) {
        val uid = auth.currentUser?.uid ?: return
        val docId = safeDocId(videoId)
        runCatching {
            withTimeout(FIRESTORE_OP_TIMEOUT_MS) {
                firestore.collection("users").document(uid)
                    .collection("history").document(docId)
                    .delete().await()
            }
        }.onFailure {
            if (it is CancellationException) throw it
            handleFirestoreError(it, OperationType.DELETE, "users/$uid/history/$docId", auth)
        }
    }

    suspend fun clearAllHistory() {
        val uid = auth.currentUser?.uid ?: return
        runCatching {
            withTimeout(FIRESTORE_OP_TIMEOUT_MS) {
                val docs = firestore.collection("users").document(uid)
                    .collection("history").get().await().documents
                docs.chunked(400).forEach { chunk ->
                    val batch = firestore.batch()
                    chunk.forEach { batch.delete(it.reference) }
                    batch.commit().await()
                }
            }
        }.onFailure {
            if (it is CancellationException) throw it
            handleFirestoreError(it, OperationType.DELETE, "users/$uid/history", auth)
        }
    }

    suspend fun syncPlaylist(playlistId: Long) {
        val uid = auth.currentUser?.uid ?: return
        runCatching { syncPlaylistForUid(uid, playlistId) }
            .onFailure {
                if (it is CancellationException) throw it
                handleFirestoreError(it, OperationType.WRITE, "users/$uid/playlists/$playlistId", auth)
            }
    }

    private suspend fun syncPlaylistForUid(uid: String, playlistId: Long) {
        val pl = playlistDao.getPlaylistById(playlistId) ?: return
        val syncId = pl.syncId.ifBlank {
            val generated = "pl_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            playlistDao.updateSyncId(playlistId, generated)
            generated
        }
        val items = playlistDao.getPlaylistItems(playlistId)
        val videos = getVideosByIdsChunked(items.map { it.videoId })

        val previewThumb = items.firstOrNull()?.let { videos[it.videoId]?.thumbnailUrl }?.take(500)
        val docId = safeDocId(syncId)
        val plRef = firestore.collection("users").document(uid)
            .collection("playlists").document(docId)

        val plFields = mutableMapOf<String, Any>(
            "playlistSyncId" to docId,
            "title" to pl.title.take(150).ifBlank { "Плейлист" },
            "videoIds" to items.take(200).map { safeDocId(it.videoId) }
        )
        if (!previewThumb.isNullOrBlank()) {
            plFields["previewThumbnailUrl"] = previewThumb
        }
        upsertPreservingCreatedAt(plRef, "users/$uid/playlists/$docId", plFields)

        items.take(200).forEach { item ->
            val v = videos[item.videoId] ?: return@forEach
            val vidDoc = safeDocId(v.videoId)
            val itemRef = plRef.collection("items").document(vidDoc)
            val itemFields = mapOf<String, Any>(
                "videoId" to vidDoc,
                "title" to v.title.take(300).ifBlank { vidDoc },
                "url" to v.url.take(500),
                "thumbnailUrl" to v.thumbnailUrl.take(500),
                "durationSec" to v.durationSec.coerceAtLeast(0L),
                "channelId" to v.channelId.take(128),
                "channelName" to v.channelName.take(200),
                "channelAvatarUrl" to v.channelAvatarUrl.take(500),
                "sortOrder" to item.sortOrder.coerceAtLeast(0),
                "addedAt" to item.addedAt.coerceAtLeast(0L)
            )
            upsertPreservingCreatedAt(itemRef, "users/$uid/playlists/$docId/items/$vidDoc", itemFields)
        }
    }

    suspend fun deletePlaylist(syncId: String) {
        if (syncId.isBlank()) return
        val uid = auth.currentUser?.uid ?: return
        val docId = safeDocId(syncId)
        runCatching {
            withTimeout(FIRESTORE_OP_TIMEOUT_MS) {
                val plRef = firestore.collection("users").document(uid)
                    .collection("playlists").document(docId)
                val itemDocs = plRef.collection("items").get().await().documents
                itemDocs.chunked(400).forEach { chunk ->
                    val batch = firestore.batch()
                    chunk.forEach { batch.delete(it.reference) }
                    batch.commit().await()
                }
                plRef.delete().await()
            }
        }.onFailure {
            if (it is CancellationException) throw it
            handleFirestoreError(it, OperationType.DELETE, "users/$uid/playlists/$docId", auth)
        }
    }

    suspend fun deletePlaylistItem(playlistSyncId: String, videoId: String) {
        if (playlistSyncId.isBlank()) return
        val uid = auth.currentUser?.uid ?: return
        val plDocId = safeDocId(playlistSyncId)
        val vidDocId = safeDocId(videoId)
        runCatching {
            withTimeout(FIRESTORE_OP_TIMEOUT_MS) {
                firestore.collection("users").document(uid)
                    .collection("playlists").document(plDocId)
                    .collection("items").document(vidDocId)
                    .delete().await()
            }
        }.onFailure {
            if (it is CancellationException) throw it
            handleFirestoreError(it, OperationType.DELETE, "users/$uid/playlists/$plDocId/items/$vidDocId", auth)
        }
    }

    suspend fun syncSmartCollection(collectionId: Long) {
        val uid = auth.currentUser?.uid ?: return
        runCatching { syncSmartCollectionForUid(uid, collectionId) }
            .onFailure {
                if (it is CancellationException) throw it
                handleFirestoreError(it, OperationType.WRITE, "users/$uid/smartCollections/$collectionId", auth)
            }
    }

    private suspend fun syncSmartCollectionForUid(uid: String, collectionId: Long) {
        val entity = smartCollectionDao.getCollectionById(collectionId) ?: return
        val syncId = entity.syncId.ifBlank {
            val slug = "sc_${entity.title.hashCode().toUInt().toString(16)}"
            smartCollectionDao.updateSyncId(collectionId, slug)
            slug
        }
        val docId = safeDocId(syncId)
        val ref = firestore.collection("users").document(uid)
            .collection("smartCollections").document(docId)
        val keywords = entity.keywordsCsv.split(',').map { it.trim() }.filter { it.isNotBlank() }.take(25)
        val fields = mapOf<String, Any>(
            "collectionSyncId" to docId,
            "title" to entity.title.take(150).ifBlank { "Коллекция" },
            "description" to entity.description.take(400),
            "keywords" to keywords,
            "channelFilter" to entity.channelFilter.take(150),
            "watchFilter" to (runCatching { SmartWatchFilter.valueOf(entity.watchFilter).name }.getOrDefault(SmartWatchFilter.ANY.name)),
            "sourceScope" to (runCatching { SmartSourceScope.valueOf(entity.sourceScope).name }.getOrDefault(SmartSourceScope.ALL_LOCAL.name)),
            "minDurationMin" to entity.minDurationMin.coerceIn(0, 1440),
            "maxDurationMin" to entity.maxDurationMin.coerceIn(0, 1440),
            "pinned" to entity.isPinned
        )
        upsertPreservingCreatedAt(ref, "users/$uid/smartCollections/$docId", fields)
    }

    suspend fun deleteSmartCollection(syncId: String) {
        if (syncId.isBlank()) return
        val uid = auth.currentUser?.uid ?: return
        val docId = safeDocId(syncId)
        runCatching {
            withTimeout(FIRESTORE_OP_TIMEOUT_MS) {
                firestore.collection("users").document(uid)
                    .collection("smartCollections").document(docId)
                    .delete().await()
            }
        }.onFailure {
            if (it is CancellationException) throw it
            handleFirestoreError(it, OperationType.DELETE, "users/$uid/smartCollections/$docId", auth)
        }
    }

    // ---- Inbound snapshot applicators ----

    private suspend fun applyCloudSettings(doc: DocumentSnapshot) {
        val current = settingsDataStore.settings.first()
        doc.safeString("themeMode")?.let { raw ->
            ThemeMode.entries.firstOrNull { it.name == raw }?.let {
                if (it != current.themeMode) settingsDataStore.setThemeMode(it)
            }
        }
        doc.safeString("accentPreset")?.let { raw ->
            AccentPreset.entries.firstOrNull { it.name == raw }?.let {
                if (it != current.accentPreset) settingsDataStore.setAccentPreset(it)
            }
        }
        doc.safeBoolean("dynamicColor")?.let {
            if (it != current.dynamicColor) settingsDataStore.setDynamicColor(it)
        }
        doc.safeString("defaultPlaybackQuality")?.let { raw ->
            VideoQualityPreference.entries.firstOrNull { it.name == raw }?.let {
                if (it != current.defaultPlaybackQuality) settingsDataStore.setDefaultPlaybackQuality(it)
            }
        }
        doc.safeString("defaultDownloadQuality")?.let { raw ->
            VideoQualityPreference.entries.firstOrNull { it.name == raw }?.let {
                if (it != current.defaultDownloadQuality) settingsDataStore.setDefaultDownloadQuality(it)
            }
        }
        doc.safeBoolean("wifiOnlyDownloads")?.let {
            if (it != current.wifiOnlyDownloads) settingsDataStore.setWifiOnlyDownloads(it)
        }
        doc.safeBoolean("sponsorBlockEnabled")?.let {
            if (it != current.sponsorBlockEnabled) settingsDataStore.setSponsorBlockEnabled(it)
        }
        doc.safeBoolean("watchHistoryEnabled")?.let {
            if (it != current.watchHistoryEnabled) settingsDataStore.setWatchHistoryEnabled(it)
        }
        doc.safeBoolean("preferOriginalAudio")?.let {
            if (it != current.preferOriginalAudio) settingsDataStore.setPreferOriginalAudio(it)
        }
        doc.safeString("watchedDisplayMode")?.let { raw ->
            WatchedDisplayMode.entries.firstOrNull { it.name == raw }?.let {
                if (it != current.watchedDisplayMode) settingsDataStore.setWatchedDisplayMode(it)
            }
        }
        doc.safeLong("watchedThresholdPercent")?.toInt()?.coerceIn(50, 99)?.let {
            if (it != current.watchedThresholdPercent) settingsDataStore.setWatchedThresholdPercent(it)
        }
    }

    private suspend fun applyCloudSubscriptions(docs: List<DocumentSnapshot>) {
        docs.forEach { doc ->
            val channelId = doc.safeString("rawChannelId")?.takeIf { it.isNotBlank() }
                ?: doc.safeString("channelId")
                ?: doc.id
            val name = doc.safeString("name") ?: return@forEach
            val url = doc.safeString("url").orEmpty()
            val avatarUrl = doc.safeString("avatarUrl").orEmpty()
            val subCount = doc.safeLong("subscriberCount") ?: -1L
            val bell = doc.safeBoolean("notificationsEnabled") ?: false
            val subAt = doc.safeLong("subscribedAt") ?: System.currentTimeMillis()
            val existing = channelDao.getChannelById(channelId)
            channelDao.upsertChannel(
                ChannelEntity(
                    channelId = channelId,
                    name = name,
                    url = url.ifBlank { existing?.url.orEmpty() },
                    avatarUrl = avatarUrl.ifBlank { existing?.avatarUrl.orEmpty() },
                    bannerUrl = existing?.bannerUrl.orEmpty(),
                    subscriberCount = if (subCount >= 0L) subCount else (existing?.subscriberCount ?: -1L),
                    description = existing?.description.orEmpty(),
                    isSubscribed = true,
                    notificationsEnabled = bell,
                    subscribedAt = subAt,
                    lastSyncedAt = existing?.lastSyncedAt ?: 0L
                )
            )
        }
    }

    private suspend fun applyCloudWatchLater(docs: List<DocumentSnapshot>) {
        docs.forEach { doc ->
            val videoId = doc.safeString("videoId") ?: doc.id
            val title = doc.safeString("title") ?: return@forEach
            val existing = videoDao.getVideoById(videoId)
            if (existing == null) {
                videoDao.upsertVideo(
                    VideoEntity(
                        videoId = videoId,
                        title = title,
                        url = doc.safeString("url").orEmpty().ifBlank { "https://www.youtube.com/watch?v=$videoId" },
                        channelId = doc.safeString("channelId").orEmpty(),
                        channelName = doc.safeString("channelName").orEmpty(),
                        channelUrl = doc.safeString("channelUrl").orEmpty(),
                        channelAvatarUrl = doc.safeString("channelAvatarUrl").orEmpty(),
                        thumbnailUrl = doc.safeString("thumbnailUrl").orEmpty(),
                        durationSec = doc.safeLong("durationSec") ?: 0L,
                        viewCount = doc.safeLong("viewCount") ?: -1L,
                        uploadedAtText = doc.safeString("uploadedAtText").orEmpty(),
                        uploadedAtEpoch = doc.safeLong("uploadedAtEpoch") ?: 0L,
                        isShort = false,
                        sourceType = "watch_later",
                        cachedAt = System.currentTimeMillis()
                    )
                )
            }
            val addedAt = doc.safeLong("addedAt") ?: System.currentTimeMillis()
            watchLaterDao.insert(WatchLaterEntity(videoId = videoId, addedAt = addedAt))
        }
    }

    private suspend fun applyCloudHistory(docs: List<DocumentSnapshot>) {
        docs.forEach { doc ->
            val videoId = doc.safeString("videoId") ?: doc.id
            val title = doc.safeString("title") ?: return@forEach
            val durationSec = doc.safeLong("durationSec") ?: 0L
            val positionSec = doc.safeLong("positionSec") ?: 0L
            val watchCount = (doc.safeLong("watchCount") ?: 1L).toInt().coerceAtLeast(1)
            val watchedAt = doc.safeLong("watchedAt") ?: System.currentTimeMillis()

            val existingVideo = videoDao.getVideoById(videoId)
            if (existingVideo == null) {
                videoDao.upsertVideo(
                    VideoEntity(
                        videoId = videoId,
                        title = title,
                        url = doc.safeString("url").orEmpty().ifBlank { "https://www.youtube.com/watch?v=$videoId" },
                        channelId = doc.safeString("channelId").orEmpty(),
                        channelName = doc.safeString("channelName").orEmpty(),
                        channelUrl = "",
                        channelAvatarUrl = doc.safeString("channelAvatarUrl").orEmpty(),
                        thumbnailUrl = doc.safeString("thumbnailUrl").orEmpty(),
                        durationSec = durationSec,
                        viewCount = -1L,
                        uploadedAtText = "",
                        uploadedAtEpoch = 0L,
                        isShort = false,
                        sourceType = "history",
                        cachedAt = watchedAt
                    )
                )
            }

            val existingHistory = historyDao.getByVideoId(videoId)
            if (existingHistory == null || watchedAt > existingHistory.watchedAt) {
                historyDao.upsertHistory(
                    WatchHistoryEntity(
                        videoId = videoId,
                        positionSec = positionSec,
                        durationSec = durationSec,
                        watchCount = watchCount,
                        watchedAt = watchedAt
                    )
                )
            }
        }
    }

    private suspend fun applyCloudPlaylists(uid: String, docs: List<DocumentSnapshot>) {
        docs.forEach { doc ->
            val syncId = doc.safeString("playlistSyncId") ?: doc.id
            val title = doc.safeString("title") ?: return@forEach
            val videoIds = (doc.get("videoIds") as? List<*>)?.filterIsInstance<String>().orEmpty()
            val updatedAt = doc.safeTimestampMs("updatedAt") ?: System.currentTimeMillis()
            val createdAt = doc.safeTimestampMs("createdAt") ?: updatedAt

            val existing = playlistDao.getPlaylistBySyncId(syncId)
            val localPlaylistId = if (existing == null) {
                playlistDao.insertPlaylist(
                    PlaylistEntity(
                        title = title,
                        createdAt = createdAt,
                        updatedAt = updatedAt,
                        syncId = syncId
                    )
                )
            } else {
                if (existing.title != title || updatedAt > existing.updatedAt) {
                    playlistDao.renamePlaylist(
                        playlistId = existing.playlistId,
                        title = title,
                        updatedAt = updatedAt
                    )
                }
                existing.playlistId
            }

            val itemDocs = runCatching {
                withTimeout(FIRESTORE_OP_TIMEOUT_MS) {
                    doc.reference.collection("items").get().await().documents
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                handleFirestoreError(err, OperationType.LIST, "users/$uid/playlists/$syncId/items", auth)
            }.getOrDefault(emptyList())

            itemDocs.forEach { itemDoc ->
                val vid = itemDoc.safeString("videoId") ?: itemDoc.id
                val vTitle = itemDoc.safeString("title") ?: vid
                if (videoDao.getVideoById(vid) == null) {
                    videoDao.upsertVideo(
                        VideoEntity(
                            videoId = vid,
                            title = vTitle,
                            url = itemDoc.safeString("url").orEmpty().ifBlank { "https://www.youtube.com/watch?v=$vid" },
                            channelId = itemDoc.safeString("channelId").orEmpty(),
                            channelName = itemDoc.safeString("channelName").orEmpty(),
                            channelUrl = "",
                            channelAvatarUrl = itemDoc.safeString("channelAvatarUrl").orEmpty(),
                            thumbnailUrl = itemDoc.safeString("thumbnailUrl").orEmpty(),
                            durationSec = itemDoc.safeLong("durationSec") ?: 0L,
                            viewCount = -1L,
                            uploadedAtText = "",
                            uploadedAtEpoch = 0L,
                            isShort = false,
                            sourceType = "playlist",
                            cachedAt = System.currentTimeMillis()
                        )
                    )
                }
                val sortOrder = itemDoc.safeLong("sortOrder")?.toInt()
                    ?: videoIds.indexOf(vid).coerceAtLeast(0)
                val addedAt = itemDoc.safeLong("addedAt") ?: updatedAt
                playlistDao.insertPlaylistItem(
                    PlaylistItemEntity(
                        playlistId = localPlaylistId,
                        videoId = vid,
                        sortOrder = sortOrder,
                        addedAt = addedAt
                    )
                )
            }
        }
    }

    private suspend fun applyCloudSmartCollections(docs: List<DocumentSnapshot>) {
        docs.forEach { doc ->
            val syncId = doc.safeString("collectionSyncId") ?: doc.id
            val title = doc.safeString("title") ?: return@forEach
            val description = doc.safeString("description").orEmpty()
            val keywords = (doc.get("keywords") as? List<*>)?.filterIsInstance<String>().orEmpty()
            val channelFilter = doc.safeString("channelFilter").orEmpty()
            val watchFilter = doc.safeString("watchFilter")?.let { raw ->
                SmartWatchFilter.entries.firstOrNull { it.name == raw }?.name
            } ?: SmartWatchFilter.ANY.name
            val sourceScope = doc.safeString("sourceScope")?.let { raw ->
                SmartSourceScope.entries.firstOrNull { it.name == raw }?.name
            } ?: SmartSourceScope.ALL_LOCAL.name
            val minDur = (doc.safeLong("minDurationMin") ?: 0L).toInt().coerceIn(0, 1440)
            val maxDur = (doc.safeLong("maxDurationMin") ?: 0L).toInt().coerceIn(0, 1440)
            val pinned = doc.safeBoolean("pinned") ?: true
            val updatedAt = doc.safeTimestampMs("updatedAt") ?: System.currentTimeMillis()
            val createdAt = doc.safeTimestampMs("createdAt") ?: updatedAt

            val existing = smartCollectionDao.getCollectionBySyncId(syncId)
            val entity = SmartCollectionEntity(
                collectionId = existing?.collectionId ?: 0L,
                title = title,
                description = description,
                keywordsCsv = keywords.joinToString(", "),
                channelFilter = channelFilter,
                watchFilter = watchFilter,
                sourceScope = sourceScope,
                minDurationMin = minDur,
                maxDurationMin = maxDur,
                isPinned = pinned,
                createdAt = existing?.createdAt ?: createdAt,
                updatedAt = updatedAt,
                syncId = syncId
            )
            if (existing == null || updatedAt > existing.updatedAt || existing.title != title) {
                smartCollectionDao.upsert(entity)
            }
        }
    }

    /**
     * Fetches the authoritative server state first (with timeout and cache fallback) before choosing
     * create vs update. Uses full set() with preserved existing createdAt so any legacy stray keys
     * from earlier schemas are cleaned up instead of failing hasOnly(...) on update. Also retries
     * once from Source.SERVER if a stale-cache race triggers PERMISSION_DENIED on createdAt.
     */
    private suspend fun upsertPreservingCreatedAt(
        docRef: DocumentReference,
        path: String,
        fields: Map<String, Any>
    ) {
        var op = OperationType.WRITE
        try {
            val snapshot = runCatching {
                withTimeout(FIRESTORE_OP_TIMEOUT_MS) {
                    docRef.get(Source.SERVER).await()
                }
            }.getOrElse { err ->
                if (err is CancellationException) throw err
                withTimeout(FIRESTORE_OP_TIMEOUT_MS) {
                    docRef.get().await()
                }
            }

            val existingCreatedAt = if (snapshot.exists()) snapshot.safeRawTimestamp("createdAt") else null
            if (snapshot.exists() && existingCreatedAt != null) {
                op = OperationType.UPDATE
                withTimeout(FIRESTORE_OP_TIMEOUT_MS) {
                    docRef.set(
                        fields +
                            ("createdAt" to existingCreatedAt) +
                            ("updatedAt" to FieldValue.serverTimestamp())
                    ).await()
                }
            } else {
                op = if (snapshot.exists()) OperationType.UPDATE else OperationType.CREATE
                withTimeout(FIRESTORE_OP_TIMEOUT_MS) {
                    docRef.set(
                        fields +
                            ("createdAt" to FieldValue.serverTimestamp()) +
                            ("updatedAt" to FieldValue.serverTimestamp())
                    ).await()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val fsEx = findFirestoreException(e)
            if (fsEx?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                val recovered = runCatching {
                    val fresh = withTimeout(FIRESTORE_OP_TIMEOUT_MS) {
                        docRef.get(Source.SERVER).await()
                    }
                    val ts = if (fresh.exists()) fresh.safeRawTimestamp("createdAt") else null
                    if (fresh.exists() && ts != null) {
                        withTimeout(FIRESTORE_OP_TIMEOUT_MS) {
                            docRef.set(
                                fields +
                                    ("createdAt" to ts) +
                                    ("updatedAt" to FieldValue.serverTimestamp())
                            ).await()
                        }
                        true
                    } else false
                }.onFailure { if (it is CancellationException) throw it }.getOrDefault(false)
                if (recovered) return
            }
            handleFirestoreError(e, op, path, auth)
            throw e
        }
    }

    private fun DocumentSnapshot.safeString(field: String): String? =
        get(field) as? String

    private fun DocumentSnapshot.safeBoolean(field: String): Boolean? =
        get(field) as? Boolean

    private fun DocumentSnapshot.safeLong(field: String): Long? =
        (get(field) as? Number)?.toLong()

    private fun DocumentSnapshot.safeTimestampMs(field: String): Long? {
        val raw = runCatching { get(field, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }.getOrNull()
        return when (raw) {
            is Timestamp -> raw.toDate().time
            is Date -> raw.time
            is Number -> raw.toLong()
            else -> null
        }
    }

    private fun DocumentSnapshot.safeRawTimestamp(field: String): Timestamp? =
        when (val raw = get(field)) {
            is Timestamp -> raw
            is Date -> Timestamp(raw)
            else -> null
        }

    private fun safeDocId(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(128).ifBlank { "id" }

    companion object {
        private const val FIRESTORE_OP_TIMEOUT_MS = 10_000L
    }
}
