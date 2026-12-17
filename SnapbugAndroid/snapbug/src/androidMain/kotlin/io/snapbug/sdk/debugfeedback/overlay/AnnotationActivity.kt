package io.snapbug.sdk.debugfeedback.overlay

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import android.graphics.Bitmap
import io.snapbug.annotation.ReportSheet
import io.snapbug.annotation.ReportSheetMic
import io.snapbug.annotation.ReportSheetRecordVideo
import io.snapbug.annotation.drawAnnotations
import io.snapbug.sdk.debugfeedback.reports.reportProjectChoice
import io.snapbug.sdk.debugfeedback.reports.resetReportChoices
import io.snapbug.sdk.debugfeedback.reports.reportTypeChoice
import io.snapbug.sdk.debugfeedback.sheet.rememberSdkSheetExtras
import io.snapbug.sdk.debugfeedback.sheet.sdkSheetStrings
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk
import io.snapbug.annotation.Annotation
import io.snapbug.annotation.ClipEnd
import io.snapbug.annotation.PackedVoiceClips
import io.snapbug.annotation.VoiceCheckpoint
import io.snapbug.annotation.VoiceClaim
import io.snapbug.annotation.VoiceClipSession
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.annotation.report.ReportDataCategory
import io.snapbug.sdk.debugfeedback.annotation.AnnotationScreen
import io.snapbug.sdk.debugfeedback.annotation.EditorOverSheet
import io.snapbug.sdk.debugfeedback.annotation.reportDescriptionWithMarkComments
import io.snapbug.sdk.debugfeedback.sheet.rememberSdkSheetTheme
import io.snapbug.annotation.editorColors
import io.snapbug.annotation.VOICE_METER_POLL_MS
import io.snapbug.annotation.VoiceLevelHistory
import io.snapbug.sdk.debugfeedback.askai.bakeAnnotatedScreenshotForAsk
import io.snapbug.sdk.debugfeedback.consent.ConsentSelectionMapper
import io.snapbug.sdk.debugfeedback.consent.ReportPolicyResolver
import io.snapbug.sdk.debugfeedback.consent.createConsentStore
import io.snapbug.sdk.debugfeedback.internal.ANNOTATION_VOICE_MAX_SECONDS
import io.snapbug.sdk.debugfeedback.internal.ANNOTATION_VOICE_MIN_MARKLESS_CLIP_MS
import io.snapbug.sdk.debugfeedback.internal.AudioRecorderHelper
import io.snapbug.sdk.debugfeedback.internal.formatRecordingTime
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.internal.askai.AskAiActivity
import io.snapbug.sdk.debugfeedback.reports.AndroidReportSubmission
import io.snapbug.sdk.debugfeedback.reports.reportSendScope
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConnectionState
import io.snapbug.sdk.debugfeedback.internal.VoiceTranscriber
import io.snapbug.sdk.debugfeedback.internal.appendTranscript
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The report sheet over a captured screenshot: a transparent window with the shared
 * [ReportSheet] (the same sheet `snapbug-lite` shows). A tap on the thumbnail opens the full
 * annotation editor ([AnnotationScreen]) over it. Marks and voice clips live here rather than in
 * the editor, because the editor is composed only while open.
 */
internal class AnnotationActivity : ComponentActivity(), SnapbugOwnUi {

    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val audioRecorder = AudioRecorderHelper()
    private var isRecording by mutableStateOf(false)
    private var description by mutableStateOf("")
    private var micGranted by mutableStateOf(false)
    private val categoryChecks = mutableStateMapOf<ReportDataCategory, Boolean>()
    private var recordingSeconds by mutableStateOf(0)
    private var totalSeconds by mutableStateOf(0)
    private val clipLevelHistory = VoiceLevelHistory()
    private var recordingLevels by mutableStateOf(clipLevelHistory.levels())
    private var ticker: Job? = null
    private var taskId = ""
    private val voiceSession = VoiceClipSession(
        // Monotonic clock: a system time change must not break the clip length and the limit.
        now = { SystemClock.elapsedRealtime() },
        maxTotalMs = ANNOTATION_VOICE_MAX_SECONDS * 1000L,
        minMarklessClipMs = ANNOTATION_VOICE_MIN_MARKLESS_CLIP_MS,
        maxClips = PackagePaths.MAX_VOICE_CLIPS,
    )
    private var currentClip by mutableStateOf<Int?>(null)
    private var nextPulse by mutableStateOf(0)
    private val clipFiles = mutableMapOf<Int, File>()
    /** Live list of marks: a limit-triggered "Stop" decides the clip's fate by it. */
    private var liveAnnotations: List<Annotation> = emptyList()
    private var voiceSent = false
    private enum class MicRequest { CLIP, NOTE }
    private var pendingMic: MicRequest? = null

    private var editing by mutableStateOf(false)
    private val marks = mutableStateListOf<Annotation>()
    private var beforeEdit: List<Annotation> = emptyList()
    private var voiceBeforeEdit: VoiceCheckpoint? = null
    private var sending by mutableStateOf(false)

    private val noteRecorder = AudioRecorderHelper()
    private var noteRecording by mutableStateOf(false)
    private var noteSeconds by mutableStateOf(0)
    private var noteTicker: Job? = null
    private val noteLevelHistory = VoiceLevelHistory()
    private var noteLevels by mutableStateOf(noteLevelHistory.levels())
    private var noteDurationSeconds by mutableStateOf(0)
    private var noteFile: File? = null
    private var noteTranscribing by mutableStateOf(false)
    /** Bumped on every new/dropped recording so late text of an old recording is not inserted. */
    private var noteGeneration = 0

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        micGranted = granted
        val request = pendingMic
        pendingMic = null
        when {
            !granted -> Toast.makeText(this, Strings.micPermissionDenied, Toast.LENGTH_SHORT).show()
            request == MicRequest.CLIP -> startClip()
            request == MicRequest.NOTE -> startNote()
        }
    }

    /**
     * Starts a new editor clip; each clip is its own file. The editor does not start recording
     * on open: the sheet has its own mic, and one silently switched on would be a surprise.
     */
    private fun startClip() {
        if (isRecording || !voiceSession.canStart()) return
        if (!micGranted) {
            pendingMic = MicRequest.CLIP
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        val clip = voiceSession.nextClip
        val file = audioRecorder.start(this, "${taskId}_voice_$clip") ?: run {
            Toast.makeText(this, Strings.recordingStartFailed, Toast.LENGTH_SHORT).show()
            return
        }
        clipFiles[clip] = file
        voiceSession.start()
        currentClip = clip
        isRecording = true
        recordingSeconds = 0
        clipLevelHistory.clear()
        recordingLevels = clipLevelHistory.levels()
        ticker = activityScope.launch {
            while (isActive && isRecording) {
                recordingSeconds = (voiceSession.clipElapsedMs() / 1000).toInt()
                clipLevelHistory.push(audioRecorder.level())
                recordingLevels = clipLevelHistory.levels()
                // The core does not stop by itself: the 5-minute limit on the clip total is enforced here.
                if (voiceSession.limitReached()) {
                    endClip()
                    break
                }
                delay(VOICE_METER_POLL_MS)
            }
        }
    }

    /** Closes the clip; a short clip without a mark is dropped along with its file. */
    private fun endClip(annotations: List<Annotation> = liveAnnotations) {
        if (!isRecording) return
        ticker?.cancel()
        ticker = null
        isRecording = false
        currentClip = null
        audioRecorder.stop()
        resetClipMeter()
        when (val end = voiceSession.stop(annotations)) {
            is ClipEnd.Discarded -> clipFiles.remove(end.clip)?.delete()
            is ClipEnd.Kept, null -> Unit
        }
        totalSeconds = (voiceSession.totalMs() / 1000).toInt()
    }

    private fun resetClipMeter() {
        recordingSeconds = 0
        clipLevelHistory.clear()
        recordingLevels = clipLevelHistory.levels()
    }

    private fun nextClip() {
        endClip()
        startClip()
    }

    private fun finishVoice(annotations: List<Annotation>): PackedVoiceClips {
        endClip(annotations)
        // pack walks all issued indices: dropped clips have no file and fall out.
        val packed = voiceSession.pack(
            hasFile = { clip -> clipFiles[clip]?.let { it.exists() && it.length() > 0 } == true },
            annotations = annotations,
        )
        val used = packed.clips.toSet()
        clipFiles.filterKeys { it !in used }.values.forEach { it.delete() }
        return packed
    }

    /** Sheet mic: the recording goes into the report as audio. A new recording replaces the previous one. */
    private fun startNote() {
        if (noteRecording || sending) return
        if (!micGranted) {
            pendingMic = MicRequest.NOTE
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        noteFile?.delete()
        noteFile = null
        noteGeneration++
        noteTranscribing = false
        if (noteRecorder.start(this, "${taskId}_note") == null) {
            Toast.makeText(this, Strings.recordingStartFailed, Toast.LENGTH_SHORT).show()
            return
        }
        noteRecording = true
        noteSeconds = 0
        noteDurationSeconds = 0
        noteLevelHistory.clear()
        noteLevels = noteLevelHistory.levels()
        val startedAt = SystemClock.elapsedRealtime()
        noteTicker = activityScope.launch {
            while (isActive && noteRecording) {
                noteSeconds = ((SystemClock.elapsedRealtime() - startedAt) / 1000).toInt()
                noteLevelHistory.push(noteRecorder.level())
                noteLevels = noteLevelHistory.levels()
                // Cap: a forgotten recording must not record forever.
                if (SystemClock.elapsedRealtime() - startedAt >= NOTE_MAX_MS) {
                    endNote()
                    break
                }
                delay(VOICE_METER_POLL_MS)
            }
        }
    }

    private fun endNote() {
        if (!noteRecording) return
        noteTicker?.cancel()
        noteTicker = null
        noteRecording = false
        val file = noteRecorder.stop()
        noteFile = file?.takeIf { it.exists() && it.length() > 0 }
        if (noteFile == null) file?.delete()
        noteDurationSeconds = if (noteFile != null) noteSeconds else 0
        resetNoteMeter()
        noteFile?.let(::transcribeNote)
    }

    /**
     * Puts the recording's transcript into the description field. Transcription needs a
     * connection; the recording still goes into the report as audio either way.
     */
    private fun transcribeNote(file: File) {
        val connected = runCatching { Snapbug.instance?.connectionState?.value }.getOrNull() is SnapbugConnectionState.Connected
        if (!connected) return
        val generation = ++noteGeneration
        noteTranscribing = true
        activityScope.launch {
            val text = try {
                withContext(Dispatchers.IO) { VoiceTranscriber.transcribe(file.absolutePath) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            if (generation != noteGeneration) return@launch
            noteTranscribing = false
            if (!text.isNullOrBlank()) description = appendTranscript(description, text.trim())
        }
    }

    private fun resetNoteMeter() {
        noteSeconds = 0
        noteLevelHistory.clear()
        noteLevels = noteLevelHistory.levels()
    }

    private fun discardNote() {
        noteTicker?.cancel()
        noteTicker = null
        if (noteRecording) noteRecorder.cancel()
        noteRecording = false
        noteGeneration++
        noteTranscribing = false
        noteFile?.delete()
        noteFile = null
        noteDurationSeconds = 0
        resetNoteMeter()
    }

    private fun discardVoice() {
        ticker?.cancel()
        ticker = null
        if (isRecording) {
            audioRecorder.cancel()
            isRecording = false
            currentClip = null
            resetClipMeter()
        }
        clipFiles.values.forEach { it.delete() }
        clipFiles.clear()
        voiceSession.reset()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The SDK UI is always dark (graphite) regardless of host app theme or system
        // light/dark mode — pin light (not auto/dark-adaptive) system-bar icons so they
        // stay legible instead of flipping to dark icons on a light-mode phone.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )

        micGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED

        taskId = intent.getStringExtra(EXTRA_TASK_ID) ?: run { finish(); return }
        // A fresh sheet (not a recreation) starts without a type/project left by another screen.
        if (savedInstanceState == null) resetReportChoices()
        val screenshotPath = intent.getStringExtra(EXTRA_SCREENSHOT_PATH) ?: run { finish(); return }
        val screenshotFile = File(screenshotPath)
        if (!screenshotFile.exists()) { finish(); return }

        val bitmap = BitmapFactory.decodeFile(screenshotPath) ?: run { finish(); return }
        val config = SnapbugDebugFeedbackSdk.currentConfig()

        val consentStore = createConsentStore()
        val seedChecks = ConsentSelectionMapper.toChecks(ReportPolicyResolver.resolveSeed(consentStore))
        categoryChecks.putAll(seedChecks)

        setContent {
            SnapbugSdkTheme {
                var preview by remember { mutableStateOf(bitmap) }
                LaunchedEffect(editing) {
                    if (editing) return@LaunchedEffect
                    val drawn = marks.toList()
                    preview = if (drawn.isEmpty()) bitmap else withContext(Dispatchers.Default) { thumbnailWith(bitmap, drawn) }
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    if (editing) {
                        // Back cancels the edit, but the "Report data" sheet inside the editor
                        // closes first — the BackHandler order is kept by EditorOverSheet.
                        EditorOverSheet(onCancelEdit = ::cancelEdit) { Editor(bitmap, screenshotFile) }
                    } else {
                        ReportSheet(
                            preview = preview,
                            markCount = marks.size,
                            description = description,
                            onDescriptionChange = { description = it },
                            sending = sending,
                            strings = sdkSheetStrings(),
                            onMarkUp = {
                                if (!sending) {
                                    endNote()
                                    beforeEdit = marks.toList()
                                    voiceBeforeEdit = voiceSession.checkpoint()
                                    editing = true
                                }
                            },
                            onSend = { send(bitmap, screenshotFile, config, consentStore, seedChecks) },
                            onDismiss = {
                                discardVoice()
                                discardNote()
                                finish()
                            },
                            theme = rememberSdkSheetTheme(),
                            extras = rememberSdkSheetExtras(
                                recordVideo = ReportSheetRecordVideo(Strings.sheetRecordVideo) { recordVideoInstead() },
                                mic = ReportSheetMic(
                                    recording = noteRecording,
                                    attachedLabel = if (noteTranscribing) {
                                        Strings.sheetTranscribing
                                    } else if (noteFile != null) {
                                        Strings.audioAttached(formatRecordingTime(noteDurationSeconds))
                                    } else {
                                        null
                                    },
                                    startDescription = Strings.a11yRecordVoice,
                                    stopDescription = Strings.a11yStopVoice,
                                    onClick = { if (noteRecording) endNote() else startNote() },
                                    recordingLabel = Strings.voiceRecording,
                                    elapsedSeconds = noteSeconds,
                                    levels = noteLevels,
                                ),
                            ),
                        )
                    }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Editor(bitmap: Bitmap, screenshotFile: File) {
        val audioLabel = when {
            isRecording -> Strings.recordingShort
            totalSeconds > 0 -> Strings.audioAttached(formatRecordingTime(totalSeconds))
            else -> Strings.noAudio
        }
        val attachedAudioLabel = if (!isRecording && totalSeconds > 0) {
            Strings.audioAttached(formatRecordingTime(totalSeconds))
        } else {
            null
        }
        AnnotationScreen(
            screenshotBitmap = bitmap,
            description = description,
            onDescriptionChange = { description = it },
            isRecording = isRecording,
            audioLabel = audioLabel,
            isTranscribing = false,
            onToggleRecord = { if (isRecording) endClip() else startClip() },
            recordingSeconds = recordingSeconds,
            recordingLevels = recordingLevels,
            attachedAudioLabel = attachedAudioLabel,
            currentVoiceClip = currentClip,
            nextPulse = nextPulse,
            onNextClip = ::nextClip,
            claimVoiceClip = { anns ->
                voiceSession.claim(anns).also { if (it == VoiceClaim.Rejected) nextPulse++ }
            },
            bindAnnotations = { liveAnnotations = it },
            onRecordVideo = ::recordVideoInstead,
            categoryChecks = categoryChecks,
            onCategoryToggle = { category, checked -> categoryChecks[category] = checked },
            onSend = {},
            onAskAi = { annotations ->
                activityScope.launch(Dispatchers.IO) {
                    val originalBytes = screenshotFile.readBytes()
                    val path = bakeAnnotatedScreenshotForAsk(
                        originalBytes = originalBytes,
                        annotations = annotations,
                        srcWidth = bitmap.width,
                        srcHeight = bitmap.height,
                        cacheDir = cacheDir,
                    )
                    withContext(Dispatchers.Main) {
                        AskAiActivity.launch(this@AnnotationActivity, path)
                    }
                }
            },
            onDismiss = ::cancelEdit,
            annotations = marks,
            doneLabel = Strings.sheetDone,
            showDescription = false,
            colors = remember { SnapbugDebugFeedbackSdk.resolvedSheetTheme(this@AnnotationActivity).editorColors() },
            onDone = {
                endClip()
                voiceBeforeEdit = null
                editing = false
            },
        )
    }

    private fun cancelEdit() {
        endClip()
        // Clips of this edit go away together with its marks: otherwise Send would send voice for
        // cancelled arrows (pack takes every clip that has a file).
        voiceBeforeEdit?.let { checkpoint ->
            voiceSession.rollback(checkpoint).forEach { clip -> clipFiles.remove(clip)?.delete() }
            totalSeconds = (voiceSession.totalMs() / 1000).toInt()
        }
        voiceBeforeEdit = null
        marks.clear()
        marks.addAll(beforeEdit)
        editing = false
    }

    private fun recordVideoInstead() {
        if (sending) return
        // The bubble (the only "Stop" control on screen) is drawn only with the
        // "draw over other apps" permission, which is not requested at start. Without it, ask for
        // the permission first; the sheet stays, and on return the user taps "Record video" again.
        if (!OverlayPermissionHelper.canDrawOverlays(this)) {
            android.widget.Toast.makeText(this, Strings.recordNeedsOverlayPermission, android.widget.Toast.LENGTH_LONG).show()
            OverlayPermissionHelper.requestOverlayPermission(this)
            return
        }
        discardVoice()
        discardNote()
        finish()
        FloatingBubbleService.startRecording(this)
    }

    private fun send(
        bitmap: Bitmap,
        screenshotFile: File,
        config: io.snapbug.sdk.debugfeedback.DebugFeedbackConfig,
        consentStore: io.snapbug.sdk.debugfeedback.consent.ConsentStore,
        seedChecks: Map<ReportDataCategory, Boolean>,
    ) {
        if (sending) return
        sending = true
        endNote()
        val annotations = marks.toList()
        val consent = ConsentSelectionMapper.fromChecks(categoryChecks.toMap())
        ReportPolicyResolver.saveOverrideIfChanged(
            store = consentStore,
            seedChecks = seedChecks,
            currentChecks = categoryChecks.toMap(),
        )
        val packed = finishVoice(annotations)
        val clips = packed.clips.map { clipFiles.getValue(it) }
        val audio = noteFile
        voiceSent = true
        val descriptionSnapshot = description
        val appContext = applicationContext

        // Not activityScope: a new capture (CLEAR_TASK) destroys this sheet, and onDestroy
        // would cancel the assembly — a report the user already hit "Send" on would be lost. Sending
        // runs to completion by itself; the screen only has to close if it is still alive.
        reportSendScope.launch(Dispatchers.IO) {
            // User-typed description first, then "#N: comment" per numbered mark.
            val fullText = reportDescriptionWithMarkComments(descriptionSnapshot, annotations)

            // ReportBuilder strips the screenshot, the rendered copy and its annotations
            // according to consent — not duplicated here.
            val result = AndroidReportSubmission.buildAndSubmit { temporary ->
                AndroidReportSubmission.screenshotDraft(
                    context = appContext,
                    temporary = temporary,
                    taskId = taskId,
                    config = config,
                    description = fullText,
                    consentCategories = consent.consentCategories,
                    screenshot = screenshotFile,
                    bitmap = bitmap,
                    annotations = packed.annotations,
                    audio = audio,
                    voiceClips = clips,
                    reportType = reportTypeChoice.take(),
                    projectId = reportProjectChoice.take()?.id,
                )
            }
            // Application context: the screen may have closed already.
            AndroidReportSubmission.showResult(appContext, result)
            withContext(Dispatchers.Main) { if (!isDestroyed) finish() }
        }
    }

    /** Marks are drawn at full size (their coordinates are screenshot pixels), then the copy is
     *  scaled down to the thumbnail width. */
    private fun thumbnailWith(original: Bitmap, annotations: List<Annotation>): Bitmap {
        val full = original.copy(Bitmap.Config.ARGB_8888, true) ?: return original
        drawAnnotations(full, annotations)
        val scale = THUMBNAIL_WIDTH_PX.toFloat() / full.width
        if (scale >= 1f) return full
        val thumb = Bitmap.createScaledBitmap(full, THUMBNAIL_WIDTH_PX, (full.height * scale).toInt().coerceAtLeast(1), true)
        full.recycle()
        return thumb
    }

    /**
     * The sheet was covered by something else (Tasks, Ask AI, or the home screen): the mic
     * recording and the editor clip stop, so a forgotten mic does not record in the background.
     */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            endNote()
            endClip()
        }
    }

    /**
     * A new capture while this screen is alive. [launch] uses `CLEAR_TASK`, so this is just a
     * guard against showing an old screenshot over a new report: the draft is dropped and the
     * screen recreated. A send in progress is not interrupted — the new capture is dropped instead.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val newShot = intent.getStringExtra(EXTRA_SCREENSHOT_PATH)
        if (newShot == null || newShot == this.intent.getStringExtra(EXTRA_SCREENSHOT_PATH)) return
        if (sending) {
            File(newShot).delete()
            return
        }
        setIntent(intent)
        recreate()
    }

    override fun onDestroy() {
        if (voiceSent) {
            ticker?.cancel()
        } else {
            discardVoice()
            discardNote()
        }
        activityScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_TASK_ID = "task_id"
        private const val EXTRA_SCREENSHOT_PATH = "screenshot_path"

        /** Sheet thumbnail width: ~92 dp up to xxxhdpi. */
        private const val THUMBNAIL_WIDTH_PX = 400

        private const val NOTE_MAX_MS = 5 * 60_000L

        /**
         * The sheet lives in its own task (`taskAffinity=""`) and `CLEAR_TASK` closes the previous
         * sheet together with screens opened from it. Otherwise, if the user left those to the home
         * screen, the next capture was delivered to the hidden old screen with the old screenshot.
         */
        fun launch(context: Context, taskId: String, screenshotPath: String) {
            val intent = Intent(context, AnnotationActivity::class.java).apply {
                putExtra(EXTRA_TASK_ID, taskId)
                putExtra(EXTRA_SCREENSHOT_PATH, screenshotPath)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
            context.startActivity(intent)
        }
    }
}
