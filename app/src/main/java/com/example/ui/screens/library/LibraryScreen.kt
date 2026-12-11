package com.example.ui.screens.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.domain.model.DownloadItem
import com.example.domain.model.DownloadStatus
import com.example.domain.model.SmartCollectionRule
import com.example.domain.model.SmartCollectionWithVideos
import com.example.domain.model.SmartSourceScope
import com.example.domain.model.SmartWatchFilter
import com.example.domain.model.UserPlaylistWithVideos
import com.example.domain.model.VideoItem
import com.example.domain.model.WatchedDisplayMode
import com.example.ui.components.DownloadQualityDialog
import com.example.ui.components.PlaylistPickerSheet
import com.example.ui.components.PureTubeEmptyState
import com.example.ui.components.PureTubeTopBar
import com.example.ui.components.VideoCard
import com.example.ui.components.WrapFlowRow
import com.example.ui.components.formatBytes
import com.example.ui.components.formatDuration
import com.example.ui.theme.SuccessGreen
import kotlin.math.roundToInt

@Composable
fun LibraryScreen(
    onOpenPlayer: (String) -> Unit,
    onOpenChannel: (String) -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: LibraryViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var playlistTargetVideo by remember { mutableStateOf<VideoItem?>(null) }
    var downloadTargetVideo by remember { mutableStateOf<VideoItem?>(null) }

    var showCreateSmartDialog by remember { mutableStateOf(false) }
    var editingSmartRule by remember { mutableStateOf<SmartCollectionRule?>(null) }

    LaunchedEffect(state.smartCollectionMessage) {
        state.smartCollectionMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSmartCollectionMessage()
        }
    }

    val activeSmart = state.activeSmartCollection
    if (activeSmart != null) {
        BackHandler { viewModel.closeSmartCollection() }
        SmartCollectionDetailContent(
            detail = activeSmart,
            isSyncing = state.isSyncingSmartCollection,
            watchedDisplayMode = state.watchedDisplayMode,
            snackbarHostState = snackbarHostState,
            onBack = { viewModel.closeSmartCollection() },
            onEdit = { editingSmartRule = activeSmart.rule },
            onSyncFromYouTube = { viewModel.syncSmartCollection(activeSmart.rule.id) },
            onOpenPlayer = onOpenPlayer,
            onOpenChannel = onOpenChannel,
            onToggleWatchLater = viewModel::toggleWatchLater,
            onAddToPlaylist = { playlistTargetVideo = it },
            onDownload = { downloadTargetVideo = it },
            onToggleWatched = viewModel::toggleWatched
        )
    } else {
        val activePlaylist = state.activePlaylistDetail
        if (activePlaylist != null) {
            BackHandler { viewModel.closePlaylist() }
            PlaylistDetailContent(
                detail = activePlaylist,
                onBack = { viewModel.closePlaylist() },
                onOpenPlayer = onOpenPlayer,
                onRemoveVideo = { videoId ->
                    viewModel.removeVideoFromPlaylist(activePlaylist.playlist.id, videoId)
                },
                onReorder = { orderedIds ->
                    viewModel.reorderPlaylist(activePlaylist.playlist.id, orderedIds)
                }
            )
        } else {
            Scaffold(
                topBar = {
                    PureTubeTopBar(
                        title = "Библиотека",
                        onSettingsClick = onOpenSettings
                    )
                },
                snackbarHost = { SnackbarHost(snackbarHostState) },
                floatingActionButton = {
                    when (state.selectedTab) {
                        LibraryTab.SMART_COLLECTIONS -> {
                            FloatingActionButton(
                                onClick = { showCreateSmartDialog = true },
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = Color.White,
                                modifier = Modifier.testTag("create_smart_collection_fab")
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = "Создать умную коллекцию")
                            }
                        }
                        LibraryTab.PLAYLISTS -> {
                            FloatingActionButton(
                                onClick = { showCreatePlaylistDialog = true },
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = Color.White,
                                modifier = Modifier.testTag("create_playlist_fab")
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = "Создать плейлист")
                            }
                        }
                        else -> Unit
                    }
                },
                containerColor = MaterialTheme.colorScheme.background
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    ScrollableTabRow(
                        selectedTabIndex = state.selectedTab.ordinal.coerceIn(0, LibraryTab.entries.lastIndex),
                        edgePadding = 16.dp,
                        containerColor = MaterialTheme.colorScheme.background
                    ) {
                        LibraryTab.entries.forEach { tab ->
                            Tab(
                                selected = state.selectedTab == tab,
                                onClick = { viewModel.selectTab(tab) },
                                text = { Text(tab.label) },
                                modifier = Modifier.testTag("library_tab_${tab.name}")
                            )
                        }
                    }

                    when (state.selectedTab) {
                        LibraryTab.SMART_COLLECTIONS -> SmartCollectionsTabContent(
                            collections = state.smartCollections,
                            onOpen = viewModel::openSmartCollection,
                            onEdit = { editingSmartRule = it },
                            onDelete = viewModel::deleteSmartCollection,
                            onCreateClick = { showCreateSmartDialog = true }
                        )

                        LibraryTab.DOWNLOADS -> DownloadsTabContent(
                            downloads = state.downloads,
                            totalSizeBytes = state.totalDownloadsBytes,
                            onPlayOffline = onOpenPlayer,
                            onPause = viewModel::pauseDownload,
                            onResume = viewModel::resumeDownload,
                            onDelete = viewModel::deleteDownload
                        )

                        LibraryTab.PLAYLISTS -> PlaylistsTabContent(
                            playlists = state.playlists,
                            onOpenPlaylist = viewModel::openPlaylist,
                            onRename = { id, title -> renameTarget = id to title },
                            onDelete = viewModel::deletePlaylist,
                            onCreateClick = { showCreatePlaylistDialog = true }
                        )

                        LibraryTab.WATCH_LATER -> WatchLaterTabContent(
                            videos = state.watchLaterVideos,
                            watchedDisplayMode = state.watchedDisplayMode,
                            onOpenPlayer = onOpenPlayer,
                            onOpenChannel = onOpenChannel,
                            onRemove = viewModel::removeFromWatchLater,
                            onAddToPlaylist = { playlistTargetVideo = it },
                            onDownload = { downloadTargetVideo = it },
                            onToggleWatched = viewModel::toggleWatched
                        )

                        LibraryTab.HISTORY -> HistoryTabContent(
                            videos = state.historyVideos,
                            historyEnabled = state.watchHistoryEnabled,
                            watchedDisplayMode = state.watchedDisplayMode,
                            onToggleHistoryEnabled = viewModel::setWatchHistoryEnabled,
                            onClearHistory = viewModel::clearHistory,
                            onOpenPlayer = onOpenPlayer,
                            onOpenChannel = onOpenChannel,
                            onToggleWatchLater = viewModel::toggleWatchLater,
                            onAddToPlaylist = { playlistTargetVideo = it },
                            onDownload = { downloadTargetVideo = it },
                            onToggleWatched = viewModel::toggleWatched
                        )
                    }
                }
            }
        }
    }

    if (showCreateSmartDialog || editingSmartRule != null) {
        SmartCollectionRuleDialog(
            initialRule = editingSmartRule,
            onDismiss = {
                showCreateSmartDialog = false
                editingSmartRule = null
            },
            onSave = { rule ->
                viewModel.saveSmartCollection(rule)
                showCreateSmartDialog = false
                editingSmartRule = null
            }
        )
    }

    if (showCreatePlaylistDialog) {
        var title by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreatePlaylistDialog = false },
            title = { Text("Новый плейлист") },
            text = {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Название") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.createPlaylist(title)
                        showCreatePlaylistDialog = false
                    },
                    enabled = title.isNotBlank()
                ) {
                    Text("Создать")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePlaylistDialog = false }) { Text("Отмена") }
            }
        )
    }

    renameTarget?.let { (id, currentTitle) ->
        var title by remember(id) { mutableStateOf(currentTitle) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Переименовать плейлист") },
            text = {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Новое название") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.renamePlaylist(id, title)
                        renameTarget = null
                    },
                    enabled = title.isNotBlank()
                ) {
                    Text("Сохранить")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Отмена") }
            }
        )
    }

    playlistTargetVideo?.let { target ->
        PlaylistPickerSheet(
            playlists = state.playlists,
            onDismiss = { playlistTargetVideo = null },
            onSelectPlaylist = { plId ->
                viewModel.addToPlaylist(plId, target)
                playlistTargetVideo = null
            },
            onCreatePlaylist = { title ->
                viewModel.createPlaylistAndAdd(title, target)
                playlistTargetVideo = null
            }
        )
    }

    downloadTargetVideo?.let { target ->
        DownloadQualityDialog(
            initialQuality = state.defaultDownloadQuality,
            onDismiss = { downloadTargetVideo = null },
            onConfirm = { quality ->
                viewModel.startDownload(target, quality)
                downloadTargetVideo = null
            }
        )
    }
}

@Composable
private fun SmartCollectionsTabContent(
    collections: List<SmartCollectionWithVideos>,
    onOpen: (Long) -> Unit,
    onEdit: (SmartCollectionRule) -> Unit,
    onDelete: (Long) -> Unit,
    onCreateClick: () -> Unit
) {
    if (collections.isEmpty()) {
        PureTubeEmptyState(
            icon = Icons.Outlined.AutoAwesome,
            title = "Нет умных коллекций",
            subtitle = "Создайте правила по темам, авторам или недосмотренным роликам — подборки соберутся автоматически.",
            actionLabel = "Создать коллекцию",
            onAction = onCreateClick
        )
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        itemsIndexed(collections, key = { idx, item ->
            if (item.rule.id > 0L) "sc_${item.rule.id}" else "sc_tmp_$idx"
        }) { _, item ->
            val rule = item.rule
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onOpen(rule.id) }
                    .testTag("smart_collection_card_${rule.id}")
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = rule.title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (rule.description.isNotBlank()) {
                                Text(
                                    text = rule.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "${item.videos.size}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        IconButton(
                            onClick = { onEdit(rule) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Outlined.Edit, contentDescription = "Настроить правила")
                        }
                        IconButton(
                            onClick = { onDelete(rule.id) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Удалить коллекцию")
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    val tags = buildSmartRuleTags(rule)
                    if (tags.isNotEmpty()) {
                        WrapFlowRow(
                            horizontalSpacing = 6.dp,
                            verticalSpacing = 6.dp
                        ) {
                            tags.forEach { tag ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = tag,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartCollectionDetailContent(
    detail: SmartCollectionWithVideos,
    isSyncing: Boolean,
    watchedDisplayMode: WatchedDisplayMode,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onSyncFromYouTube: () -> Unit,
    onOpenPlayer: (String) -> Unit,
    onOpenChannel: (String) -> Unit,
    onToggleWatchLater: (VideoItem) -> Unit,
    onAddToPlaylist: (VideoItem) -> Unit,
    onDownload: (VideoItem) -> Unit,
    onToggleWatched: (VideoItem) -> Unit
) {
    val rule = detail.rule
    val canSearchYouTube = rule.keywords.isNotEmpty() || rule.channelFilter.isNotBlank()

    Scaffold(
        topBar = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = rule.title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${detail.videos.size} видео по правилам",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (canSearchYouTube) {
                    IconButton(
                        onClick = onSyncFromYouTube,
                        enabled = !isSyncing,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("smart_collection_sync_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Найти ещё на YouTube"
                        )
                    }
                }
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("smart_collection_edit_button")
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = "Изменить правила")
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (isSyncing) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            val tags = buildSmartRuleTags(rule)
            if (tags.isNotEmpty()) {
                WrapFlowRow(
                    horizontalSpacing = 6.dp,
                    verticalSpacing = 6.dp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    tags.forEach { tag ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = tag,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            if (detail.videos.isEmpty()) {
                PureTubeEmptyState(
                    icon = Icons.Outlined.AutoAwesome,
                    title = "Пока нет совпадений",
                    subtitle = if (canSearchYouTube) {
                        "Новые видео из подписок и поиска автоматически попадут сюда. Вы также можете загрузить подборку с YouTube прямо сейчас."
                    } else {
                        "Смотрите видео или меняйте правила фильтрации, чтобы наполнить коллекцию."
                    },
                    actionLabel = if (canSearchYouTube) "Найти на YouTube" else "Настроить правила",
                    onAction = if (canSearchYouTube) onSyncFromYouTube else onEdit
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(detail.videos.distinctBy { it.id }, key = { it.id }) { video ->
                        VideoCard(
                            video = video,
                            onClick = { onOpenPlayer(video.id) },
                            onChannelClick = {
                                if (video.channelId.isNotBlank()) onOpenChannel(video.channelId)
                            },
                            onToggleWatchLater = { onToggleWatchLater(video) },
                            onAddToPlaylist = { onAddToPlaylist(video) },
                            onDownload = { onDownload(video) },
                            onToggleWatched = { onToggleWatched(video) },
                            watchedDisplayMode = watchedDisplayMode
                        )
                    }
                }
            }
        }
    }
}

private fun buildSmartRuleTags(rule: SmartCollectionRule): List<String> = buildList {
    if (rule.watchFilter != SmartWatchFilter.ANY) {
        add(rule.watchFilter.label)
    }
    if (rule.sourceScope != SmartSourceScope.ALL_LOCAL) {
        add(rule.sourceScope.label)
    }
    if (rule.channelFilter.isNotBlank()) {
        add("Канал: ${rule.channelFilter}")
    }
    if (rule.minDurationMin > 0) {
        add("От ${rule.minDurationMin} мин")
    }
    rule.keywords.take(4).forEach { kw ->
        add("#$kw")
    }
}

@Composable
private fun DownloadsTabContent(
    downloads: List<DownloadItem>,
    totalSizeBytes: Long,
    onPlayOffline: (String) -> Unit,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onDelete: (String) -> Unit
) {
    if (downloads.isEmpty()) {
        PureTubeEmptyState(
            icon = Icons.Outlined.Download,
            title = "Нет скачанных видео",
            subtitle = "Скачайте любое видео из карточки или плеера, чтобы смотреть его оффлайн без интернета."
        )
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = "Занято на диске",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatBytes(totalSizeBytes),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        items(downloads, key = { it.videoId }) { dl ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = dl.status == DownloadStatus.COMPLETED) {
                        onPlayOffline(dl.videoId)
                    }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(124.dp)
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        AsyncImage(
                            model = dl.thumbnailUrl,
                            contentDescription = dl.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize()
                        )
                        Surface(
                            color = Color.Black.copy(alpha = 0.78f),
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(4.dp)
                        ) {
                            Text(
                                text = formatDuration(dl.durationSec),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = dl.title,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        val statusText = when (dl.status) {
                            DownloadStatus.COMPLETED -> "${dl.quality} · ${formatBytes(dl.totalBytes)}"
                            DownloadStatus.DOWNLOADING -> "Загрузка ${dl.progress}% · ${dl.quality}"
                            DownloadStatus.PAUSED -> "Пауза (${dl.progress}%)"
                            DownloadStatus.QUEUED -> "В очереди · ${dl.quality}"
                            DownloadStatus.FAILED -> dl.errorMessage ?: "Ошибка загрузки"
                            DownloadStatus.CANCELLED -> "Отменено"
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = when (dl.status) {
                                DownloadStatus.COMPLETED -> SuccessGreen
                                DownloadStatus.FAILED -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        if (dl.status == DownloadStatus.DOWNLOADING || dl.status == DownloadStatus.QUEUED) {
                            Spacer(modifier = Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { (dl.progress / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    if (dl.status == DownloadStatus.DOWNLOADING || dl.status == DownloadStatus.QUEUED) {
                        IconButton(
                            onClick = { onPause(dl.videoId) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Outlined.Pause, contentDescription = "Пауза")
                        }
                    } else if (dl.status == DownloadStatus.PAUSED || dl.status == DownloadStatus.FAILED) {
                        IconButton(
                            onClick = { onResume(dl.videoId) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = "Возовить")
                        }
                    }

                    IconButton(
                        onClick = { onDelete(dl.videoId) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = "Удалить",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistsTabContent(
    playlists: List<com.example.domain.model.UserPlaylist>,
    onOpenPlaylist: (Long) -> Unit,
    onRename: (Long, String) -> Unit,
    onDelete: (Long) -> Unit,
    onCreateClick: () -> Unit
) {
    if (playlists.isEmpty()) {
        PureTubeEmptyState(
            icon = Icons.Outlined.PlaylistPlay,
            title = "Нет плейлистов",
            subtitle = "Создавайте собственные подборки видео и меняйте порядок перетаскиванием.",
            actionLabel = "Создать плейлист",
            onAction = onCreateClick
        )
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        itemsIndexed(playlists, key = { idx, pl ->
            if (pl.id > 0L) "pl_${pl.id}" else "pl_tmp_$idx"
        }) { _, pl ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onOpenPlaylist(pl.id) }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(108.dp)
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        if (pl.previewThumbnailUrl != null) {
                            AsyncImage(
                                model = pl.previewThumbnailUrl,
                                contentDescription = pl.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.matchParentSize()
                            )
                        } else {
                            Icon(
                                Icons.Outlined.PlaylistPlay,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = pl.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "${pl.videoCount} видео",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { onRename(pl.id, pl.title) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Outlined.Edit, contentDescription = "Переименовать")
                    }
                    IconButton(
                        onClick = { onDelete(pl.id) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Удалить")
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistDetailContent(
    detail: UserPlaylistWithVideos,
    onBack: () -> Unit,
    onOpenPlayer: (String) -> Unit,
    onRemoveVideo: (String) -> Unit,
    onReorder: (List<String>) -> Unit
) {
    var itemsState by remember(detail.videos) { mutableStateOf(detail.videos.distinctBy { it.id }) }
    var draggingIndex by remember { mutableStateOf<Int?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    Scaffold(
        topBar = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp)
            ) {
                IconButton(onClick = onBack, modifier = Modifier.minimumInteractiveComponentSize()) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = detail.playlist.title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Удерживайте для перетаскивания · ${itemsState.size} видео",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        if (itemsState.isEmpty()) {
            PureTubeEmptyState(
                icon = Icons.Outlined.PlaylistPlay,
                title = "Плейлист пуст",
                subtitle = "Добавьте сюда видео через меню карточки или на экране плеера.",
                modifier = Modifier.padding(innerPadding)
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                itemsIndexed(itemsState, key = { _, item -> item.id }) { index, video ->
                    val isDragging = draggingIndex == index
                    Surface(
                        color = if (isDragging) MaterialTheme.colorScheme.surfaceContainerHighest
                        else MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .zIndex(if (isDragging) 1f else 0f)
                            .offset {
                                IntOffset(0, if (isDragging) dragOffsetY.roundToInt() else 0)
                            }
                            .pointerInput(itemsState.size) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        draggingIndex = index
                                        dragOffsetY = 0f
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        dragOffsetY += dragAmount.y
                                        val rowHeightPx = 92.dp.toPx()
                                        val current = draggingIndex ?: return@detectDragGesturesAfterLongPress
                                        if (dragOffsetY > rowHeightPx * 0.65f && current < itemsState.lastIndex) {
                                            val mutable = itemsState.toMutableList()
                                            val moved = mutable.removeAt(current)
                                            mutable.add(current + 1, moved)
                                            itemsState = mutable
                                            draggingIndex = current + 1
                                            dragOffsetY -= rowHeightPx
                                        } else if (dragOffsetY < -rowHeightPx * 0.65f && current > 0) {
                                            val mutable = itemsState.toMutableList()
                                            val moved = mutable.removeAt(current)
                                            mutable.add(current - 1, moved)
                                            itemsState = mutable
                                            draggingIndex = current - 1
                                            dragOffsetY += rowHeightPx
                                        }
                                    },
                                    onDragEnd = {
                                        draggingIndex = null
                                        dragOffsetY = 0f
                                        onReorder(itemsState.map { it.id })
                                    },
                                    onDragCancel = {
                                        draggingIndex = null
                                        dragOffsetY = 0f
                                    }
                                )
                            }
                            .clickable { onOpenPlayer(video.id) }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DragHandle,
                                contentDescription = "Перетащить",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(end = 8.dp)
                            )
                            AsyncImage(
                                model = video.thumbnailUrl,
                                contentDescription = video.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .width(104.dp)
                                    .aspectRatio(16f / 9f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = video.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = video.channelName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                            IconButton(
                                onClick = { onRemoveVideo(video.id) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Убрать")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WatchLaterTabContent(
    videos: List<VideoItem>,
    watchedDisplayMode: WatchedDisplayMode,
    onOpenPlayer: (String) -> Unit,
    onOpenChannel: (String) -> Unit,
    onRemove: (String) -> Unit,
    onAddToPlaylist: (VideoItem) -> Unit,
    onDownload: (VideoItem) -> Unit,
    onToggleWatched: (VideoItem) -> Unit
) {
    if (videos.isEmpty()) {
        PureTubeEmptyState(
            icon = Icons.Outlined.WatchLater,
            title = "Список «Смотреть позже» пуст",
            subtitle = "Добавляйте видео из любой карточки через меню из трёх точек. Свайп влево удаляет запись."
        )
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(videos.distinctBy { it.id }, key = { it.id }) { video ->
            val dismissState = rememberSwipeToDismissBoxState(
                confirmValueChange = { value ->
                    if (value == SwipeToDismissBoxValue.EndToStart) {
                        onRemove(video.id)
                        true
                    } else false
                }
            )
            SwipeToDismissBox(
                state = dismissState,
                enableDismissFromStartToEnd = false,
                backgroundContent = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.18f))
                            .padding(horizontal = 20.dp),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = "Удалить",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            ) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    VideoCard(
                        video = video,
                        onClick = { onOpenPlayer(video.id) },
                        onChannelClick = { if (video.channelId.isNotBlank()) onOpenChannel(video.channelId) },
                        onToggleWatchLater = { onRemove(video.id) },
                        onAddToPlaylist = { onAddToPlaylist(video) },
                        onDownload = { onDownload(video) },
                        onToggleWatched = { onToggleWatched(video) },
                        watchedDisplayMode = watchedDisplayMode
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryTabContent(
    videos: List<VideoItem>,
    historyEnabled: Boolean,
    watchedDisplayMode: WatchedDisplayMode,
    onToggleHistoryEnabled: (Boolean) -> Unit,
    onClearHistory: () -> Unit,
    onOpenPlayer: (String) -> Unit,
    onOpenChannel: (String) -> Unit,
    onToggleWatchLater: (VideoItem) -> Unit,
    onAddToPlaylist: (VideoItem) -> Unit,
    onDownload: (VideoItem) -> Unit,
    onToggleWatched: (VideoItem) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Запись истории просмотра",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = if (historyEnabled) "Включена локально" else "Приостановлена",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = historyEnabled,
                    onCheckedChange = onToggleHistoryEnabled
                )
                if (videos.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = onClearHistory,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Очистить")
                    }
                }
            }
        }

        if (videos.isEmpty()) {
            PureTubeEmptyState(
                icon = Icons.Outlined.History,
                title = "История просмотра пуста",
                subtitle = "Просмотренные видео появятся здесь с отметкой позиции воспроизведения."
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(videos.distinctBy { it.id }, key = { it.id }) { video ->
                    VideoCard(
                        video = video,
                        onClick = { onOpenPlayer(video.id) },
                        onChannelClick = { if (video.channelId.isNotBlank()) onOpenChannel(video.channelId) },
                        onToggleWatchLater = { onToggleWatchLater(video) },
                        onAddToPlaylist = { onAddToPlaylist(video) },
                        onDownload = { onDownload(video) },
                        onToggleWatched = { onToggleWatched(video) },
                        watchedDisplayMode = watchedDisplayMode
                    )
                }
            }
        }
    }
}
