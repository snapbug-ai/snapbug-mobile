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
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.toArgb
import io.snapbug.annotation.ReportSheet
import io.snapbug.sdk.debugfeedback.overlay.FloatingBubbleService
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import io.snapbug.annotation.AnnotationData
import io.snapbug.reportpackage.ManifestAnnotation
import io.snapbug.reportpackage.ReportSource
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk
import io.snapbug.sdk.debugfeedback.consent.ReportFileCollector
import io.snapbug.sdk.debugfeedback.consent.reportFileProducers
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.internal.generateTaskId
import io.snapbug.sdk.debugfeedback.internal.logError
import io.snapbug.sdk.debugfeedback.overlay.SnapbugOwnUi
import io.snapbug.sdk.debugfeedback.reports.AndroidReportSubmission
import io.snapbug.sdk.debugfeedback.reports.DraftScreenshot
import io.snapbug.sdk.debugfeedback.reports.ReportDraftFactory
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkTheme
import io.snapbug.tokens.SnapbugColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import java.io.File

/**
 * Video recording activity with the report sheet, key-position marking, and review.
 *
 * Flow:
 * 1. Request permissions → Start recording → finish() (user returns to app)
 * 2. Bubble tap / notification Stop → relaunch → the report sheet over the app (SNA-268): the
 *    video's first frame, the description, Send — the same shared sheet as a screenshot report
 * 3. Tap on the frame → Preview (video + markers) → back to the sheet or straight to «Prepare»
 * 4. Send / «Prepare» → Upload to Desktop → Desktop extracts frames + transcribes
 * 5. Review (frames + transcript + the sheet's description) → Send
 *
 * The window is transparent (the sheet slides up over the app); every other state draws its
 * own opaque background ([Opaque]).
 */
internal class RecorderActivity : ComponentActivity(), SnapbugOwnUi {

    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var finishedAfterStart = false

    // State
    private var state by mutableStateOf<VideoState>(VideoState.Requesting)
    private var description by mutableStateOf("")
    private var transcript by mutableStateOf("")
    private var videoFile: File? = null
    private val markers = mutableStateListOf<Long>()

    // Draft flow state
    private var draftId by mutableStateOf<String?>(null)
    private val frames = mutableStateListOf<FrameRef>()
    private var sending by mutableStateOf(false)

    private val draftClient = DraftApiClient()

    /** Свой слушатель [RecordingSession]: в [onDestroy] снимается только он. */
    private val sessionListener: (RecordingSession.Event) -> Unit = { event ->
        when (event) {
            RecordingSession.Event.Stopped -> {
                // Стоп приходит и повторно (второй тап по «Стоп» в уведомлении) — шторку уже
                // показанного видео он не сбрасывает.
                if (state == VideoState.Recording) {
                    markers.clear()
                    description = ""
                    transcript = ""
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
        /** Шторка отчёта поверх приложения: кадр видео, описание, «Отправить». */
        data object Sheet : VideoState
        data object Preview : VideoState
        data class Uploading(val message: String) : VideoState
        data object Review : VideoState
        data class Sending(val message: String) : VideoState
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
     * Стоп обычно открывает свежий экран ([STOP_FLAGS] чистят задачу), сюда он доходит, только
     * если этот экран сам ждёт стопа. Если же он уже показывает шторку/ревью прошлого видео, а
     * запись идёт новая — прошлый черновик бросается и экран переходит к новому видео, а не
     * показывает старое.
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
        draftId?.let { id -> activityScope.launch { draftClient.cancelDraft(id) } }
        draftId = null
        frames.clear()
        markers.clear()
        description = ""
        transcript = ""
        videoFile = inFlight
        RecordingSession.setListener(sessionListener)
        state = VideoState.Recording
        stopRecording()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Как у шторки со скриншотом (AnnotationActivity): без edge-to-edge до Android 15 Compose
        // не видит инсеты клавиатуры (ime = 0), и компактная шторка с открытой клавиатурой
        // считала свой потолок по полной высоте. Светлые значки — UI SDK всегда тёмный.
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
                    VideoState.Preview -> {
                        val file = videoFile
                        if (file != null && file.exists()) {
                            BackHandler { state = VideoState.Sheet }
                            VideoPreviewScreen(
                                videoFile = file,
                                markers = markers.toList(),
                                maxMarkers = MAX_MARKERS,
                                onAddMarker = ::addMarker,
                                onRemoveMarker = ::removeMarker,
                                onPrepare = { prepareDraft() },
                                // Открыт из шторки — назад к ней, моменты остаются.
                                onCancel = { state = VideoState.Sheet },
                            )
                        } else {
                            Toast.makeText(this, Strings.recordingFileNotFound, Toast.LENGTH_SHORT).show()
                            finish()
                        }
                    }
                    is VideoState.Uploading -> UploadingScreen(s.message)
                    VideoState.Review -> {
                        ReviewScreen(
                            draftId = draftId.orEmpty(),
                            frames = frames.toList(),
                            transcript = transcript,
                            description = description,
                            sending = sending,
                            onFrameToggle = ::toggleFrame,
                            onFrameAnnotated = ::onFrameAnnotated,
                            onTranscriptChange = { transcript = it },
                            onDescriptionChange = { description = it },
                            onSend = { sendReview() },
                            onCancel = { cancelFlow() },
                        )
                    }
                    is VideoState.Sending -> UploadingScreen(s.message)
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

    /**
     * Шторка отчёта с первым кадром видео. «Отправить» — тот же путь, что «Подготовить» в
     * просмотре: черновик на десктопе → ревью кадров с описанием из шторки → отправка
     * ([prepareDraft]); без десктопа — видео напрямую. Тап по кадру — просмотр с моментами.
     */
    @Composable
    private fun VideoSheet(file: File) {
        val frame by produceState<Bitmap?>(initialValue = null, file) {
            value = withContext(Dispatchers.IO) { firstFrame(file) }
        }
        val preview = frame ?: return
        ReportSheet(
            preview = preview,
            markCount = markers.size,
            description = description,
            onDescriptionChange = { description = it },
            sending = false,
            strings = sdkSheetStrings(video = true),
            onMarkUp = { state = VideoState.Preview },
            onSend = { prepareDraft() },
            onDismiss = { cancelFlow() },
            extras = rememberSdkSheetExtras(videoAttached = Strings.sheetVideoAttached),
            previewIsVideo = true,
            theme = rememberSdkSheetTheme(),
        )
    }

    /** Первый кадр для миниатюры шторки; не вышел — графитовая заглушка 9:16. */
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

    // ── Marker management ───────────────────────────────────────────────

    private fun addMarker(timestampMs: Long) {
        if (markers.size >= MAX_MARKERS) return
        if (markers.any { kotlin.math.abs(it - timestampMs) < 250 }) return
        markers.add(timestampMs)
        markers.sort()
    }

    private fun removeMarker(timestampMs: Long) {
        markers.remove(timestampMs)
    }

    // ── Draft flow ──────────────────────────────────────────────────────

    private fun prepareDraft() {
        // «Отправить» шторки и «Подготовить» просмотра — один раз: двойной тап успевает до
        // перерисовки и загрузил бы видео дважды.
        if (state !is VideoState.Sheet && state !is VideoState.Preview) return
        val file = videoFile
        if (file == null || !file.exists()) {
            Toast.makeText(this, Strings.videoFileNotFound, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        state = VideoState.Uploading(Strings.processingVideo)

        activityScope.launch {
            val result = draftClient.uploadDraft(
                videoFile = file,
                userTimestampsMs = markers.toList(),
            )
            result.fold(
                onSuccess = { response ->
                    draftId = response.draftId
                    transcript = response.transcript
                    frames.clear()
                    frames.addAll(response.frames.map { FrameRef(frameId = it, selected = true) })
                    state = VideoState.Review
                },
                onFailure = { e ->
                    Toast.makeText(
                        this@RecorderActivity,
                        Strings.desktopDraftUnavailable,
                        Toast.LENGTH_SHORT,
                    ).show()
                    sendVideoDirectly()
                },
            )
        }
    }

    private fun toggleFrame(frameId: String) {
        val index = frames.indexOfFirst { it.frameId == frameId }
        if (index >= 0) {
            val current = frames[index]
            frames[index] = current.copy(selected = !current.selected)
        }
    }

    private fun onFrameAnnotated(frameId: String, annotations: List<AnnotationData>) {
        val index = frames.indexOfFirst { it.frameId == frameId }
        if (index >= 0) {
            frames[index] = frames[index].copy(
                annotations = annotations,
                selected = true, // auto-select annotated frames
            )
        }
    }

    /**
     * Отчёт с видео-ревью: видео, ключевые моменты и выбранные кадры собираются в пакет.
     *
     * Каждый выбранный кадр идёт как `DraftScreenshot`: `original` — кадр с `/draft` без разметки
     * (перекодирован в JPEG), `annotated` — тот же кадр с нанесённой разметкой, если она есть.
     * Кадр без разметки берётся с десктопа всегда, поэтому случая «есть только запечённая
     * версия» здесь не бывает; не декодируемый кадр пропускается целиком.
     * Аннотации в манифест идут только от первого кадра (`screenshot = 0`): инспектор рисует
     * их поверх первого скриншота, остальные кадры несут разметку в отрисованной копии.
     */
    private fun sendReview() {
        if (sending) return
        val file = videoFile ?: return
        sending = true
        state = VideoState.Sending(Strings.sendingFeedback)

        // Build combined description with transcript
        val fullDescription = buildString {
            if (description.isNotBlank()) append(description)
            if (transcript.isNotBlank()) {
                if (isNotBlank()) append("\n\n---\n\n")
                append("Transcript:\n$transcript")
            }
        }
        submitVideoReport(
            video = file,
            description = fullDescription,
            currentDraftId = draftId,
            selectedFrames = frames.filter { it.selected },
        )
    }

    /**
     * Запасной путь без обработки на десктопе (черновик недоступен): в пакет идут видео
     * и ключевые моменты, без кадров и аннотаций. Согласия — те же, что у видео-ревью.
     */
    private fun sendVideoDirectly() {
        val file = videoFile
        if (file == null || !file.exists()) {
            Toast.makeText(this, Strings.videoFileNotFound, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        state = VideoState.Sending(Strings.sendingVideo)
        submitVideoReport(
            video = file,
            description = description,
            currentDraftId = null,
            selectedFrames = emptyList(),
        )
    }

    /**
     * Сборка отчёта с видео в фоне. Порядок: пакет собран → тост и закрытие экрана →
     * отмена черновика на десктопе. Отмена черновика — в `finally` и без отмены корутины
     * (`NonCancellable`): закрытие экрана отменяет `activityScope`, а черновик на десктопе
     * должен быть удалён и тогда, когда экран закрыли посреди подготовки. Ожидания доставки
     * нет — её ведёт очередь; видео, кадры и файлы `extra` удаляет сборка.
     */
    private fun submitVideoReport(
        video: File,
        description: String,
        currentDraftId: String?,
        selectedFrames: List<FrameRef>,
    ) {
        val config = SnapbugDebugFeedbackSdk.currentConfig()
        val keyPositions = markers.toList()
        activityScope.launch(Dispatchers.IO) {
            try {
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

                    val screenshots = mutableListOf<DraftScreenshot>()
                    var manifestAnnotations = emptyList<ManifestAnnotation>()
                    var thumbnail: ByteArray? = null
                    for (frame in selectedFrames) {
                        val bytes = draftClient.fetchFrame(currentDraftId.orEmpty(), frame.frameId)
                            .getOrNull()
                            ?: continue
                        val index = screenshots.size
                        val prepared = AndroidReportSubmission.prepareFrame(
                            context = this@RecorderActivity,
                            temporary = temporary,
                            reportId = reportId,
                            index = index,
                            frameBytes = bytes,
                            annotations = frame.annotations,
                        ) ?: continue
                        screenshots += prepared.screenshot
                        if (index == 0) {
                            thumbnail = prepared.thumbnail
                            manifestAnnotations = ReportDraftFactory.annotationsOf(
                                annotations = prepared.annotations,
                                screenshot = 0,
                                imageWidth = prepared.width,
                                imageHeight = prepared.height,
                            )
                        }
                    }

                    ReportDraftFactory.draft(
                        reportId = reportId,
                        source = ReportSource.ANDROID_SDK,
                        config = config,
                        description = description,
                        consentCategories = consentCategories,
                        screenshots = screenshots,
                        annotations = manifestAnnotations,
                        video = Path(video.absolutePath),
                        keyPositionsMs = keyPositions,
                        extraFiles = extraFiles,
                        temporaryFiles = temporary.toList(),
                        thumbnail = thumbnail,
                    )
                }
                AndroidReportSubmission.showResult(this@RecorderActivity, result)
                withContext(Dispatchers.Main) {
                    sending = false
                    finish()
                }
            } finally {
                if (currentDraftId != null) {
                    withContext(NonCancellable) {
                        try {
                            draftClient.cancelDraft(currentDraftId)
                        } catch (e: Exception) {
                            logError(TAG, "draft $currentDraftId cancel failed", e)
                        }
                    }
                }
            }
        }
    }

    // ── Permissions & recording ─────────────────────────────────────────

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

    private fun cancelFlow() {
        draftId?.let { id ->
            activityScope.launch { draftClient.cancelDraft(id) }
        }
        finish()
    }

    override fun onDestroy() {
        RecordingSession.clearListener(sessionListener)
        // Экран закрыли, пока он ждал стопа (или показывал «Запись»): запись не должна
        // остаться без хозяина. Шторку готового видео это не касается — её закрытие
        // новый стоп не шлёт (иначе свежий экран следующего видео получил бы лишний).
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
         * Флаги стопа (пузырь, уведомление): экран — в своей задаче и всегда свежий. Шторка
         * прошлого видео могла остаться жить в спрятанной задаче (человек ушёл из «Задач» на
         * рабочий стол); `SINGLE_TOP` будил её, и она показывала старое видео.
         */
        const val STOP_FLAGS = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        private const val MAX_MARKERS = 8

        /** Ширина кадра для миниатюры шторки: ~92 dp до xxxhdpi. */
        private const val SHEET_FRAME_WIDTH_PX = 400

        private const val TAG = "RecorderActivity"

        /**
         * «Стоп» записи: свежий экран, который остановит запись и покажет шторку с видео. Кнопки
         * «Стоп» в уведомлениях открывают его своим `PendingIntent.getActivity` — запуск экрана
         * по нажатию человеком система разрешает и без «поверх окон» и с приложением в фоне
         * (из сервиса — нет, Android 10+ блокирует запуск экранов из фона).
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

/** Окно активности прозрачное (ради шторки) — остальные экраны рисуют свой фон. */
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

@Composable
private fun UploadingScreen(message: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SnapbugColors.surface),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = SnapbugColors.accent)
            Spacer(Modifier.height(16.dp))
            Text(message, color = SnapbugColors.onSurface, fontSize = 14.sp)
        }
    }
}
