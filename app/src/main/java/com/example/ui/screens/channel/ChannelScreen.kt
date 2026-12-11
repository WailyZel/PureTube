package com.example.ui.screens.channel

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.Podcasts
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.domain.model.RemotePlaylistItem
import com.example.domain.model.VideoItem
import com.example.domain.model.WatchedDisplayMode
import com.example.ui.components.DownloadQualityDialog
import com.example.ui.components.PlaylistPickerSheet
import com.example.ui.components.PureTubeEmptyState
import com.example.ui.components.PureTubeErrorState
import com.example.ui.components.VideoCard
import com.example.ui.components.VideoFeedSkeletonGrid
import com.example.ui.components.formatSubscribers

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelScreen(
    onBack: () -> Unit,
    onOpenPlayer: (String) -> Unit,
    viewModel: ChannelViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var playlistTargetVideo by remember { mutableStateOf<VideoItem?>(null) }
    var downloadTargetVideo by remember { mutableStateOf<VideoItem?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = state.channel?.name.orEmpty().ifBlank { "Канал" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Назад"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        when {
            state.isLoading -> {
                VideoFeedSkeletonGrid(
                    columns = 1,
                    modifier = Modifier.padding(innerPadding)
                )
            }
            state.errorMessage != null -> {
                PureTubeErrorState(
                    message = state.errorMessage.orEmpty(),
                    onRetry = { viewModel.loadChannel() },
                    modifier = Modifier.padding(innerPadding)
                )
            }
            else -> {
                val channel = state.channel
                val tabs = state.availableTabs
                val selectedIdx = tabs.indexOf(state.selectedTab).coerceAtLeast(0)

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (channel != null) {
                        if (channel.bannerUrl.isNotBlank()) {
                            AsyncImage(
                                model = channel.bannerUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(104.dp)
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            AsyncImage(
                                model = channel.avatarUrl,
                                contentDescription = channel.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = channel.name,
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val subText = formatSubscribers(channel.subscriberCount)
                                if (subText.isNotBlank()) {
                                    Text(
                                        text = subText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            if (channel.isSubscribed) {
                                IconButton(
                                    onClick = { viewModel.toggleNotifications() },
                                    colors = IconButtonDefaults.iconButtonColors(
                                        containerColor = if (channel.notificationsEnabled) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHighest
                                        },
                                        contentColor = if (channel.notificationsEnabled) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    ),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("channel_bell_button")
                                ) {
                                    Icon(
                                        imageVector = if (channel.notificationsEnabled) {
                                            Icons.Outlined.NotificationsActive
                                        } else {
                                            Icons.Outlined.NotificationsNone
                                        },
                                        contentDescription = if (channel.notificationsEnabled) {
                                            "Уведомления о новых видео включены"
                                        } else {
                                            "Включить уведомления о новых видео"
                                        }
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Button(
                                onClick = { viewModel.toggleSubscribe() },
                                shape = RoundedCornerShape(10.dp),
                                colors = if (channel.isSubscribed) {
                                    ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        contentColor = MaterialTheme.colorScheme.onSurface
                                    )
                                } else {
                                    ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary
                                    )
                                },
                                modifier = Modifier.testTag("channel_subscribe_button")
                            ) {
                                Text(if (channel.isSubscribed) "Вы подписаны" else "Подписаться")
                            }
                        }
                    }

                    ScrollableTabRow(
                        selectedTabIndex = selectedIdx,
                        edgePadding = 16.dp,
                        containerColor = MaterialTheme.colorScheme.background
                    ) {
                        tabs.forEach { tab ->
                            Tab(
                                selected = state.selectedTab == tab,
                                onClick = { viewModel.selectTab(tab) },
                                text = { Text(tab.label) }
                            )
                        }
                    }

                    when (state.selectedTab) {
                        ChannelContentTab.VIDEOS -> {
                            ChannelVideosGrid(
                                videos = state.videos,
                                nextPageToken = state.nextPageToken,
                                isLoadingMore = state.isLoadingMore,
                                emptyIcon = Icons.Outlined.VideoLibrary,
                                emptyTitle = "Нет видео",
                                emptySubtitle = "На этом канале пока нет доступных длинных видео.",
                                watchedDisplayMode = state.watchedDisplayMode,
                                onLoadMore = { viewModel.loadMoreVideos() },
                                onOpenPlayer = onOpenPlayer,
                                onToggleWatchLater = { viewModel.toggleWatchLater(it) },
                                onAddToPlaylist = { playlistTargetVideo = it },
                                onDownload = { downloadTargetVideo = it },
                                onToggleWatched = { viewModel.toggleWatched(it) }
                            )
                        }
                        ChannelContentTab.PLAYLISTS -> {
                            ChannelPlaylistsColumn(
                                items = state.playlists,
                                emptyIcon = Icons.Outlined.PlaylistPlay,
                                emptyTitle = "Нет плейлистов",
                                emptySubtitle = "У этого канала нет публичных плейлистов.",
                                badgeLabel = "Плейлист",
                                onOpenPlaylist = { viewModel.openRemotePlaylist(it) }
                            )
                        }
                        ChannelContentTab.COURSES -> {
                            ChannelPlaylistsColumn(
                                items = state.courses,
                                emptyIcon = Icons.Outlined.School,
                                emptyTitle = "Нет курсов",
                                emptySubtitle = "У этого автора нет опубликованных курсов.",
                                badgeLabel = "Курс",
                                onOpenPlaylist = { viewModel.openRemotePlaylist(it) }
                            )
                        }
                        ChannelContentTab.PODCASTS -> {
                            ChannelPlaylistsColumn(
                                items = state.podcasts,
                                emptyIcon = Icons.Outlined.Podcasts,
                                emptyTitle = "Нет подкастов",
                                emptySubtitle = "У этого канала нет подкастов.",
                                badgeLabel = "Подкаст",
                                onOpenPlaylist = { viewModel.openRemotePlaylist(it) }
                            )
                        }
                        ChannelContentTab.LIVESTREAMS -> {
                            ChannelVideosGrid(
                                videos = state.livestreams,
                                nextPageToken = null,
                                isLoadingMore = false,
                                emptyIcon = Icons.Outlined.LiveTv,
                                emptyTitle = "Нет трансляций",
                                emptySubtitle = "Записи прямых эфиров не найдены.",
                                watchedDisplayMode = state.watchedDisplayMode,
                                onLoadMore = {},
                                onOpenPlayer = onOpenPlayer,
                                onToggleWatchLater = { viewModel.toggleWatchLater(it) },
                                onAddToPlaylist = { playlistTargetVideo = it },
                                onDownload = { downloadTargetVideo = it },
                                onToggleWatched = { viewModel.toggleWatched(it) }
                            )
                        }
                    }
                }
            }
        }
    }

    state.openedRemotePlaylist?.let { playlist ->
        ModalBottomSheet(
            onDismissRequest = { viewModel.closeRemotePlaylist() },
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp)
            ) {
                Text(
                    text = playlist.title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(10.dp))
                if (state.isPlaylistLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(state.openedRemotePlaylistVideos, key = { it.id }) { video ->
                            VideoCard(
                                video = video,
                                onClick = {
                                    viewModel.closeRemotePlaylist()
                                    onOpenPlayer(video.id)
                                },
                                onToggleWatchLater = { viewModel.toggleWatchLater(video) },
                                onAddToPlaylist = { playlistTargetVideo = video },
                                onDownload = { downloadTargetVideo = video },
                                onToggleWatched = { viewModel.toggleWatched(video) },
                                watchedDisplayMode = state.watchedDisplayMode
                            )
                        }
                    }
                }
            }
        }
    }

    playlistTargetVideo?.let { target ->
        PlaylistPickerSheet(
            playlists = state.userPlaylists,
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
private fun ChannelVideosGrid(
    videos: List<VideoItem>,
    nextPageToken: String?,
    isLoadingMore: Boolean,
    emptyIcon: ImageVector,
    emptyTitle: String,
    emptySubtitle: String,
    watchedDisplayMode: WatchedDisplayMode,
    onLoadMore: () -> Unit,
    onOpenPlayer: (String) -> Unit,
    onToggleWatchLater: (VideoItem) -> Unit,
    onAddToPlaylist: (VideoItem) -> Unit,
    onDownload: (VideoItem) -> Unit,
    onToggleWatched: (VideoItem) -> Unit
) {
    if (videos.isEmpty()) {
        PureTubeEmptyState(
            icon = emptyIcon,
            title = emptyTitle,
            subtitle = emptySubtitle
        )
    } else {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val columns = when {
                maxWidth >= 900.dp -> 3
                maxWidth >= 600.dp -> 2
                else -> 1
            }
            val gridState = rememberLazyGridState()
            val shouldLoadMore by remember(nextPageToken) {
                derivedStateOf {
                    val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                    val total = gridState.layoutInfo.totalItemsCount
                    total > 3 && last >= total - 3 && nextPageToken != null
                }
            }
            LaunchedEffect(shouldLoadMore) {
                if (shouldLoadMore) onLoadMore()
            }

            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(columns),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(videos, key = { it.id }) { video ->
                    VideoCard(
                        video = video,
                        onClick = { onOpenPlayer(video.id) },
                        onToggleWatchLater = { onToggleWatchLater(video) },
                        onAddToPlaylist = { onAddToPlaylist(video) },
                        onDownload = { onDownload(video) },
                        onToggleWatched = { onToggleWatched(video) },
                        watchedDisplayMode = watchedDisplayMode
                    )
                }
                if (isLoadingMore) {
                    item(span = { GridItemSpan(columns) }) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelPlaylistsColumn(
    items: List<RemotePlaylistItem>,
    emptyIcon: ImageVector,
    emptyTitle: String,
    emptySubtitle: String,
    badgeLabel: String,
    onOpenPlaylist: (RemotePlaylistItem) -> Unit
) {
    if (items.isEmpty()) {
        PureTubeEmptyState(
            icon = emptyIcon,
            title = emptyTitle,
            subtitle = emptySubtitle
        )
    } else {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(items, key = { it.id }) { pl ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .clickable { onOpenPlaylist(pl) }
                        .padding(10.dp)
                ) {
                    AsyncImage(
                        model = pl.thumbnailUrl,
                        contentDescription = pl.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(128.dp)
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = badgeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = pl.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (pl.streamCount > 0) "${pl.streamCount} видео" else "Открыть список",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
