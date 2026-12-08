package io.snapbug.recorder

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding

import io.snapbug.annotation.Annotation
import io.snapbug.annotation.AnnotationColorScheme
import io.snapbug.annotation.AnnotationData
import io.snapbug.annotation.AnnotationScreen
import io.snapbug.annotation.AnnotationTheme
import io.snapbug.annotation.GradientPillButton
import io.snapbug.annotation.toAnnotationData
import io.snapbug.recorder.annotation.rememberRecorderAnnotationStrings
import io.snapbug.recorder.auth.AuthManager
import io.snapbug.recorder.auth.AuthState
import io.snapbug.recorder.auth.LoginScreen
import io.snapbug.recorder.auth.SupabaseAuth
import io.snapbug.recorder.auth.SupabaseEnvConfig
import io.snapbug.recorder.auth.isConfigured
import io.snapbug.recorder.auth.createAuthPrefs
import io.snapbug.recorder.connection.DesktopConnectionState
import io.snapbug.recorder.connection.RelayEnvironment
import io.snapbug.recorder.home.HomeScreen
import io.snapbug.sdk.debugfeedback.qr.ConnectionInfo
import io.snapbug.recorder.onboarding.OnboardingFlow
import io.snapbug.recorder.splash.SplashScreen
import io.snapbug.recorder.theme.snapbugGradientBackground
import io.snapbug.sdk.debugfeedback.platform.rememberAudioRecorder
import io.snapbug.recorder.platform.rememberOnboardingCompleted
import io.snapbug.recorder.platform.rememberVideoRecorderLauncher
import io.snapbug.sdk.debugfeedback.platform.readFileBytes
import io.snapbug.recorder.recording.RecordingScreen
import io.snapbug.recorder.theme.RecorderTheme
import io.snapbug.recorder.update.UpdateAvailable
import io.snapbug.recorder.update.UpdateBanner
import io.snapbug.recorder.update.UpdateChecker
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.annotation_share
import recorderapp.composeapp.generated.resources.editor_audio_attached
import recorderapp.composeapp.generated.resources.editor_audio_recording
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Home : Screen
    data class Editor(val imageBitmap: ImageBitmap, val imageBytes: ByteArray) : Screen

    data object Recording : Screen
    data class VideoFrames(val videoBytes: ByteArray) : Screen
}

@Composable
fun App(
    onAnnotationDone: (imageBytes: ByteArray, description: String?, audioPath: String?, annotations: List<AnnotationData>) -> Unit = { _, _, _, _ -> },
    onShareVideo: (ByteArray) -> Unit = {},
    onOpenIssues: () -> Unit = {},
    connectionState: StateFlow<DesktopConnectionState>? = null,
    onConnect: (ConnectionInfo) -> Unit = {},
    onDisconnect: () -> Unit = {},
) {
    val daemonFlow = connectionState ?: remember { MutableStateFlow(DesktopConnectionState.Disconnected) }
    val daemonConnection by daemonFlow.collectAsState()
    RecorderTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .snapbugGradientBackground(),
        ) {
            var showSplash by remember { mutableStateOf(true) }
            val onboardingPrefs = rememberOnboardingCompleted()

            if (showSplash) {
                SplashScreen(onFinished = { showSplash = false })
                return@Box
            }

            if (!onboardingPrefs.isCompleted) {
                OnboardingFlow(
                    onComplete = { onboardingPrefs.markCompleted() },
                )
                return@Box
            }

            val authManager = remember {
                AuthManager(
                    prefs = createAuthPrefs(),
                    googleBridge = SupabaseAuth.bridge(RelayEnvironment.current),
                ).also { it.start() }
            }
            val authState by authManager.state.collectAsState()

            // Sign-in is OPTIONAL (Google only): the recorder works fully without an account (it
            // connects to relay as role=mobile by room code, no token needed). We only block on
            // Initializing; SignedOut falls through to the main UI. The login screen is shown on
            // demand from Home via `showLogin`.
            var showLogin by remember { mutableStateOf(false) }
            val auth = authState
            if (auth is AuthState.Initializing) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                return@Box
            }
            LaunchedEffect(auth) {
                if (auth is AuthState.SignedIn) showLogin = false
            }
            if (showLogin && auth is AuthState.SignedOut) {
                LoginScreen(
                    onDismiss = { showLogin = false },
                )
                return@Box
            }

            var currentScreen by remember { mutableStateOf<Screen>(Screen.Home) }
            var updateInfo by remember { mutableStateOf<UpdateAvailable?>(null) }
            val scope = rememberCoroutineScope()

            LaunchedEffect(Unit) {
                updateInfo = UpdateChecker.checkForUpdate("1.0.0")
            }

            val audioRecorder = rememberAudioRecorder()
            var audioPath by remember { mutableStateOf<String?>(null) }

            val videoLauncher = rememberVideoRecorderLauncher(
                onRecordingStarted = { currentScreen = Screen.Recording },
            )

            Column(modifier = Modifier.fillMaxSize()) {
                updateInfo?.let { update ->
                    UpdateBanner(
                        latestVersion = update.latestVersion,
                        changelog = update.changelog,
                        onUpdate = { /* TODO: open store URL */ },
                        onDismiss = { updateInfo = null },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }

            when (val screen = currentScreen) {
                is Screen.Home -> {
                    HomeScreen(
                        onImagePicked = { bitmap, bytes ->
                            onboardingPrefs.markFirstScreenshot()
                            currentScreen = Screen.Editor(bitmap, bytes)
                        },
                        onOpenIssues = onOpenIssues,
                        showCtaBanner = onboardingPrefs.hasFirstScreenshot,
                        connectionState = daemonConnection,
                        onConnect = onConnect,
                        onDisconnect = onDisconnect,
                        signedInLabel = (authState as? AuthState.SignedIn)?.label,
                        onSignOut = { authManager.signOut() },
                        // Google is the only sign-in; hide the entry point if it isn't configured.
                        onSignIn = if (SupabaseEnvConfig.forEnvironment(RelayEnvironment.current).isConfigured()) {
                            { showLogin = true }
                        } else {
                            null
                        },
                    )
                }
                is Screen.Editor -> {
                    val recAudioLabel = when {
                        audioRecorder.isRecording -> stringResource(Res.string.editor_audio_recording)
                        audioPath != null -> stringResource(Res.string.editor_audio_attached)
                        else -> ""
                    }
                    AnnotationScreen(
                        imageBitmap = screen.imageBitmap,
                        strings = rememberRecorderAnnotationStrings(),
                        showArrowLabelDialog = true,
                        colors = AnnotationColorScheme.light(),
                        bottomBar = { annotations ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                IconToolChip(
                                    icon = if (audioRecorder.isRecording) Icons.Default.Stop else Icons.Default.Mic,
                                    isActive = audioRecorder.isRecording,
                                    onClick = {
                                        if (audioRecorder.isRecording) {
                                            audioPath = audioRecorder.stop()
                                        } else {
                                            audioPath = null
                                            audioRecorder.start()
                                        }
                                    },
                                )
                                if (recAudioLabel.isNotBlank()) {
                                    Text(
                                        text = recAudioLabel,
                                        color = if (audioRecorder.isRecording) AnnotationTheme.colors.error else AnnotationTheme.colors.onSurfaceVariant,
                                        fontSize = 12.sp,
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                GradientPillButton(text = stringResource(Res.string.annotation_share)) {
                                    val finalAudioPath = if (audioRecorder.isRecording) {
                                        audioRecorder.stop()
                                    } else {
                                        audioPath
                                    }

                                    val description = annotations.mapNotNull { ann ->
                                        when (ann) {
                                            is Annotation.Arrow -> ann.label
                                            is Annotation.TextLabel -> ann.text
                                            is Annotation.Rect -> ann.label
                                            else -> null
                                        }
                                    }.filter { it.isNotBlank() }.joinToString("\n").ifBlank { null }

                                    val annotationData = annotations.mapIndexed { index, ann ->
                                        ann.toAnnotationData(
                                            imageWidth = screen.imageBitmap.width.toFloat(),
                                            imageHeight = screen.imageBitmap.height.toFloat(),
                                            id = "ann-$index",
                                        )
                                    }

                                    onAnnotationDone(screen.imageBytes, description, finalAudioPath, annotationData)
                                    audioPath = null
                                    currentScreen = Screen.Home
                                }
                            }
                        },
                        onDismiss = {
                            audioRecorder.cancel()
                            audioPath = null
                            currentScreen = Screen.Home
                        },
                    )
                }
                is Screen.Recording -> {
                    RecordingScreen(
                        onStop = {
                            scope.launch {
                                val path = videoLauncher.stopAndGetPath()
                                val file = if (path != null) readFileBytes(path) else null
                                currentScreen = if (file != null) {
                                    Screen.VideoFrames(file)
                                } else {
                                    Screen.Home
                                }
                            }
                        },
                        onCancel = {
                            videoLauncher.cancel()
                            currentScreen = Screen.Home
                        },
                    )
                }
                is Screen.VideoFrames -> {
                    // Frame extraction is platform-specific and not wired into
                    // commonMain, so we show placeholder tiles here. Selection +
                    // description are captured, then the recorded video is handed
                    // to the existing share flow via onShareVideo.
                    val placeholderFrames = remember(screen.videoBytes) {
                        List(4) { i ->
                            io.snapbug.recorder.video.FrameThumbnail(
                                id = i,
                                durationLabel = "0:${(i * 4).toString().padStart(2, '0')}",
                                selected = i == 0,
                            )
                        }
                    }
                    io.snapbug.recorder.video.VideoFrameSelectionScreen(
                        frames = placeholderFrames,
                        onCancel = { currentScreen = Screen.Home },
                        onNext = { _, _ ->
                            onShareVideo(screen.videoBytes)
                            currentScreen = Screen.Home
                        },
                    )
                }
            }
            }
        }
    }
}

/**
 * Icon variant of the annotation [ToolChip]. Skia/iOS can't render emoji, so the
 * audio record/stop control uses Material vector icons instead of glyphs while
 * keeping the annotation editor's chip styling.
 */
@Composable
private fun IconToolChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isActive: Boolean,
    onClick: () -> Unit,
) {
    val colors = AnnotationTheme.colors
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (isActive) colors.activeTool else colors.surface)
            .border(1.dp, if (isActive) colors.activeTool else colors.outline, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isActive) colors.onActiveTool else colors.onSurface,
            modifier = Modifier.size(18.dp),
        )
    }
}

internal expect fun currentTimeMillis(): Long
