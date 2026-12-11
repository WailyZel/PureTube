package com.example.ui.screens.subscriptions

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.ImportExport
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.domain.model.VideoItem
import com.example.ui.components.DownloadQualityDialog
import com.example.ui.components.PlaylistPickerSheet
import com.example.ui.components.PureTubeEmptyState
import com.example.ui.components.PureTubeTopBar
import com.example.ui.components.VideoCard

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SubscriptionsScreen(
    onOpenPlayer: (String) -> Unit,
    onOpenChannel: (String) -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: SubscriptionsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var showImportExportSheet by remember { mutableStateOf(false) }
    var playlistTargetVideo by remember { mutableStateOf<VideoItem?>(null) }
    var downloadTargetVideo by remember { mutableStateOf<VideoItem?>(null) }

    val csvImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()?.let { text ->
            viewModel.importFromText(text)
            showImportExportSheet = false
        }
    }

    val csvExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching {
            val csv = viewModel.buildExportCsv()
            context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(csv) }
        }
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    Scaffold(
        topBar = {
            PureTubeTopBar(
                title = "Подписки",
                onSettingsClick = onOpenSettings,
                actions = {
                    IconButton(
                        onClick = { showImportExportSheet = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("subscriptions_import_export_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ImportExport,
                            contentDescription = "Импорт и экспорт подписок"
                        )
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (state.isImporting) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            if (state.channels.isEmpty()) {
                PureTubeEmptyState(
                    icon = Icons.Outlined.Subscriptions,
                    title = "Нет подписок",
                    subtitle = "Импортируйте подписки из Google Takeout (CSV), добавьте ссылки на каналы или подпишитесь со страницы видео.",
                    actionLabel = "Импортировать подписки",
                    onAction = { showImportExportSheet = true }
                )
            } else {
                // Horizontal row of channel avatars
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(state.channels, key = { it.id }) { channel ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .width(68.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .combinedClickable(
                                    onClick = { onOpenChannel(channel.id) },
                                    onLongClick = {
                                        viewModel.toggleChannelNotifications(channel.id, channel.name)
                                    }
                                )
                                .padding(vertical = 4.dp)
                                .testTag("sub_channel_${channel.id}")
                        ) {
                            Box(modifier = Modifier.size(56.dp)) {
                                Box(
                                    modifier = Modifier
                                        .size(54.dp)
                                        .align(Alignment.Center)
                                        .clip(CircleShape)
                                        .border(
                                            width = if (channel.notificationsEnabled) 2.dp else 1.5.dp,
                                            color = if (channel.notificationsEnabled) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outline
                                            },
                                            shape = CircleShape
                                        )
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (channel.avatarUrl.isNotBlank()) {
                                        AsyncImage(
                                            model = channel.avatarUrl,
                                            contentDescription = channel.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.matchParentSize()
                                        )
                                    } else {
                                        Text(
                                            text = channel.name.take(1).uppercase(),
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                    }
                                }
                                if (channel.notificationsEnabled) {
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .align(Alignment.BottomEnd)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.NotificationsActive,
                                            contentDescription = "Колокольчик включён",
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(12.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = channel.name,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val columns = when {
                        maxWidth >= 900.dp -> 3
                        maxWidth >= 600.dp -> 2
                        else -> 1
                    }

                    PullToRefreshBox(
                        isRefreshing = state.isRefreshing,
                        onRefresh = { viewModel.refresh() },
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (state.videos.isEmpty()) {
                            PureTubeEmptyState(
                                icon = Icons.Outlined.Subscriptions,
                                title = "Новых видео пока нет",
                                subtitle = "Потяните вниз, чтобы обновить ленту подписок.",
                                actionLabel = "Обновить",
                                onAction = { viewModel.refresh() }
                            )
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(columns),
                                contentPadding = PaddingValues(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(state.videos, key = { it.id }) { video ->
                                    VideoCard(
                                        video = video,
                                        onClick = { onOpenPlayer(video.id) },
                                        onChannelClick = {
                                            if (video.channelId.isNotBlank()) onOpenChannel(video.channelId)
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
                            }
                        }
                    }
                }
            }
        }
    }

    if (showImportExportSheet) {
        var linksInput by remember { mutableStateOf("") }
        ModalBottomSheet(
            onDismissRequest = { showImportExportSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Импорт и экспорт подписок",
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = "Загрузите subscriptions.csv из Google Takeout или вставьте ссылки на каналы (по одной на строке).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = { csvImportLauncher.launch(arrayOf("text/*", "application/*")) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Takeout CSV")
                    }
                    OutlinedButton(
                        onClick = { csvExportLauncher.launch("puretube_subscriptions.csv") },
                        enabled = state.channels.isNotEmpty(),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.ImportExport, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Экспорт CSV")
                    }
                }

                OutlinedTextField(
                    value = linksInput,
                    onValueChange = { linksInput = it },
                    label = { Text("Ссылки на каналы или @хэндлы") },
                    placeholder = { Text("https://www.youtube.com/@mkbhd\nhttps://www.youtube.com/channel/UC...") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = {
                        viewModel.importFromText(linksInput)
                        showImportExportSheet = false
                    },
                    enabled = linksInput.isNotBlank(),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Импортировать из списка")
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
