package com.example

import android.Manifest
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.repository.ChannelRepositoryImpl
import com.example.domain.model.AppSettings
import com.example.domain.model.AuthUser
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.SettingsRepository
import com.example.player.PlayerEngine
import com.example.ui.navigation.PureTubeRoot
import com.example.ui.screens.auth.AuthScreen
import com.example.ui.theme.PureTubeTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import javax.inject.Inject

private sealed interface AuthGateState {
    data object Loading : AuthGateState
    data object Unauthenticated : AuthGateState
    data class Authenticated(val user: AuthUser) : AuthGateState
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var authRepository: AuthRepository

    @Inject
    lateinit var playerEngine: PlayerEngine

    private var inPipMode by mutableStateOf(false)
    private var isOnPlayerScreen by mutableStateOf(false)
    private var pendingOpenVideoId by mutableStateOf<String?>(null)

    private val pipControlReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_PIP_TOGGLE_PLAY -> playerEngine.togglePlayPause()
                ACTION_PIP_FORWARD_10S -> playerEngine.seekBy(10_000L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingOpenVideoId = intent?.getStringExtra(ChannelRepositoryImpl.EXTRA_OPEN_VIDEO_ID)

        val filter = IntentFilter().apply {
            addAction(ACTION_PIP_TOGGLE_PLAY)
            addAction(ACTION_PIP_FORWARD_10S)
        }
        ContextCompat.registerReceiver(
            this,
            pipControlReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        setContent {
            val settings by settingsRepository.settings
                .catch {
                    if (it is CancellationException) throw it
                    emit(AppSettings())
                }
                .collectAsStateWithLifecycle(initialValue = AppSettings())
            val authGate by authRepository.currentUser
                .map { user ->
                    if (user == null) AuthGateState.Unauthenticated
                    else AuthGateState.Authenticated(user)
                }
                .catch {
                    if (it is CancellationException) throw it
                    emit(AuthGateState.Unauthenticated)
                }
                .collectAsStateWithLifecycle(initialValue = AuthGateState.Loading)
            val playbackSnap by playerEngine.snapshot.collectAsStateWithLifecycle()

            LaunchedEffect(authGate) {
                if (authGate is AuthGateState.Unauthenticated && playerEngine.snapshot.value.currentVideoId != null) {
                    playerEngine.stopPlayback()
                }
            }

            LaunchedEffect(playbackSnap.isPlaying, isOnPlayerScreen) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                    packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
                ) {
                    runCatching {
                        setPictureInPictureParams(
                            buildPipParams(
                                isPlaying = playbackSnap.isPlaying,
                                autoEnter = isOnPlayerScreen && playbackSnap.isPlaying
                            )
                        )
                    }
                }
            }

            // Request POST_NOTIFICATIONS politely on Android 13+ for download/playback/subscription bell alerts
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val notificationLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                    onResult = {}
                )
                LaunchedEffect(Unit) {
                    val granted = ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                    if (!granted) {
                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }

            PureTubeTheme(
                themeMode = settings.themeMode,
                accentPreset = settings.accentPreset,
                dynamicColor = settings.dynamicColor
            ) {
                when (val gate = authGate) {
                    AuthGateState.Loading -> {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background)
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    AuthGateState.Unauthenticated -> {
                        AuthScreen()
                    }
                    is AuthGateState.Authenticated -> {
                        key(gate.user.uid) {
                            PureTubeRoot(
                                playerEngine = playerEngine,
                                isInPictureInPictureMode = inPipMode,
                                initialVideoId = pendingOpenVideoId,
                                onConsumeInitialVideoId = { pendingOpenVideoId = null },
                                onPlayerScreenChanged = { onPlayer -> isOnPlayerScreen = onPlayer },
                                onEnterPip = { enterPipIfSupported() }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(pipControlReceiver) }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(ChannelRepositoryImpl.EXTRA_OPEN_VIDEO_ID)?.let { vid ->
            pendingOpenVideoId = vid
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
            isOnPlayerScreen &&
            playerEngine.snapshot.value.isPlaying
        ) {
            enterPipIfSupported()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPipMode = isInPictureInPictureMode
    }

    private fun enterPipIfSupported() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) {
            val isPlaying = playerEngine.snapshot.value.isPlaying
            val params = buildPipParams(
                isPlaying = isPlaying,
                autoEnter = isOnPlayerScreen && isPlaying
            )
            enterPictureInPictureMode(params)
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun buildPipParams(
        isPlaying: Boolean,
        autoEnter: Boolean
    ): PictureInPictureParams {
        val playPauseIntent = PendingIntent.getBroadcast(
            this,
            101,
            Intent(ACTION_PIP_TOGGLE_PLAY).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val playPauseIcon = Icon.createWithResource(
            this,
            if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        )
        val playPauseAction = RemoteAction(
            playPauseIcon,
            if (isPlaying) "Пауза" else "Играть",
            if (isPlaying) "Пауза" else "Воспроизвести",
            playPauseIntent
        )

        val forwardIntent = PendingIntent.getBroadcast(
            this,
            102,
            Intent(ACTION_PIP_FORWARD_10S).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val forwardAction = RemoteAction(
            Icon.createWithResource(this, android.R.drawable.ic_media_ff),
            "+10с",
            "Перемотать на 10 секунд вперёд",
            forwardIntent
        )

        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .setActions(listOf(playPauseAction, forwardAction))

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter)
            builder.setSeamlessResizeEnabled(true)
        }

        return builder.build()
    }

    companion object {
        private const val ACTION_PIP_TOGGLE_PLAY = "com.example.puretube.ACTION_PIP_TOGGLE_PLAY"
        private const val ACTION_PIP_FORWARD_10S = "com.example.puretube.ACTION_PIP_FORWARD_10S"
    }
}
