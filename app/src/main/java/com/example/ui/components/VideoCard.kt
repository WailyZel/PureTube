package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.NotInterested
import androidx.compose.material.icons.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.domain.model.VideoItem
import com.example.domain.model.WatchedDisplayMode
import com.example.ui.theme.SuccessGreen

@Composable
fun VideoCard(
    video: VideoItem,
    onClick: () -> Unit,
    onChannelClick: (() -> Unit)? = null,
    onToggleWatchLater: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null,
    onNotInterested: (() -> Unit)? = null,
    onHideChannel: (() -> Unit)? = null,
    onToggleWatched: (() -> Unit)? = null,
    watchedDisplayMode: WatchedDisplayMode = WatchedDisplayMode.DIM_AND_BADGE,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }

    val isFullyWatched = video.isWatched
    val isPartiallyWatched = !isFullyWatched && video.watchedProgress >= 0.05f
    val dimCard = isFullyWatched && watchedDisplayMode == WatchedDisplayMode.DIM_AND_BADGE

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag("video_card_${video.id}")
            .padding(bottom = 8.dp)
    ) {
        // 16:9 Thumbnail with 12dp radius, duration badge, downloaded badge, watched badge, and progress bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            AsyncImage(
                model = video.thumbnailUrl,
                contentDescription = video.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .alpha(if (dimCard) 0.62f else 1f)
            )

            // Offline badge
            if (video.isDownloaded) {
                Surface(
                    color = Color.Black.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DownloadDone,
                            contentDescription = "Скачано",
                            tint = SuccessGreen,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Скачано",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }

            // Watched / Partially watched status pill
            if (isFullyWatched) {
                Surface(
                    color = Color.Black.copy(alpha = 0.80f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = "Просмотрено",
                            tint = SuccessGreen,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Просмотрено",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            } else if (isPartiallyWatched) {
                val pct = (video.watchedProgress * 100f).toInt().coerceIn(1, 99)
                Surface(
                    color = Color.Black.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Schedule,
                            contentDescription = "Недосмотрено",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "$pct%",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }

            // Duration badge
            Surface(
                color = Color.Black.copy(alpha = 0.80f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(horizontal = 8.dp, vertical = if (video.watchedProgress > 0f) 10.dp else 8.dp)
            ) {
                Text(
                    text = formatDuration(video.durationSec),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }

            // Watched progress bar at bottom edge of thumbnail
            if (video.watchedProgress > 0.02f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.White.copy(alpha = 0.25f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(video.watchedProgress)
                            .height(3.dp)
                            .background(if (isFullyWatched) SuccessGreen else MaterialTheme.colorScheme.primary)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Channel avatar + Title + Metadata + Overflow Menu
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (dimCard) 0.76f else 1f),
            verticalAlignment = Alignment.Top
        ) {
            if (video.channelAvatarUrl.isNotBlank() || onChannelClick != null) {
                Box(
                    modifier = Modifier
                        .padding(start = 4.dp, end = 12.dp)
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .then(
                            if (onChannelClick != null) {
                                Modifier.clickable(onClick = onChannelClick)
                            } else Modifier
                        )
                ) {
                    if (video.channelAvatarUrl.isNotBlank()) {
                        AsyncImage(
                            model = video.channelAvatarUrl,
                            contentDescription = video.channelName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize()
                        )
                    } else {
                        Text(
                            text = video.channelName.take(1).uppercase(),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier.width(4.dp))
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = video.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                val metaLine = buildList {
                    if (video.channelName.isNotBlank()) add(video.channelName)
                    val viewsText = formatViews(video.viewCount)
                    if (viewsText.isNotBlank()) add(viewsText)
                    if (video.uploadedAtText.isNotBlank()) add(video.uploadedAtText)
                }.joinToString(" · ")

                if (metaLine.isNotBlank()) {
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("video_menu_${video.id}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MoreVert,
                        contentDescription = "Меню видео",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }

                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    onToggleWatched?.let { action ->
                        val hasProgress = isFullyWatched || isPartiallyWatched
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (hasProgress) "Сбросить отметку просмотра"
                                    else "Отметить как просмотренное"
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    if (hasProgress) Icons.Outlined.Restore else Icons.Outlined.CheckCircle,
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                action()
                            }
                        )
                    }
                    onToggleWatchLater?.let { action ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (video.isInWatchLater) "Убрать из «Смотреть позже»"
                                    else "Смотреть позже"
                                )
                            },
                            leadingIcon = {
                                Icon(Icons.Outlined.WatchLater, contentDescription = null)
                            },
                            onClick = {
                                menuExpanded = false
                                action()
                            }
                        )
                    }
                    onAddToPlaylist?.let { action ->
                        DropdownMenuItem(
                            text = { Text("Сохранить в плейлист") },
                            leadingIcon = {
                                Icon(Icons.Outlined.PlaylistAdd, contentDescription = null)
                            },
                            onClick = {
                                menuExpanded = false
                                action()
                            }
                        )
                    }
                    onDownload?.let { action ->
                        DropdownMenuItem(
                            text = { Text(if (video.isDownloaded) "Уже скачано" else "Скачать") },
                            leadingIcon = {
                                Icon(
                                    if (video.isDownloaded) Icons.Outlined.DownloadDone else Icons.Outlined.Download,
                                    contentDescription = null
                                )
                            },
                            enabled = !video.isDownloaded,
                            onClick = {
                                menuExpanded = false
                                action()
                            }
                        )
                    }
                    onNotInterested?.let { action ->
                        DropdownMenuItem(
                            text = { Text("Не интересно") },
                            leadingIcon = {
                                Icon(Icons.Outlined.NotInterested, contentDescription = null)
                            },
                            onClick = {
                                menuExpanded = false
                                action()
                            }
                        )
                    }
                    onHideChannel?.let { action ->
                        if (video.channelId.isNotBlank()) {
                            DropdownMenuItem(
                                text = { Text("Скрыть канал") },
                                leadingIcon = {
                                    Icon(Icons.Outlined.Block, contentDescription = null)
                                },
                                onClick = {
                                    menuExpanded = false
                                    action()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
