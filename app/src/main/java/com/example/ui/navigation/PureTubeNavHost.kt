package com.example.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import coil.compose.AsyncImage
import com.example.domain.model.VideoItem
import com.example.player.PlayerEngine
import com.example.ui.screens.channel.ChannelScreen
import com.example.ui.screens.home.HomeScreen
import com.example.ui.screens.library.LibraryScreen
import com.example.ui.screens.player.PlayerScreen
import com.example.ui.screens.search.SearchScreen
import com.example.ui.screens.settings.SettingsScreen
import com.example.ui.screens.subscriptions.SubscriptionsScreen
import kotlinx.serialization.Serializable

@Serializable object HomeRoute
@Serializable object SubscriptionsRoute
@Serializable object LibraryRoute
@Serializable object SearchRoute
@Serializable data class PlayerRoute(val videoId: String)
@Serializable data class ChannelRoute(val channelId: String)
@Serializable object SettingsRoute

private data class TopLevelTab(
    val route: Any,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val topLevelTabs = listOf(
    TopLevelTab(HomeRoute, "Главная", Icons.Filled.Home, Icons.Outlined.Home, "nav_home"),
    TopLevelTab(SubscriptionsRoute, "Подписки", Icons.Filled.Subscriptions, Icons.Outlined.Subscriptions, "nav_subscriptions"),
    TopLevelTab(LibraryRoute, "Библиотека", Icons.Filled.VideoLibrary, Icons.Outlined.VideoLibrary, "nav_library"),
    TopLevelTab(SearchRoute, "Поиск", Icons.Filled.Search, Icons.Outlined.Search, "nav_search")
)

@Composable
fun PureTubeRoot(
    playerEngine: PlayerEngine,
    isInPictureInPictureMode: Boolean,
    initialVideoId: String? = null,
    onConsumeInitialVideoId: () -> Unit = {},
    onPlayerScreenChanged: (Boolean) -> Unit = {},
    onEnterPip: () -> Unit
) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    val isPlayerScreen = currentDestination?.hasRoute(PlayerRoute::class) == true
    val showTopLevelNav = !isInPictureInPictureMode && (
        currentDestination?.hasRoute(HomeRoute::class) == true ||
            currentDestination?.hasRoute(SubscriptionsRoute::class) == true ||
            currentDestination?.hasRoute(LibraryRoute::class) == true ||
            currentDestination?.hasRoute(SearchRoute::class) == true
        )

    val playbackSnap by playerEngine.snapshot.collectAsStateWithLifecycle()

    LaunchedEffect(isPlayerScreen) {
        onPlayerScreenChanged(isPlayerScreen)
    }

    LaunchedEffect(initialVideoId) {
        if (!initialVideoId.isNullOrBlank()) {
            navController.navigate(PlayerRoute(initialVideoId))
            onConsumeInitialVideoId()
        }
    }

    fun navigateToTab(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 700.dp && showTopLevelNav
        val showBottomNavBar = showTopLevelNav && !useNavigationRail
        val showMiniPlayer = !isInPictureInPictureMode && !isPlayerScreen && playbackSnap.currentVideoId != null

        Row(modifier = Modifier.fillMaxSize()) {
            if (useNavigationRail) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxHeight()
                ) {
                    Spacer(modifier = Modifier.weight(1f))
                    topLevelTabs.forEach { tab ->
                        val selected = currentDestination?.hierarchy?.any {
                            it.hasRoute(tab.route::class)
                        } == true
                        NavigationRailItem(
                            selected = selected,
                            onClick = { navigateToTab(tab.route) },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = tab.label
                                )
                            },
                            label = { Text(tab.label, maxLines = 1) },
                            modifier = Modifier.testTag(tab.testTag)
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                }
            }

            Scaffold(
                bottomBar = {
                    if (showMiniPlayer || showBottomNavBar) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            AnimatedVisibility(visible = showMiniPlayer) {
                                playbackSnap.currentVideoId?.let { activeId ->
                                    val progress = if (playbackSnap.durationMs > 0L) {
                                        (playbackSnap.currentPositionMs.toFloat() / playbackSnap.durationMs.toFloat())
                                            .coerceIn(0f, 1f)
                                    } else 0f

                                    MiniPlayerBar(
                                        video = playbackSnap.currentVideo,
                                        isPlaying = playbackSnap.isPlaying,
                                        progress = progress,
                                        onClick = {
                                            navController.navigate(PlayerRoute(activeId)) {
                                                launchSingleTop = true
                                            }
                                        },
                                        onTogglePlayPause = { playerEngine.togglePlayPause() },
                                        onClose = { playerEngine.stopPlayback() },
                                        modifier = if (!showBottomNavBar) {
                                            Modifier.navigationBarsPadding()
                                        } else {
                                            Modifier
                                        }
                                    )
                                }
                            }

                            if (showBottomNavBar) {
                                NavigationBar(
                                    containerColor = MaterialTheme.colorScheme.surface,
                                    windowInsets = WindowInsets.navigationBars
                                ) {
                                    topLevelTabs.forEach { tab ->
                                        val selected = currentDestination?.hierarchy?.any {
                                            it.hasRoute(tab.route::class)
                                        } == true
                                        NavigationBarItem(
                                            selected = selected,
                                            onClick = { navigateToTab(tab.route) },
                                            icon = {
                                                Icon(
                                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                    contentDescription = tab.label
                                                )
                                            },
                                            label = {
                                                Text(
                                                    text = tab.label,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                            },
                                            colors = NavigationBarItemDefaults.colors(
                                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                            ),
                                            modifier = Modifier.testTag(tab.testTag)
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                containerColor = MaterialTheme.colorScheme.background,
                modifier = Modifier.weight(1f)
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = HomeRoute,
                        enterTransition = { fadeIn(animationSpec = tween(180)) },
                        exitTransition = { fadeOut(animationSpec = tween(180)) }
                    ) {
                        composable<HomeRoute> {
                            HomeScreen(
                                onOpenPlayer = { videoId -> navController.navigate(PlayerRoute(videoId)) },
                                onOpenChannel = { chId -> navController.navigate(ChannelRoute(chId)) },
                                onOpenSearch = { navigateToTab(SearchRoute) },
                                onOpenSettings = { navController.navigate(SettingsRoute) }
                            )
                        }

                        composable<SubscriptionsRoute> {
                            SubscriptionsScreen(
                                onOpenPlayer = { videoId -> navController.navigate(PlayerRoute(videoId)) },
                                onOpenChannel = { chId -> navController.navigate(ChannelRoute(chId)) },
                                onOpenSettings = { navController.navigate(SettingsRoute) }
                            )
                        }

                        composable<LibraryRoute> {
                            LibraryScreen(
                                onOpenPlayer = { videoId -> navController.navigate(PlayerRoute(videoId)) },
                                onOpenChannel = { chId -> navController.navigate(ChannelRoute(chId)) },
                                onOpenSettings = { navController.navigate(SettingsRoute) }
                            )
                        }

                        composable<SearchRoute> {
                            SearchScreen(
                                onOpenPlayer = { videoId -> navController.navigate(PlayerRoute(videoId)) },
                                onOpenChannel = { chId -> navController.navigate(ChannelRoute(chId)) },
                                onOpenSettings = { navController.navigate(SettingsRoute) }
                            )
                        }

                        composable<ChannelRoute> {
                            ChannelScreen(
                                onBack = { navController.popBackStack() },
                                onOpenPlayer = { videoId -> navController.navigate(PlayerRoute(videoId)) }
                            )
                        }

                        composable<PlayerRoute> { backStackEntry ->
                            val route = backStackEntry.toRoute<PlayerRoute>()
                            PlayerScreen(
                                videoId = route.videoId,
                                isInPictureInPictureMode = isInPictureInPictureMode,
                                onEnterPip = onEnterPip,
                                onBack = { navController.popBackStack() },
                                onOpenChannel = { chId -> navController.navigate(ChannelRoute(chId)) }
                            )
                        }

                        composable<SettingsRoute> {
                            SettingsScreen(
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniPlayerBar(
    video: VideoItem?,
    isPlaying: Boolean,
    progress: Float,
    onClick: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("mini_player_bar")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                if (video != null && video.thumbnailUrl.isNotBlank()) {
                    AsyncImage(
                        model = video.thumbnailUrl,
                        contentDescription = video.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(68.dp)
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .width(68.dp)
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PlayArrow,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = video?.title ?: if (isPlaying) "Воспроизведение в фоне" else "На паузе",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    video?.channelName?.takeIf { it.isNotBlank() }?.let { channelName ->
                        Text(
                            text = channelName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("mini_player_play_pause")
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = if (isPlaying) "Пауза" else "Играть"
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("mini_player_close")
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = "Закрыть плеер")
                }
            }
            LinearProgressIndicator(
                progress = { progress },
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
            )
        }
    }
}
