package com.example.ui.screens.player

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.FastRewind
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.domain.model.DownloadStatus
import com.example.ui.components.DownloadQualityDialog
import com.example.ui.components.HtmlDescriptionText
import com.example.ui.components.PlaylistPickerSheet
import com.example.ui.components.PureTubeErrorState
import com.example.ui.components.VideoCard
import com.example.ui.components.formatDuration
import com.example.ui.components.formatSubscribers
import com.example.ui.components.formatViews
import com.example.ui.theme.SuccessGreen
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    videoId: String,
    isInPictureInPictureMode: Boolean,
    onEnterPip: () -> Unit,
    onBack: () -> Unit,
    onOpenChannel: (String) -> Unit,
    viewModel: PlayerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as? Activity
    val view = LocalView.current

    var isFullscreen by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var descriptionExpanded by remember { mutableStateOf(false) }
    var showQualityDialog by remember { mutableStateOf(false) }
    var showAudioTrackDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showPlaylistSheet by remember { mutableStateOf(false) }
    var showDownloadDialog by remember { mutableStateOf(false) }

    var gestureOverlayText by remember { mutableStateOf<String?>(null) }
    var gestureOverlayIcon by remember { mutableStateOf<ImageVector?>(null) }
    var verticalDragOffset by remember { mutableFloatStateOf(0f) }
    var seekFeedbackText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(videoId) {
        viewModel.switchVideo(videoId)
    }

    // Auto-hide controls while playing
    LaunchedEffect(controlsVisible, state.playback.isPlaying) {
        if (controlsVisible && state.playback.isPlaying) {
            delay(3500)
            controlsVisible = false
        }
    }

    // Auto-hide sponsor skipped pill
    LaunchedEffect(state.sponsorSkippedBanner) {
        if (state.sponsorSkippedBanner != null) {
            delay(2500)
            viewModel.dismissSponsorBanner()
        }
    }

    // Auto-hide seek feedback pill
    LaunchedEffect(seekFeedbackText) {
        if (seekFeedbackText != null) {
            delay(750)
            seekFeedbackText = null
        }
    }

    // Fullscreen system bars & orientation management
    DisposableEffect(isFullscreen) {
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (isFullscreen) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
        onDispose {
            if (isFullscreen && window != null) {
                WindowCompat.getInsetsController(window, view)
                    .show(WindowInsetsCompat.Type.systemBars())
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    BackHandler(enabled = isFullscreen) {
        isFullscreen = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .then(if (!isFullscreen && !isInPictureInPictureMode) Modifier.statusBarsPadding() else Modifier)
    ) {
        // Video Surface Container
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (isFullscreen || isInPictureInPictureMode) Modifier.fillMaxSize() else Modifier.aspectRatio(16f / 9f))
                .graphicsLayer {
                    if (!isInPictureInPictureMode) {
                        translationY = verticalDragOffset * 0.35f
                    }
                }
                .background(Color.Black)
                .pointerInput(isInPictureInPictureMode) {
                    if (!isInPictureInPictureMode) {
                        detectTapGestures(
                            onTap = { controlsVisible = !controlsVisible },
                            onDoubleTap = { offset ->
                                if (offset.x < size.width / 2f) {
                                    viewModel.seekBy(-10_000L)
                                    seekFeedbackText = "-10 сек"
                                } else {
                                    viewModel.seekBy(10_000L)
                                    seekFeedbackText = "+10 сек"
                                }
                            }
                        )
                    }
                }
                .pointerInput(isInPictureInPictureMode, isFullscreen) {
                    if (!isInPictureInPictureMode) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                when {
                                    verticalDragOffset < -95f -> onEnterPip()
                                    verticalDragOffset > 95f -> {
                                        if (isFullscreen) isFullscreen = false else onBack()
                                    }
                                }
                                verticalDragOffset = 0f
                                gestureOverlayText = null
                                gestureOverlayIcon = null
                            },
                            onDragCancel = {
                                verticalDragOffset = 0f
                                gestureOverlayText = null
                                gestureOverlayIcon = null
                            },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                verticalDragOffset = (verticalDragOffset + dragAmount).coerceIn(-220f, 220f)
                                when {
                                    verticalDragOffset < -36f -> {
                                        gestureOverlayIcon = Icons.Outlined.PictureInPictureAlt
                                        gestureOverlayText = "Картинка в картинке"
                                    }
                                    verticalDragOffset > 36f -> {
                                        gestureOverlayIcon = Icons.Outlined.KeyboardArrowDown
                                        gestureOverlayText = if (isFullscreen) {
                                            "Выйти из полного экрана"
                                        } else {
                                            "Свернуть в мини-плеер"
                                        }
                                    }
                                    else -> {
                                        gestureOverlayText = null
                                        gestureOverlayIcon = null
                                    }
                                }
                            }
                        )
                    }
                }
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        player = viewModel.playerEngine.getOrCreatePlayer()
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                },
                update = { pv ->
                    val p = viewModel.playerEngine.getOrCreatePlayer()
                    if (pv.player !== p) pv.player = p
                },
                modifier = Modifier.fillMaxSize()
            )

            if (state.playback.isBuffering || state.isLoading) {
                CircularProgressIndicator(
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            // Gesture Volume/Brightness overlay
            gestureOverlayText?.let { text ->
                Surface(
                    color = Color.Black.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        gestureOverlayIcon?.let {
                            Icon(it, contentDescription = null, tint = Color.White)
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(text = text, color = Color.White, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }

            // Double-tap seek feedback
            seekFeedbackText?.let { text ->
                Surface(
                    color = Color.Black.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(top = 80.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            if (text.startsWith("-")) Icons.Outlined.FastRewind else Icons.Outlined.FastForward,
                            contentDescription = null,
                            tint = Color.White
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = text, color = Color.White, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            // SponsorBlock skipped banner
            state.sponsorSkippedBanner?.let { banner ->
                Surface(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp)
                ) {
                    Text(
                        text = banner,
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            // Custom Controls Overlay (hidden in PiP)
            if (!isInPictureInPictureMode) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = controlsVisible,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.45f))
                    ) {
                        // Top bar inside player
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.TopCenter)
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                        ) {
                            IconButton(
                                onClick = {
                                    if (isFullscreen) isFullscreen = false else onBack()
                                },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Назад",
                                    tint = Color.White
                                )
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            if (!state.isOfflinePlayback) {
                                if (state.availableAudioTracks.isNotEmpty()) {
                                    IconButton(
                                        onClick = { showAudioTrackDialog = true },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("player_audio_track_button")
                                    ) {
                                        Icon(
                                            Icons.Outlined.RecordVoiceOver,
                                            contentDescription = "Аудиодорожка",
                                            tint = if (state.availableAudioTracks.size > 1) MaterialTheme.colorScheme.primary else Color.White
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { showSubtitleDialog = true },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        Icons.Outlined.ClosedCaption,
                                        contentDescription = "Субтитры",
                                        tint = if (state.selectedSubtitle != null) MaterialTheme.colorScheme.primary else Color.White
                                    )
                                }
                                IconButton(
                                    onClick = { showQualityDialog = true },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        Icons.Outlined.HighQuality,
                                        contentDescription = "Качество",
                                        tint = Color.White
                                    )
                                }
                            }
                            IconButton(
                                onClick = { showSpeedDialog = true },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Outlined.Speed, contentDescription = "Скорость", tint = Color.White)
                            }
                            IconButton(
                                onClick = onEnterPip,
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    Icons.Outlined.PictureInPictureAlt,
                                    contentDescription = "Картинка в картинке",
                                    tint = Color.White
                                )
                            }
                        }

                        // Center Play/Pause
                        IconButton(
                            onClick = { viewModel.togglePlayPause() },
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(60.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f))
                                .testTag("player_play_pause")
                        ) {
                            Icon(
                                imageVector = if (state.playback.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                contentDescription = if (state.playback.isPlaying) "Пауза" else "Воспроизвести",
                                tint = Color.White,
                                modifier = Modifier.size(34.dp)
                            )
                        }

                        // Bottom Seekbar + Fullscreen
                        val duration = state.playback.durationMs.coerceAtLeast(1L)
                        val pos = state.playback.currentPositionMs.coerceIn(0L, duration)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "${formatDuration(pos / 1000L)} / ${formatDuration(duration / 1000L)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                                Spacer(modifier = Modifier.weight(1f))
                                IconButton(
                                    onClick = { isFullscreen = !isFullscreen },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = if (isFullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                                        contentDescription = "Полный экран",
                                        tint = Color.White
                                    )
                                }
                            }
                            Slider(
                                value = pos.toFloat(),
                                onValueChange = { viewModel.seekTo(it.toLong()) },
                                valueRange = 0f..duration.toFloat(),
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.35f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }

        // Scrollable Details + Related Videos below player
        if (!isFullscreen && !isInPictureInPictureMode) {
            if (state.errorMessage != null && state.video == null) {
                PureTubeErrorState(
                    message = state.errorMessage.orEmpty(),
                    onRetry = { viewModel.retry() }
                )
            } else {
                val video = state.video
                val details = state.details
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (video != null) {
                        item {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    text = video.title,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                val subMeta = buildList {
                                    val views = formatViews(video.viewCount)
                                    if (views.isNotBlank()) add(views)
                                    if (video.uploadedAtText.isNotBlank()) add(video.uploadedAtText)
                                    if (state.isOfflinePlayback) add("Оффлайн-файл")
                                }.joinToString(" · ")
                                if (subMeta.isNotBlank()) {
                                    Text(
                                        text = subMeta,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                Spacer(modifier = Modifier.height(14.dp))

                                // Channel row + Subscribe button
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            if (video.channelId.isNotBlank()) onOpenChannel(video.channelId)
                                        }
                                        .padding(vertical = 4.dp)
                                ) {
                                    AsyncImage(
                                        model = video.channelAvatarUrl,
                                        contentDescription = video.channelName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = video.channelName,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val subs = formatSubscribers(details?.subscriberCount ?: -1L)
                                        if (subs.isNotBlank()) {
                                            Text(
                                                text = subs,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Button(
                                        onClick = { viewModel.toggleSubscribe() },
                                        shape = RoundedCornerShape(10.dp),
                                        colors = if (state.isSubscribed) {
                                            ButtonDefaults.buttonColors(
                                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                                contentColor = MaterialTheme.colorScheme.onSurface
                                            )
                                        } else {
                                            ButtonDefaults.buttonColors(
                                                containerColor = MaterialTheme.colorScheme.primary
                                            )
                                        },
                                        modifier = Modifier.testTag("player_subscribe_button")
                                    ) {
                                        Text(if (state.isSubscribed) "Вы подписаны" else "Подписаться")
                                    }
                                }

                                Spacer(modifier = Modifier.height(12.dp))

                                // Action buttons row
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    item {
                                        PlayerActionPill(
                                            icon = Icons.Outlined.WatchLater,
                                            label = if (state.isInWatchLater) "В списке" else "Смотреть позже",
                                            active = state.isInWatchLater,
                                            onClick = { viewModel.toggleWatchLater() }
                                        )
                                    }
                                    item {
                                        PlayerActionPill(
                                            icon = Icons.Outlined.PlaylistAdd,
                                            label = "Сохранить",
                                            active = false,
                                            onClick = { showPlaylistSheet = true }
                                        )
                                    }
                                    item {
                                        val dl = state.downloadItem
                                        val isDone = dl?.status == DownloadStatus.COMPLETED
                                        val isRunning = dl?.status == DownloadStatus.DOWNLOADING ||
                                            dl?.status == DownloadStatus.QUEUED
                                        PlayerActionPill(
                                            icon = if (isDone) Icons.Outlined.DownloadDone else Icons.Outlined.Download,
                                            label = when {
                                                isDone -> "Скачано"
                                                isRunning -> "${dl?.progress ?: 0}%"
                                                else -> "Скачать"
                                            },
                                            active = isDone,
                                            onClick = { if (!isDone && !isRunning) showDownloadDialog = true }
                                        )
                                    }
                                    item {
                                        PlayerActionPill(
                                            icon = Icons.Outlined.Share,
                                            label = "Поделиться",
                                            active = false,
                                            onClick = {
                                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                    action = Intent.ACTION_SEND
                                                    putExtra(Intent.EXTRA_TEXT, video.url)
                                                    type = "text/plain"
                                                }
                                                context.startActivity(Intent.createChooser(sendIntent, null))
                                            }
                                        )
                                    }
                                }

                                // Expandable Description with clean HTML rendering + clickable timestamps/links
                                val desc = details?.description.orEmpty()
                                if (desc.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .then(
                                                if (!descriptionExpanded) {
                                                    Modifier.clickable { descriptionExpanded = true }
                                                } else {
                                                    Modifier
                                                }
                                            )
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable { descriptionExpanded = !descriptionExpanded }
                                                    .padding(vertical = 2.dp)
                                            ) {
                                                Text(
                                                    text = "Описание",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Icon(
                                                    imageVector = if (descriptionExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                                    contentDescription = if (descriptionExpanded) "Свернуть описание" else "Развернуть описание"
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(6.dp))
                                            HtmlDescriptionText(
                                                rawHtml = desc,
                                                maxLines = if (descriptionExpanded) Int.MAX_VALUE else 3,
                                                onTimestampClick = { targetMs ->
                                                    viewModel.seekTo(targetMs)
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }

                    val related = details?.relatedVideos.orEmpty()
                    if (related.isNotEmpty()) {
                        item {
                            Text(
                                text = "Похожие видео",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                            )
                        }
                        items(related, key = { it.id }) { rel ->
                            VideoCard(
                                video = rel,
                                onClick = { viewModel.switchVideo(rel.id) },
                                onChannelClick = {
                                    if (rel.channelId.isNotBlank()) onOpenChannel(rel.channelId)
                                },
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showQualityDialog) {
        AlertDialog(
            onDismissRequest = { showQualityDialog = false },
            title = { Text("Качество видео") },
            text = {
                Column {
                    state.availableQualities.forEach { q ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.selectQuality(q)
                                    showQualityDialog = false
                                }
                                .padding(vertical = 8.dp)
                        ) {
                            RadioButton(
                                selected = q == state.selectedQuality,
                                onClick = {
                                    viewModel.selectQuality(q)
                                    showQualityDialog = false
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            val fpsLabel = if (q.fps > 30) " ${q.fps}fps" else ""
                            Text("${q.resolution}$fpsLabel")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQualityDialog = false }) { Text("Закрыть") }
            }
        )
    }

    if (showAudioTrackDialog) {
        AlertDialog(
            onDismissRequest = { showAudioTrackDialog = false },
            title = { Text("Аудиодорожка") },
            text = {
                Column {
                    state.availableAudioTracks.forEach { track ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    viewModel.selectAudioTrack(track)
                                    showAudioTrackDialog = false
                                }
                                .padding(vertical = 8.dp)
                        ) {
                            RadioButton(
                                selected = track == state.selectedAudioTrack,
                                onClick = {
                                    viewModel.selectAudioTrack(track)
                                    showAudioTrackDialog = false
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = track.displayTitle,
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAudioTrackDialog = false }) { Text("Закрыть") }
            }
        )
    }

    if (showSpeedDialog) {
        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            title = { Text("Скорость воспроизведения") },
            text = {
                Column {
                    speeds.forEach { spd ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.setPlaybackSpeed(spd)
                                    showSpeedDialog = false
                                }
                                .padding(vertical = 6.dp)
                        ) {
                            RadioButton(
                                selected = state.playback.playbackSpeed == spd,
                                onClick = {
                                    viewModel.setPlaybackSpeed(spd)
                                    showSpeedDialog = false
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("${spd}x")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSpeedDialog = false }) { Text("Закрыть") }
            }
        )
    }

    if (showSubtitleDialog) {
        AlertDialog(
            onDismissRequest = { showSubtitleDialog = false },
            title = { Text("Субтитры") },
            text = {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                viewModel.selectSubtitle(null)
                                showSubtitleDialog = false
                            }
                            .padding(vertical = 6.dp)
                    ) {
                        RadioButton(
                            selected = state.selectedSubtitle == null,
                            onClick = {
                                viewModel.selectSubtitle(null)
                                showSubtitleDialog = false
                            }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Выключены")
                    }
                    state.availableSubtitles.forEach { sub ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.selectSubtitle(sub)
                                    showSubtitleDialog = false
                                }
                                .padding(vertical = 6.dp)
                        ) {
                            RadioButton(
                                selected = state.selectedSubtitle == sub,
                                onClick = {
                                    viewModel.selectSubtitle(sub)
                                    showSubtitleDialog = false
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (sub.isAutoGenerated) "${sub.displayName} (авто)" else sub.displayName
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSubtitleDialog = false }) { Text("Закрыть") }
            }
        )
    }

    if (showPlaylistSheet) {
        PlaylistPickerSheet(
            playlists = state.playlists,
            onDismiss = { showPlaylistSheet = false },
            onSelectPlaylist = { plId ->
                viewModel.addToPlaylist(plId)
                showPlaylistSheet = false
            },
            onCreatePlaylist = { title ->
                viewModel.createPlaylistAndAdd(title)
                showPlaylistSheet = false
            }
        )
    }

    if (showDownloadDialog) {
        DownloadQualityDialog(
            initialQuality = state.defaultDownloadQuality,
            onDismiss = { showDownloadDialog = false },
            onConfirm = { quality ->
                viewModel.startDownload(quality)
                showDownloadDialog = false
            }
        )
    }
}

@Composable
private fun PlayerActionPill(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Surface(
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (active) SuccessGreen else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
