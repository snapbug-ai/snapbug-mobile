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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding

import io.snapbug.annotation.Annotation
import io.snapbug.annotation.AnnotationColorScheme
import io.snapbug.annotation.AnnotationData
import io.snapbug.annotation.AnnotationScreen
import io.snapbug.annotation.AnnotationTheme
import io.snapbug.recorder.designsystem.RecorderButton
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
import io.snapbug.sdk.debugfeedback.platform.rememberAudioRecorder
import io.snapbug.recorder.platform.rememberOnboardingCompleted
import io.snapbug.recorder.capture.IncomingCapture
import io.snapbug.recorder.report.BugReport
import io.snapbug.recorder.report.ReportOutcome
import io.snapbug.recorder.report.ReportSaver
import io.snapbug.recorder.report.ProjectSelector
import io.snapbug.recorder.report.ReportTypeSelector
import io.snapbug.recorder.video.VideoReportScreen
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.getString
import io.snapbug.recorder.theme.RecorderTheme
import io.snapbug.recorder.update.UpdateAvailable
import io.snapbug.recorder.update.UpdateBanner
import io.snapbug.recorder.update.UpdateChecker
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.annotation_done
import recorderapp.composeapp.generated.resources.editor_audio_attached
import recorderapp.composeapp.generated.resources.editor_audio_recording
import recorderapp.composeapp.generated.resources.report_save_failed
import recorderapp.composeapp.generated.resources.report_saved_offline
import recorderapp.composeapp.generated.resources.report_saved_sending
import io.snapbug.sdk.debugfeedback.flow.ProjectRef
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Home : Screen
    data class Editor(val imageBitmap: ImageBitmap, val imageBytes: ByteArray, val capturedApp: String? = null) : Screen
    data class Video(val path: String, val capturedApp: String? = null) : Screen
    data object Issues : Screen
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun App(
    reportSaver: ReportSaver,
    incoming: StateFlow<IncomingCapture?>,
    onIncomingConsumed: () -> Unit,
    onShareVideo: (path: String) -> Unit,
    issuesScreen: (@Composable (onBack: () -> Unit) -> Unit)?,
    connectionState: StateFlow<DesktopConnectionState>,
    // Desktop projects as last received; empty hides the project picker on the send screens.
    projects: StateFlow<List<ProjectRef>> = MutableStateFlow(emptyList()),
    onConnect: (ConnectionInfo) -> Unit,
    onDisconnect: () -> Unit,
    // iOS inbox: Home is showing, the next queued recording may be handed over.
    onReadyForNextCapture: () -> Unit = {},
    // iOS inbox: a non-Home screen opened, hold queued recordings back.
    onLeftHome: () -> Unit = {},
) {
    val daemonConnection by connectionState.collectAsState()
    val desktopProjects by projects.collectAsState()
    val incomingCapture by incoming.collectAsState()
    // A capture present at launch means the user came from the bubble: no splash, no onboarding.
    val launchedFromCapture = remember { incoming.value != null }
    // Scope and snackbar outlive the screen switches below (login, initializing), so a save in flight survives them.
    val scope = rememberCoroutineScope()
    val snackbarHost = remember { SnackbarHostState() }
    RecorderTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
          Box(Modifier.fillMaxSize()) {
            var showSplash by remember { mutableStateOf(!launchedFromCapture) }
            val onboardingPrefs = rememberOnboardingCompleted()

            if (showSplash) {
                SplashScreen(onFinished = { showSplash = false })
                return@Box
            }

            if (!launchedFromCapture && !onboardingPrefs.isCompleted) {
                OnboardingFlow(
                    connectionState = daemonConnection,
                    onConnect = onConnect,
                    onDisconnect = onDisconnect,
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

            // Sign-in is optional: the recorder joins the relay by room code without a token.
            // Only Initializing blocks; the login screen opens on demand via `showLogin`.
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

            LaunchedEffect(Unit) {
                updateInfo = UpdateChecker.checkForUpdate("1.0.0")
            }

            val audioRecorder = rememberAudioRecorder()
            var audioPath by remember { mutableStateOf<String?>(null) }

            LaunchedEffect(incomingCapture) {
                when (val c = incomingCapture) {
                    is IncomingCapture.Screenshot -> {
                        // A new capture replaces the editor: drop the old voice note.
                        audioRecorder.cancel()
                        audioPath = null
                        val bitmap = runCatching { c.bytes.decodeToImageBitmap() }.getOrNull()
                        // An undecodable capture is dropped; the user stays on Home.
                        if (bitmap != null) currentScreen = Screen.Editor(bitmap, c.bytes, c.capturedApp)
                        onIncomingConsumed()
                    }
                    is IncomingCapture.Video -> {
                        audioRecorder.cancel()
                        audioPath = null
                        currentScreen = Screen.Video(c.path, c.capturedApp)
                        onIncomingConsumed()
                    }
                    null -> Unit
                }
            }

            LaunchedEffect(currentScreen) {
                // Read the live value: a capture may have replaced Home before this effect ran.
                if (currentScreen is Screen.Home) onReadyForNextCapture() else onLeftHome()
            }

            fun closeEditor() {
                audioRecorder.cancel()
                audioPath = null
                currentScreen = Screen.Home
            }

            BackHandler(enabled = currentScreen !is Screen.Home) {
                if (currentScreen is Screen.Editor) closeEditor() else currentScreen = Screen.Home
            }

            fun submit(report: BugReport) {
                scope.launch {
                    val outcome = reportSaver.save(report)
                    if (outcome != ReportOutcome.Failed) {
                        onboardingPrefs.markFirstScreenshot()
                    }
                    snackbarHost.showSnackbar(
                        getString(
                            when (outcome) {
                                ReportOutcome.Sending -> Res.string.report_saved_sending
                                ReportOutcome.SavedOffline -> Res.string.report_saved_offline
                                ReportOutcome.Failed -> Res.string.report_save_failed
                            },
                        ),
                    )
                }
            }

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
                            currentScreen = Screen.Editor(bitmap, bytes)
                        },
                        onOpenIssues = issuesScreen?.let { { currentScreen = Screen.Issues } },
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
                        onMessage = { scope.launch { snackbarHost.showSnackbar(it) } },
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
                        colors = AnnotationColorScheme.dark(),
                        bottomBar = { annotations ->
                            Column {
                                ReportTypeSelector(Modifier.padding(horizontal = 12.dp))
                                ProjectSelector(
                                    projects = desktopProjects,
                                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp),
                                )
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
                                    RecorderButton(text = stringResource(Res.string.annotation_done), onClick = {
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

                                        submit(
                                            BugReport(
                                                screenshots = listOf(screen.imageBytes),
                                                description = description,
                                                audioPath = finalAudioPath,
                                                annotations = annotationData,
                                                imageWidth = screen.imageBitmap.width,
                                                imageHeight = screen.imageBitmap.height,
                                                capturedApp = screen.capturedApp,
                                            ),
                                        )
                                        audioPath = null
                                        currentScreen = Screen.Home
                                    })
                                }
                            }
                        },
                        onDismiss = ::closeEditor,
                    )
                }
                is Screen.Video -> {
                    VideoReportScreen(
                        videoPath = screen.path,
                        projects = desktopProjects,
                        onSend = { description ->
                            submit(
                                BugReport(
                                    screenshots = emptyList(),
                                    description = description.ifBlank { null },
                                    videoPath = screen.path,
                                    capturedApp = screen.capturedApp,
                                ),
                            )
                            currentScreen = Screen.Home
                        },
                        onShare = { onShareVideo(it) },
                        onDismiss = { currentScreen = Screen.Home },
                    )
                }
                is Screen.Issues -> issuesScreen?.invoke { currentScreen = Screen.Home }
            }
            }
          }
            SnackbarHost(snackbarHost, modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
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
