package io.snapbug.sdk.debugfeedback.internal

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.snapbug.annotation.report.ReportDataCategory
import io.snapbug.sdk.R
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk
import io.snapbug.sdk.debugfeedback.annotation.AnnotationScreen
import io.snapbug.sdk.debugfeedback.askai.bakeAnnotatedScreenshotForAsk
import io.snapbug.sdk.debugfeedback.consent.ConsentSelectionMapper
import io.snapbug.sdk.debugfeedback.consent.ReportPolicyResolver
import io.snapbug.sdk.debugfeedback.consent.createConsentStore
import io.snapbug.sdk.debugfeedback.internal.askai.AskAiActivity
import io.snapbug.sdk.debugfeedback.overlay.OverlayPermissionHelper
import io.snapbug.sdk.debugfeedback.reports.AndroidReportSubmission
import io.snapbug.sdk.debugfeedback.reports.reportProjectChoice
import io.snapbug.sdk.debugfeedback.reports.resetReportChoices
import io.snapbug.sdk.debugfeedback.reports.reportRunChoice
import io.snapbug.sdk.debugfeedback.reports.reportTypeChoice
import io.snapbug.sdk.debugfeedback.runoptions.RunOptionsPresenter
import io.snapbug.sdk.debugfeedback.runoptions.rememberRunOptions
import io.snapbug.sdk.plugins.debugfeedback.LiveDictationSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * State prepared on FAB click, before showing the dialog. The screenshot
 * has already been captured; [screenshot] may be null if capture failed.
 */
internal data class PreparedFeedback(
    val taskId: String,
    val screenshot: File?,
)

@Composable
internal fun DebugFeedbackOverlayImpl() {
    val config = SnapbugDebugFeedbackSdk.currentConfig()
    if (!config.enabled) return

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showAnnotation by remember { mutableStateOf(false) }
    var description by remember { mutableStateOf("") }
    var prepared by remember { mutableStateOf<PreparedFeedback?>(null) }

    val consentStore = remember { createConsentStore() }
    val categoryChecks = remember { mutableStateMapOf<ReportDataCategory, Boolean>() }
    // What the user was actually shown. Compared against on send so an untouched dialog does
    // not silently freeze the category set as a local override — see saveOverrideIfChanged.
    val seedChecks = remember { mutableStateMapOf<ReportDataCategory, Boolean>() }

    val audioRecorder = remember { LiveNoteRecorder() }
    // Live dictation of the note (connected only): the field is read-only while it is set.
    var live by remember { mutableStateOf<LiveDictationSession?>(null) }
    var liveText by remember { mutableStateOf("") }
    // Bumped when the draft is sent or dropped, so a late transcript never lands in the next report.
    var noteGeneration by remember { mutableIntStateOf(0) }
    LaunchedEffect(live) {
        liveText = ""
        live?.text?.collect { liveText = it }
    }
    val shownDescription = if (live != null && liveText.isNotBlank()) appendTranscript(description, liveText) else description
    var audioFile by remember { mutableStateOf<File?>(null) }
    var isRecording by remember { mutableStateOf(false) }
    var isTranscribing by remember { mutableStateOf(false) }
    var micGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        micGranted = granted
        if (!granted) {
            Toast.makeText(context, Strings.micPermissionDenied, Toast.LENGTH_SHORT).show()
        }
    }

    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    fun dismiss() {
        showAnnotation = false
        description = ""
        prepared?.screenshot?.takeIf { it.exists() }?.delete()
        prepared = null
        if (isRecording) {
            audioRecorder.cancel()
            isRecording = false
        }
        live?.discard()
        live = null
        noteGeneration++
        audioFile?.takeIf { it.exists() }?.delete()
        audioFile = null
    }

    DisposableEffect(Unit) {
        onDispose {
            if (isRecording) audioRecorder.cancel()
            live?.discard()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (!showAnnotation) {
            // Runs on the user's own reports that are waiting for a decision: red badge at the bottom left of the button.
            val waiting by io.snapbug.sdk.debugfeedback.flow.FlowDecisions.pending.collectAsState()
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .size(56.dp)
                    .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            offsetX += dragAmount.x
                            offsetY += dragAmount.y
                        }
                    },
            ) {
                FloatingActionButton(
                    onClick = {
                        val activity = SnapbugDebugFeedbackSdk.currentActivity()
                        if (activity == null) {
                            Toast.makeText(
                                context,
                                Strings.noActivityBound,
                                Toast.LENGTH_SHORT,
                            ).show()
                            return@FloatingActionButton
                        }
                        if (!OverlayPermissionHelper.canDrawOverlays(activity)) {
                            SnapbugDebugFeedbackSdk.startOverlay(activity)
                            return@FloatingActionButton
                        }
                        val taskId = generateTaskId()
                        scope.launch(Dispatchers.IO) {
                            val file = ScreenshotCapture.capture(activity, taskId)
                            val seed = ReportPolicyResolver.resolveSeed(consentStore)
                            withContext(Dispatchers.Main) {
                                prepared = PreparedFeedback(taskId = taskId, screenshot = file)
                                categoryChecks.clear()
                                categoryChecks.putAll(ConsentSelectionMapper.toChecks(seed))
                                seedChecks.clear()
                                seedChecks.putAll(categoryChecks)
                                resetReportChoices()
                                showAnnotation = true
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    // Vector bug (same glyph as the bubble), not the 🐞 emoji: tinted by the FAB's
                    // content colour instead of the host's emoji font.
                    Icon(
                        painter = painterResource(R.drawable.snapbug_ic_bug),
                        contentDescription = Strings.menuScreenshot,
                        modifier = Modifier.size(24.dp),
                    )
                }
                io.snapbug.sdk.debugfeedback.theme.SnapbugCountBadge(
                    count = waiting.size,
                    modifier = Modifier.align(Alignment.BottomStart),
                )
            }
        }

        val snapshot = prepared
        if (showAnnotation && snapshot != null) {
            val bitmap = remember(snapshot.screenshot) {
                snapshot.screenshot?.let { file ->
                    if (file.exists()) BitmapFactory.decodeFile(file.absolutePath) else null
                }
            }

            if (bitmap != null) {
                // Inside the open screen: a fresh presenter per report, built after resetReportChoices().
                val (runPresenter, runModel) = rememberRunOptions()
                val audioLabel = when {
                    isRecording -> Strings.recordingShort
                    audioFile != null -> Strings.audioSize(audioFile!!.length() / 1024)
                    else -> Strings.noAudio
                }

                AnnotationScreen(
                    screenshotBitmap = bitmap,
                    description = shownDescription,
                    onDescriptionChange = { if (live == null) description = it },
                    isRecording = isRecording,
                    audioLabel = audioLabel,
                    isTranscribing = isTranscribing,
                    onToggleRecord = {
                        if (isRecording) {
                            val file = audioRecorder.stop()
                            audioFile = file
                            isRecording = false
                            // Recognition happens on the inspector.
                            // The recording stays attached to the report; we also drop the
                            // transcribed text into the description field.
                            val session = live
                            if (file == null) {
                                session?.discard()
                                live = null
                            }
                            if (file != null) {
                                isTranscribing = true
                                val generation = noteGeneration
                                scope.launch {
                                    // The inspector sends the refusal reason (e.g. the model is still downloading, N%):
                                    // show it instead of a generic "failed" toast so the user knows what to do next.
                                    var failure: String? = null
                                    val text = try {
                                        // Live final if it came; otherwise the field unlocks and the whole file goes as before.
                                        VoiceTranscriber.finish(session, file.absolutePath, onFallback = {
                                            scope.launch { if (generation == noteGeneration) live = null }
                                        })
                                    } catch (t: Throwable) {
                                        failure = t.message?.takeIf { it.isNotBlank() }
                                        null
                                    } finally {
                                        isTranscribing = false
                                    }
                                    if (generation != noteGeneration) return@launch
                                    live = null
                                    if (!text.isNullOrBlank()) {
                                        description = appendTranscript(description, text)
                                    } else {
                                        Toast.makeText(
                                            context,
                                            failure ?: Strings.transcriptionFailed,
                                            if (failure != null) Toast.LENGTH_LONG else Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                }
                            }
                        } else {
                            if (!micGranted) {
                                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                return@AnnotationScreen
                            }
                            val session = VoiceTranscriber.startLive()
                            val file = audioRecorder.start(context, snapshot.taskId, session?.let { it::feed })
                            if (file != null) {
                                isRecording = true
                                audioFile = null
                                live = session
                            } else {
                                session?.discard()
                                Toast.makeText(
                                    context,
                                    Strings.recordingStartFailed,
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                    },
                    onRecordVideo = {
                        dismiss()
                        io.snapbug.sdk.debugfeedback.video.RecorderActivity.launch(context)
                    },
                    categoryChecks = categoryChecks,
                    onCategoryToggle = { category, checked -> categoryChecks[category] = checked },
                    onSend = { annotations ->
                        // Full description: user text, then «#N: comment» per numbered mark.
                        // Text dictated live so far is sent even if its final is not in yet.
                        val text = io.snapbug.sdk.debugfeedback.annotation.reportDescriptionWithMarkComments(shownDescription, annotations)
                        val captured = snapshot
                        val checksSnapshot = categoryChecks.toMap()
                        val type = reportTypeChoice.take()
                        val run = reportRunChoice.take()
                        val projectId = reportProjectChoice.take()?.id
                        val verifyAvailability = runPresenter.availability
                        val finalAudio = if (isRecording) {
                            val f = audioRecorder.stop()
                            isRecording = false
                            f
                        } else audioFile
                        live?.discard()
                        live = null
                        noteGeneration++
                        showAnnotation = false
                        description = ""
                        prepared = null
                        audioFile = null
                        scope.launch(Dispatchers.IO) {
                            // Consent is fixed before the build. ReportBuilder strips screenshots, the rendered copy and
                            // annotations based on it, so we do not duplicate that here.
                            val consent = ConsentSelectionMapper.fromChecks(checksSnapshot)
                            ReportPolicyResolver.saveOverrideIfChanged(
                                store = consentStore,
                                seedChecks = seedChecks.toMap(),
                                currentChecks = checksSnapshot,
                            )
                            val result = AndroidReportSubmission.buildAndSubmit { temporary ->
                                AndroidReportSubmission.screenshotDraft(
                                    context = context,
                                    temporary = temporary,
                                    taskId = captured.taskId,
                                    config = config,
                                    description = text,
                                    consentCategories = consent.consentCategories,
                                    screenshot = captured.screenshot,
                                    bitmap = bitmap,
                                    annotations = annotations,
                                    audio = finalAudio,
                                    reportType = type,
                                    projectId = projectId,
                                    runOptions = run,
                                )
                            }
                            AndroidReportSubmission.showResult(
                                context, result, run, RunOptionsPresenter.verifyOff(run, type, verifyAvailability),
                            )
                        }
                    },
                    onAskAi = { annotations ->
                        val screenshotFile = snapshot.screenshot
                        if (screenshotFile != null) {
                            scope.launch(Dispatchers.IO) {
                                val originalBytes = screenshotFile.readBytes()
                                val path = bakeAnnotatedScreenshotForAsk(
                                    originalBytes = originalBytes,
                                    annotations = annotations,
                                    srcWidth = bitmap.width,
                                    srcHeight = bitmap.height,
                                    cacheDir = context.cacheDir,
                                )
                                withContext(Dispatchers.Main) {
                                    AskAiActivity.launch(context, path)
                                }
                            }
                        }
                    },
                    onDismiss = { dismiss() },
                    runOptions = runModel,
                    onReportTypeChanged = runPresenter::onTypeChanged,
                )
            } else {
                dismiss()
                Toast.makeText(context, Strings.screenshotFailed, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
