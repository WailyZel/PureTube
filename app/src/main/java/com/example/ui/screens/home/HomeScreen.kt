package com.example.ui.screens.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.HomeFilter
import com.example.domain.model.VideoItem
import com.example.ui.components.DownloadQualityDialog
import com.example.ui.components.PlaylistPickerSheet
import com.example.ui.components.PureTubeEmptyState
import com.example.ui.components.PureTubeErrorState
import com.example.ui.components.PureTubeTopBar
import com.example.ui.components.VideoCard
import com.example.ui.components.VideoFeedSkeletonGrid

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenPlayer: (String) -> Unit,
    onOpenChannel: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var playlistTargetVideo by remember { mutableStateOf<VideoItem?>(null) }
    var downloadTargetVideo by remember { mutableStateOf<VideoItem?>(null) }

    Scaffold(
        topBar = {
            PureTubeTopBar(onSettingsClick = onOpenSettings)
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Filter chips row
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(HomeFilter.entries, key = { it.name }) { filter ->
                    val selected = filter == state.selectedFilter
                    FilterChip(
                        selected = selected,
                        onClick = { viewModel.selectFilter(filter) },
                        label = { Text(filter.label) },
                        shape = RoundedCornerShape(10.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier.testTag("home_filter_${filter.name}")
                    )
                }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val columns = when {
                    maxWidth >= 900.dp -> 3
                    maxWidth >= 600.dp -> 2
                    else -> 1
                }

                PullToRefreshBox(
                    isRefreshing = state.isRefreshing,
                    onRefresh = { viewModel.refreshFeed(isPullToRefresh = true) },
                    modifier = Modifier.fillMaxSize()
                ) {
                    when {
                        state.isInitialLoading -> {
                            VideoFeedSkeletonGrid(columns = columns)
                        }
                        state.errorMessage != null -> {
                            PureTubeErrorState(
                                message = state.errorMessage.orEmpty(),
                                onRetry = { viewModel.refreshFeed(isPullToRefresh = true) }
                            )
                        }
                        state.videos.isEmpty() -> {
                            PureTubeEmptyState(
                                icon = Icons.Outlined.VideoLibrary,
                                title = "Лента пока пуста",
                                subtitle = "Подпишитесь на любимые каналы или найдите видео через поиск — рекомендации соберутся локально, без Shorts.",
                                actionLabel = "Открыть поиск",
                                onAction = onOpenSearch
                            )
                        }
                        else -> {
                            val gridState = rememberLazyGridState()
                            val shouldLoadMore by remember {
                                derivedStateOf {
                                    val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                                    val total = gridState.layoutInfo.totalItemsCount
                                    total > 3 && lastVisible >= total - 3
                                }
                            }
                            LaunchedEffect(shouldLoadMore) {
                                if (shouldLoadMore) {
                                    viewModel.loadMoreRecommendations()
                                }
                            }

                            LazyVerticalGrid(
                                state = gridState,
                                columns = GridCells.Fixed(columns),
                                contentPadding = PaddingValues(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("home_feed_grid")
                            ) {
                                items(state.videos, key = { it.id }) { video ->
                                    VideoCard(
                                        video = video,
                                        onClick = { onOpenPlayer(video.id) },
                                        onChannelClick = {
                                            if (video.channelId.isNotBlank()) {
                                                onOpenChannel(video.channelId)
                                            }
                                        },
                                        onToggleWatchLater = { viewModel.toggleWatchLater(video) },
                                        onAddToPlaylist = { playlistTargetVideo = video },
                                        onDownload = { downloadTargetVideo = video },
                                        onNotInterested = { viewModel.markNotInterested(video.id) },
                                        onHideChannel = {
                                            viewModel.hideChannel(video.channelId, video.channelName)
                                        },
                                        onToggleWatched = { viewModel.toggleWatched(video) },
                                        watchedDisplayMode = state.watchedDisplayMode
                                    )
                                }

                                if (state.isLoadingMore) {
                                    item(span = { GridItemSpan(columns) }) {
                                        LinearProgressIndicator(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 8.dp)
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
