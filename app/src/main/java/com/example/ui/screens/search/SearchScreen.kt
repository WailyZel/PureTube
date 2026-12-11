package com.example.ui.screens.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.domain.model.SearchDateFilter
import com.example.domain.model.SearchDurationFilter
import com.example.domain.model.SearchResultItem
import com.example.domain.model.SearchSortBy
import com.example.domain.model.SearchType
import com.example.domain.model.VideoItem
import com.example.ui.components.DownloadQualityDialog
import com.example.ui.components.PlaylistPickerSheet
import com.example.ui.components.PureTubeEmptyState
import com.example.ui.components.PureTubeErrorState
import com.example.ui.components.PureTubeTopBar
import com.example.ui.components.VideoCard
import com.example.ui.components.VideoFeedSkeletonGrid
import com.example.ui.components.WrapFlowRow
import com.example.ui.components.formatSubscribers

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    onOpenPlayer: (String) -> Unit,
    onOpenChannel: (String) -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: SearchViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current

    var showFiltersSheet by remember { mutableStateOf(false) }
    var playlistTargetVideo by remember { mutableStateOf<VideoItem?>(null) }
    var downloadTargetVideo by remember { mutableStateOf<VideoItem?>(null) }

    Scaffold(
        topBar = {
            PureTubeTopBar(
                title = "Поиск",
                onSettingsClick = onOpenSettings,
                actions = {
                    IconButton(
                        onClick = { showFiltersSheet = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("search_filters_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = "Фильтры поиска"
                        )
                    }
                }
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Search input
            OutlinedTextField(
                value = state.query,
                onValueChange = viewModel::onQueryChanged,
                placeholder = { Text("Поиск видео, каналов, плейлистов") },
                leadingIcon = {
                    Icon(Icons.Outlined.Search, contentDescription = null)
                },
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(
                            onClick = { viewModel.onQueryChanged("") },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Outlined.Clear, contentDescription = "Очистить")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        keyboard?.hide()
                        viewModel.submitSearch()
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("search_input")
            )

            // Quick type filter row
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                SearchType.entries.forEach { type ->
                    FilterChip(
                        selected = state.filter.type == type,
                        onClick = { viewModel.updateFilter(type = type) },
                        label = { Text(type.label) },
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            }

            if (!state.isSearchActive) {
                // Suggestions + History
                LazyColumn(
                    contentPadding = PaddingValues(vertical = 8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (state.suggestions.isNotEmpty()) {
                        items(state.suggestions) { suggestion ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        keyboard?.hide()
                                        viewModel.submitSearch(suggestion)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Text(
                                    text = suggestion,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    } else if (state.searchHistory.isNotEmpty()) {
                        item {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "Недавние запросы",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                TextButton(onClick = { viewModel.clearHistory() }) {
                                    Text("Очистить")
                                }
                            }
                        }
                        items(state.searchHistory, key = { it }) { item ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        keyboard?.hide()
                                        viewModel.submitSearch(item)
                                    }
                                    .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.History,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Text(
                                    text = item,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { viewModel.deleteHistoryQuery(item) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        Icons.Outlined.Close,
                                        contentDescription = "Удалить запрос",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        item {
                            PureTubeEmptyState(
                                icon = Icons.Outlined.Search,
                                title = "Поиск без лишнего шума",
                                subtitle = "Shorts скрыты по умолчанию. Настройте фильтры по длительности, дате и типу контента."
                            )
                        }
                    }
                }
            } else {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val columns = when {
                        maxWidth >= 900.dp -> 3
                        maxWidth >= 600.dp -> 2
                        else -> 1
                    }

                    when {
                        state.isLoading -> VideoFeedSkeletonGrid(columns = columns)
                        state.errorMessage != null -> PureTubeErrorState(
                            message = state.errorMessage.orEmpty(),
                            onRetry = { viewModel.submitSearch() }
                        )
                        state.results.isEmpty() -> PureTubeEmptyState(
                            icon = Icons.Outlined.Search,
                            title = "Ничего не найдено",
                            subtitle = "Попробуйте изменить запрос или ослабить фильтры."
                        )
                        else -> {
                            val gridState = rememberLazyGridState()
                            val shouldLoadMore by remember {
                                derivedStateOf {
                                    val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                                    val total = gridState.layoutInfo.totalItemsCount
                                    total > 3 && last >= total - 3 && state.nextPageToken != null
                                }
                            }
                            LaunchedEffect(shouldLoadMore) {
                                if (shouldLoadMore) viewModel.loadMore()
                            }

                            LazyVerticalGrid(
                                state = gridState,
                                columns = GridCells.Fixed(columns),
                                contentPadding = PaddingValues(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(state.results) { result ->
                                    when (result) {
                                        is SearchResultItem.Video -> {
                                            val v = result.item
                                            VideoCard(
                                                video = v,
                                                onClick = { onOpenPlayer(v.id) },
                                                onChannelClick = {
                                                    if (v.channelId.isNotBlank()) onOpenChannel(v.channelId)
                                                },
                                                onToggleWatchLater = { viewModel.toggleWatchLater(v) },
                                                onAddToPlaylist = { playlistTargetVideo = v },
                                                onDownload = { downloadTargetVideo = v },
                                                onNotInterested = { viewModel.markNotInterested(v.id) },
                                                onHideChannel = { viewModel.hideChannel(v.channelId, v.channelName) },
                                                onToggleWatched = { viewModel.toggleWatched(v) },
                                                watchedDisplayMode = state.watchedDisplayMode
                                            )
                                        }
                                        is SearchResultItem.Channel -> {
                                            val ch = result.item
                                            Surface(
                                                color = MaterialTheme.colorScheme.surfaceContainer,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .clickable { onOpenChannel(ch.id) }
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.padding(12.dp)
                                                ) {
                                                    AsyncImage(
                                                        model = ch.avatarUrl,
                                                        contentDescription = ch.name,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier
                                                            .size(56.dp)
                                                            .clip(CircleShape)
                                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                                    )
                                                    Spacer(modifier = Modifier.width(12.dp))
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = ch.name,
                                                            style = MaterialTheme.typography.titleMedium,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        val subs = formatSubscribers(ch.subscriberCount)
                                                        if (subs.isNotBlank()) {
                                                            Text(
                                                                text = subs,
                                                                style = MaterialTheme.typography.bodySmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        is SearchResultItem.Playlist -> {
                                            val pl = result.item
                                            Surface(
                                                color = MaterialTheme.colorScheme.surfaceContainer,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.padding(10.dp)
                                                ) {
                                                    AsyncImage(
                                                        model = pl.thumbnailUrl,
                                                        contentDescription = pl.title,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier
                                                            .width(120.dp)
                                                            .aspectRatio(16f / 9f)
                                                            .clip(RoundedCornerShape(8.dp))
                                                    )
                                                    Spacer(modifier = Modifier.width(12.dp))
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                                            Icon(
                                                                Icons.Outlined.PlaylistPlay,
                                                                contentDescription = null,
                                                                modifier = Modifier.size(16.dp),
                                                                tint = MaterialTheme.colorScheme.primary
                                                            )
                                                            Spacer(modifier = Modifier.width(4.dp))
                                                            Text(
                                                                text = "${pl.streamCount} видео",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.primary
                                                            )
                                                        }
                                                        Text(
                                                            text = pl.title,
                                                            style = MaterialTheme.typography.titleSmall,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Text(
                                                            text = pl.uploaderName,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                if (state.isLoadingMore) {
                                    item(span = { GridItemSpan(columns) }) {
                                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFiltersSheet) {
        ModalBottomSheet(
            onDismissRequest = { showFiltersSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
            ) {
                Text("Фильтры поиска", style = MaterialTheme.typography.titleLarge)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Скрывать Shorts (< 3 мин)",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = state.filter.hideShorts,
                        onCheckedChange = { viewModel.updateFilter(hideShorts = it) }
                    )
                }

                Text("Длительность", style = MaterialTheme.typography.labelLarge)
                WrapFlowRow(horizontalSpacing = 8.dp, verticalSpacing = 4.dp) {
                    SearchDurationFilter.entries.forEach { d ->
                        FilterChip(
                            selected = state.filter.duration == d,
                            onClick = { viewModel.updateFilter(duration = d) },
                            label = { Text(d.label) }
                        )
                    }
                }

                Text("Дата загрузки", style = MaterialTheme.typography.labelLarge)
                WrapFlowRow(horizontalSpacing = 8.dp, verticalSpacing = 4.dp) {
                    SearchDateFilter.entries.forEach { dt ->
                        FilterChip(
                            selected = state.filter.date == dt,
                            onClick = { viewModel.updateFilter(date = dt) },
                            label = { Text(dt.label) }
                        )
                    }
                }

                Text("Сортировка", style = MaterialTheme.typography.labelLarge)
                WrapFlowRow(horizontalSpacing = 8.dp, verticalSpacing = 4.dp) {
                    SearchSortBy.entries.forEach { sort ->
                        FilterChip(
                            selected = state.filter.sortBy == sort,
                            onClick = { viewModel.updateFilter(sortBy = sort) },
                            label = { Text(sort.label) }
                        )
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
