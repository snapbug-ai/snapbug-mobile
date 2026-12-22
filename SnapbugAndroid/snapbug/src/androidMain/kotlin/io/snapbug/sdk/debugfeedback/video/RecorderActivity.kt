package io.snapbug.sdk.debugfeedback.video

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.toArgb
import io.snapbug.annotation.ReportSheet
import io.snapbug.annotation.ReportSheetMic
import io.snapbug.sdk.debugfeedback.overlay.FloatingBubbleService
import io.snapbug.sdk.debugfeedback.reports.reportProjectChoice
import io.snapbug.sdk.debugfeedback.reports.resetReportChoices
import io.snapbug.sdk.debugfeedback.reports.reportRunChoice
import io.snapbug.sdk.debugfeedback.reports.reportTypeChoice
import io.snapbug.sdk.debugfeedback.flow.VerifyAvailability
import io.snapbug.sdk.debugfeedback.runoptions.RunOptionsPresenter
import io.snapbug.sdk.debugfeedback.runoptions.rememberRunOptions
import io.snapbug.sdk.debugfeedback.sheet.rememberSdkSheetExtras
import io.snapbug.sdk.debugfeedback.sheet.rememberSdkSheetTheme
import io.snapbug.sdk.debugfeedback.sheet.sdkSheetStrings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.snapbug.reportpackage.ReportSource
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk
import io.snapbug.sdk.debugfeedback.consent.ReportFileCollector
import io.snapbug.sdk.debugfeedback.consent.reportFileProducers
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.internal.rememberFieldDictation
import io.snapbug.sdk.debugfeedback.internal.generateTaskId
import io.snapbug.sdk.debugfeedback.internal.logError
import io.snapbug.sdk.debugfeedback.overlay.SnapbugOwnUi
import io.snapbug.sdk.debugfeedback.reports.AndroidReportSubmission
import io.snapbug.sdk.debugfeedback.reports.ReportDraftFactory
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkTheme
import io.snapbug.tokens.SnapbugColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import java.io.File

/**
 * Video recording activity with the report sheet.
 *
 * Flow:
 * 1. Request permissions → Start recording → finish() (user returns to app)
 * 2. Bubble tap / notification Stop → relaunch → the report sheet over the app: the
 *    video's first frame, the description, Send — the same shared sheet as a screenshot report
 * 3. Send → the report goes with the whole video; the desktop cuts it into frames by the voice
 *    track and transcribes it, so the phone does no frame work.
 *
 * The window is transparent (the sheet slides up over the app); every other state draws its
 * own opaque background ([Opaque]).
 */
internal class RecorderActivity : ComponentActivity(), SnapbugOwnUi {

    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var finishedAfterStart = false

    private var state by mutableStateOf<VideoState>(VideoState.Requesting)
    private var description by mutableStateOf("")
    private var videoFile: File? = null
    private var sending by mutableStateOf(false)

    /** Own [RecordingSession] listener: only this one is removed in [onDestroy]. */
    private val sessionListener: (RecordingSession.Event) -> Unit = { event ->
        when (event) {
            RecordingSession.Event.Stopped -> {
                // Stop may arrive again (a second tap on "Stop" in the notification); it doesn't
                // reset the sheet of an already shown video.
                if (state == VideoState.Recording) {
                    description = ""
                    resetReportChoices()
                    state = VideoState.Sheet
                }
            }
            RecordingSession.Event.MaxDurationReached -> { stopRecording() }
            is RecordingSession.Event.Error -> {
                Toast.makeText(this, Strings.recordingFailed(event.message), Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    private sealed interface VideoState {
        data object Requesting : VideoState
        data object Recording : VideoState
        /** Report sheet on top of the app: a video frame, the description, "Send". */
        data object Sheet : VideoState
    }

    private val recordAudioLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) launchProjectionRequest()
        else {
            Toast.makeText(this, Strings.micPermissionRequired, Toast.LENGTH_SHORT).show()
            FloatingBubbleService.recordingCancelled(this)
            finish()
        }
    }

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val data = result.data
        if (result.resultCode != RESULT_OK || data == null) {
            Toast.makeText(this, Strings.screenRecordingDenied, Toast.LENGTH_SHORT).show()
            FloatingBubbleService.recordingCancelled(this)
            finish(); return@registerForActivityResult
        }
        val outputFile = File(cacheDir, "snapbug_video_${System.currentTimeMillis()}.mp4")
        if (outputFile.exists()) outputFile.delete()
        videoFile = outputFile

        ContextCompat.startForegroundService(this,
            RecordingForegroundService.startIntent(this, result.resultCode, data, outputFile.absolutePath))

        state = VideoState.Recording
        finishedAfterStart = true
        finish()
    }

    /**
     * Stop usually opens a fresh screen ([STOP_FLAGS] clear the task); it reaches here only
     * if this screen itself is waiting for a stop. If it already shows the sheet of a previous
     * video while a new recording is running, the old video is dropped and the screen moves to the new
     * one instead of showing the old one.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!intent.getBooleanExtra(EXTRA_STOP_REQUESTED, false)) return
        if (state == VideoState.Recording) {
            stopRecording()
            return
        }
        val inFlight = RecordingSession.outputFile
        if (RecordingSession.currentRecorder() == null || inFlight == null || !inFlight.exists() || sending) return
        description = ""
        videoFile = inFlight
        RecordingSession.setListener(sessionListener)
        state = VideoState.Recording
        stopRecording()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Same as the screenshot sheet (AnnotationActivity): without edge-to-edge before Android 15, Compose
        // doesn't see keyboard insets (ime = 0), and the compact sheet with the keyboard open
        // computed its ceiling from the full height. Light icons: the SDK UI is always dark.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )

        RecordingSession.setListener(sessionListener)

        setContent {
            SnapbugSdkTheme {
                when (val s = state) {
                    VideoState.Requesting -> Opaque { RequestingScreen() }
                    VideoState.Recording -> Opaque { RecordingScreen { stopRecording() } }
                    VideoState.Sheet -> {
                        val file = videoFile
                        if (file != null && file.exists()) {
                            VideoSheet(file)
                        } else {
                            Toast.makeText(this, Strings.recordingFileNotFound, Toast.LENGTH_SHORT).show()
                            finish()
                        }
                    }
                }
            }
        }

        val stopRequested = intent.getBooleanExtra(EXTRA_STOP_REQUESTED, false)
        if (stopRequested) {
            val inFlight = RecordingSession.outputFile
            if (inFlight != null && inFlight.exists()) {
                videoFile = inFlight
                state = VideoState.Recording
                stopRecording()
            } else {
                Toast.makeText(this, Strings.noActiveRecording, Toast.LENGTH_SHORT).show()
                finish()
            }
        } else {
            requestPermissionsAndStart()
        }
    }

    /** Report sheet with the first video frame: the description and Send ([sendVideo]). */
    @Composable
    private fun VideoSheet(file: File) {
        val frame by produceState<Bitmap?>(initialValue = null, file) {
            value = withContext(Dispatchers.IO) { firstFrame(file) }
        }
        val (runPresenter, runModel) = rememberRunOptions()
        // Description mic: only the text is kept, the video carries its own sound.
        val dictation = rememberFieldDictation(description, { description = it }, separator = "\n")
        val preview = frame ?: return
        val mic = dictation.state.let { note ->
            if (!dictation.visible) {
                null
            } else {
                ReportSheetMic(
                    recording = note.recording,
                    attachedLabel = if (note.transcribing && !note.recording) Strings.sheetTranscribing else null,
                    startDescription = Strings.a11yRecordVoice,
                    stopDescription = Strings.a11yStopVoice,
                    onClick = dictation::toggle,
                    recordingLabel = Strings.voiceRecording,
                    elapsedSeconds = note.seconds,
                    levels = note.levels,
                )
            }
        }
        ReportSheet(
            preview = preview,
            markCount = 0,
            description = description,
            onDescriptionChange = { if (!dictation.locked) description = it },
            sending = sending,
            strings = sdkSheetStrings(video = true),
            onMarkUp = null,
            onSend = {
                // Text dictated live so far goes out as shown.
                dictation.stopKeepingShownText()
                sendVideo(runPresenter.availability)
            },
            onDismiss = ::finish,
            extras = rememberSdkSheetExtras(mic = mic, videoAttached = Strings.sheetVideoAttached, runOptions = runModel),
            previewIsVideo = true,
            theme = rememberSdkSheetTheme(),
        )
    }

    /** First frame for the sheet thumbnail; if that fails, a graphite 9:16 placeholder. */
    private fun firstFrame(file: File): Bitmap {
        val retriever = MediaMetadataRetriever()
        val frame = try {
            retriever.setDataSource(file.absolutePath)
            retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (e: Exception) {
            logError(TAG, "first frame of ${file.name} failed", e)
            null
        } finally {
            runCatching { retriever.release() }
        }
        if (frame != null) {
            val scale = SHEET_FRAME_WIDTH_PX.toFloat() / frame.width
            if (scale >= 1f) return frame
            val scaled = Bitmap.createScaledBitmap(frame, SHEET_FRAME_WIDTH_PX, (frame.height * scale).toInt().coerceAtLeast(1), true)
            if (scaled !== frame) frame.recycle()
            return scaled
        }
        return Bitmap.createBitmap(9, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(SnapbugColors.surfaceContainer.toArgb()) }
    }

    /** Sends the whole video with the sheet's description; a double tap sends once. */
    private fun sendVideo(verifyAvailability: VerifyAvailability?) {
        if (sending) return
        val video = videoFile
        if (video == null || !video.exists()) {
            Toast.makeText(this, Strings.videoFileNotFound, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        sending = true
        val config = SnapbugDebugFeedbackSdk.currentConfig()
        val text = description
        // Read at the tap: a new capture resets these holders, and the IO block may run after that.
        val type = reportTypeChoice.take()
        val run = reportRunChoice.take()
        val projectId = reportProjectChoice.take()?.id
        val verifyOff = RunOptionsPresenter.verifyOff(run, type, verifyAvailability)
        activityScope.launch(Dispatchers.IO) {
            val result = AndroidReportSubmission.buildAndSubmit { temporary ->
                temporary.add(video)
                val reportId = AndroidReportSubmission.reportIdFor(generateTaskId())
                val consentCategories = AndroidReportSubmission.storedConsentCategories()
                val extraFiles = ReportFileCollector.collect(
                    taskId = reportId,
                    consentCategories = consentCategories,
                    producers = reportFileProducers(),
                )
                extraFiles.forEach { temporary.add(Path(it.localPath)) }
                ReportDraftFactory.draft(
                    reportId = reportId,
                    source = ReportSource.ANDROID_SDK,
                    config = config,
                    description = text,
                    consentCategories = consentCategories,
                    video = Path(video.absolutePath),
                    extraFiles = extraFiles,
                    temporaryFiles = temporary.toList(),
                    reportType = { type },
                    projectId = { projectId },
                    runOptions = { run },
                )
            }
            AndroidReportSubmission.showResult(
                this@RecorderActivity, result, run, verifyOff,
            )
            withContext(Dispatchers.Main) {
                sending = false
                finish()
            }
        }
    }

    private fun requestPermissionsAndStart() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        launchProjectionRequest()
    }

    private fun launchProjectionRequest() {
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(mgr.createScreenCaptureIntent())
    }

    private fun stopRecording() {
        startService(RecordingForegroundService.stopIntent(this))
    }

    override fun onDestroy() {
        RecordingSession.clearListener(sessionListener)
        // The screen was closed while waiting for a stop (or showing "Recording"): the recording must
        // not be left without an owner. This doesn't apply to the finished video's sheet: closing it
        // sends no new stop (otherwise the fresh screen of the next video would get an extra one).
        if (!finishedAfterStart && state == VideoState.Recording && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching { startService(RecordingForegroundService.stopIntent(this)) }
        }
        val startScreen = !intent.getBooleanExtra(EXTRA_STOP_REQUESTED, false)
        if (isFinishing && startScreen && !finishedAfterStart && state == VideoState.Requesting) {
            FloatingBubbleService.recordingCancelled(this)
        }
        activityScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_STOP_REQUESTED = "io.snapbug.sdk.debugfeedback.video.EXTRA_STOP_REQUESTED"

        /**
         * Stop flags (bubble, notification): the screen is in its own task and always fresh. The sheet
         * of a previous video could stay alive in a hidden task (the person left "Recents" for the
         * home screen); `SINGLE_TOP` would wake it and show the old video.
         */
        const val STOP_FLAGS = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK

        /** Frame width for the sheet thumbnail: ~92 dp up to xxxhdpi. */
        private const val SHEET_FRAME_WIDTH_PX = 400

        private const val TAG = "RecorderActivity"

        /**
         * Recording "Stop": a fresh screen that stops the recording and shows the video sheet. The
         * "Stop" buttons in notifications open it via their own `PendingIntent.getActivity`: the system
         * allows starting a screen on a user tap even without "draw over apps" and with the app in the background
         * (from a service it doesn't: Android 10+ blocks starting screens from the background).
         */
        fun stopIntent(context: Context): Intent = Intent(context, RecorderActivity::class.java).apply {
            addFlags(STOP_FLAGS)
            putExtra(EXTRA_STOP_REQUESTED, true)
        }

        fun launch(context: Context) {
            val intent = Intent(context, RecorderActivity::class.java).apply {
                if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }
}

/** The activity window is transparent (for the sheet); other screens draw their own background. */
@Composable
private fun Opaque(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SnapbugColors.surface),
    ) { content() }
}

@Composable
private fun RequestingScreen() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(Strings.requestingPermissions)
    }
}

@Composable
private fun RecordingScreen(onStop: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(Strings.recording, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(16.dp))
            Button(onClick = onStop) { Text(Strings.stop) }
        }
    }
}
