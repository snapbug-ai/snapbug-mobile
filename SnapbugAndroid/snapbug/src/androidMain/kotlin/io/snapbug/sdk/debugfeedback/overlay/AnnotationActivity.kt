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
 * The report sheet of the full SDK over a captured screenshot (SNA-268): a transparent window
 * with the shared [ReportSheet] (`:annotation`, the same sheet `snapbug-lite` shows) — thumbnail,
 * «Что пошло не так?» with a mic, «Записать видео», the shake switch, Send and the links that
 * replaced the bubble menu. A tap on the thumbnail opens the full annotation editor
 * ([AnnotationScreen]: marks, voice per mark, comments) over it; its «Готово» brings the marks
 * back to the sheet, ✕/Back drops that edit. Marks and voice clips live here, with the sheet —
 * the editor is composed only while open.
 *
 * Send — from the sheet only — builds the report exactly as the editor's Send did before:
 * the same consent seed/override, voice clips, `extra` files and transport
 * ([AndroidReportSubmission.screenshotDraft]); the sheet's mic recording goes in as the
 * report's audio, the way the old bubble «Голосовая заметка» did.
 *
 * Launched by [FloatingBubbleService] when the user taps the bubble.
 */
internal class AnnotationActivity : ComponentActivity(), SnapbugOwnUi {

    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val audioRecorder = AudioRecorderHelper()
    private var isRecording by mutableStateOf(false)
    private var description by mutableStateOf("")
    private var micGranted by mutableStateOf(false)
    private val categoryChecks = mutableStateMapOf<ReportDataCategory, Boolean>()
    /** Таймер идущего клипа, секунды. */
    private var recordingSeconds by mutableStateOf(0)
    /** Сумма сохранённых клипов, секунды — подпись «Аудио 0:12» у микрофона. */
    private var totalSeconds by mutableStateOf(0)
    /** Живой график клипа редактора (SNA-272): кольцо уровней микрофона и его снимок для Compose. */
    private val clipLevelHistory = VoiceLevelHistory()
    private var recordingLevels by mutableStateOf(clipLevelHistory.levels())
    private var ticker: Job? = null
    private var taskId = ""
    private val voiceSession = VoiceClipSession(
        // Монотонные часы: перевод системного времени не должен ломать длину клипа и лимит.
        now = { SystemClock.elapsedRealtime() },
        maxTotalMs = ANNOTATION_VOICE_MAX_SECONDS * 1000L,
        minMarklessClipMs = ANNOTATION_VOICE_MIN_MARKLESS_CLIP_MS,
        maxClips = PackagePaths.MAX_VOICE_CLIPS,
    )
    /** Идущий клип — состояние, чтобы плашка пересчитала адресата. */
    private var currentClip by mutableStateOf<Int?>(null)
    /** Растёт на каждую попытку второй отметки в клипе — «Следующая отметка» мигает. */
    private var nextPulse by mutableStateOf(0)
    /** Файл каждого сохранённого (и идущего) клипа по индексу клипа. */
    private val clipFiles = mutableMapOf<Int, File>()
    /** Живой список отметок общего экрана: «Стоп» по лимиту решает по нему судьбу клипа. */
    private var liveAnnotations: List<Annotation> = emptyList()
    /** Клипы ушли в отчёт — onDestroy их не удаляет. */
    private var voiceSent = false
    /** Кто ждёт ответа на запрос микрофона: клип редактора или запись из шторки. */
    private enum class MicRequest { CLIP, NOTE }
    private var pendingMic: MicRequest? = null

    // ── Шторка ──────────────────────────────────────────────────────────
    /** Открыт ли редактор разметки поверх шторки. */
    private var editing by mutableStateOf(false)
    /** Отметки живут здесь, а не в редакторе: он компонуется, только пока открыт. */
    private val marks = mutableStateListOf<Annotation>()
    /** Отметки до открытия редактора: ✕/Back возвращают их. */
    private var beforeEdit: List<Annotation> = emptyList()
    /** Голос до открытия редактора: ✕/Back выбрасывают клипы, записанные в этой правке. */
    private var voiceBeforeEdit: VoiceCheckpoint? = null
    private var sending by mutableStateOf(false)

    // ── Запись из шторки (бывшая «Голосовая заметка» меню пузыря) ───────
    private val noteRecorder = AudioRecorderHelper()
    private var noteRecording by mutableStateOf(false)
    private var noteSeconds by mutableStateOf(0)
    private var noteTicker: Job? = null
    /** Живой график записи шторки (SNA-272). */
    private val noteLevelHistory = VoiceLevelHistory()
    private var noteLevels by mutableStateOf(noteLevelHistory.levels())
    /** Длина готовой записи шторки — подпись «Аудио 0:12»; таймер записи ([noteSeconds]) обнуляется на стопе. */
    private var noteDurationSeconds by mutableStateOf(0)
    /** Готовая запись: уходит в отчёт звуком, как раньше заметка. */
    private var noteFile: File? = null
    /** Десктоп распознаёт запись шторки — текст ляжет в описание ([transcribeNote]). */
    private var noteTranscribing by mutableStateOf(false)
    /** Растёт на каждую новую/выброшенную запись: опоздавший текст старой записи не вставляется. */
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
     * Новый клип редактора: 🎤 после «Стоп» начинает новый клип — старый не продолжается.
     * Каждый клип — свой файл. Сам редактор, открытый из шторки, запись не начинает: у шторки
     * свой микрофон, и молча включённый — неожиданность.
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
                // Ядро само не останавливается: лимит 5 минут на сумму клипов — «Стоп» отсюда.
                if (voiceSession.limitReached()) {
                    endClip()
                    break
                }
                delay(VOICE_METER_POLL_MS)
            }
        }
    }

    /** «Стоп» и лимит: клип закрыт; короткий клип без отметки выбрасывается вместе с файлом. */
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

    /** Таймер и график клипа — с нуля: следующая запись начинается ровной. */
    private fun resetClipMeter() {
        recordingSeconds = 0
        clipLevelHistory.clear()
        recordingLevels = clipLevelHistory.levels()
    }

    /** «Следующая отметка»: закрыть клип и сразу начать новый. */
    private fun nextClip() {
        endClip()
        startClip()
    }

    /** «Отправить»: закрыть идущий клип, клипы с файлами — подряд, ссылки отметок — на новые индексы. */
    private fun finishVoice(annotations: List<Annotation>): PackedVoiceClips {
        endClip(annotations)
        // pack перебирает все выданные индексы: выброшенные клипы файла не имеют и выпадают.
        val packed = voiceSession.pack(
            hasFile = { clip -> clipFiles[clip]?.let { it.exists() && it.length() > 0 } == true },
            annotations = annotations,
        )
        val used = packed.clips.toSet()
        clipFiles.filterKeys { it !in used }.values.forEach { it.delete() }
        return packed
    }

    /**
     * Микрофон шторки: запись звука, который уходит в отчёт целиком, как прежняя «Голосовая
     * заметка» (текст демон распознает сам). Новая запись заменяет прежнюю.
     */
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
                // Потолок прежней заметки: забытая запись не пишет звук бесконечно.
                if (SystemClock.elapsedRealtime() - startedAt >= NOTE_MAX_MS) {
                    endNote()
                    break
                }
                delay(VOICE_METER_POLL_MS)
            }
        }
    }

    /** Стоп записи шторки; пустой файл (запись не пошла) выбрасывается. */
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
     * Текст записи — в поле описания, как на лендинге. Распознаёт десктоп/сервер (Whisper демона),
     * поэтому только при связи; запись всё равно уходит в отчёт звуком, и без связи её распознает
     * демон, когда отчёт дойдёт.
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

    /** Таймер и график записи шторки — с нуля. */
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

    /** «✕» и уход с экрана без отправки: все клипы выбрасываются. */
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
                // Миниатюра шторки — с отметками, как только они есть; пересчёт, когда
                // редактор закрыт (пока он открыт, шторки не видно).
                var preview by remember { mutableStateOf(bitmap) }
                LaunchedEffect(editing) {
                    if (editing) return@LaunchedEffect
                    val drawn = marks.toList()
                    preview = if (drawn.isEmpty()) bitmap else withContext(Dispatchers.Default) { thumbnailWith(bitmap, drawn) }
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    if (editing) {
                        // Back = отмена правки, но лист «Данные к отчёту» внутри редактора
                        // закрывается первым — порядок BackHandler-ов держит EditorOverSheet.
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

    /** Полный редактор разметки поверх шторки; отметки — [marks] хозяина. */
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
            // Отправка — из шторки: вместо «Отправить» у редактора «Готово».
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
            // ✕ = отмена правки: отметки — как до неё.
            onDismiss = ::cancelEdit,
            annotations = marks,
            doneLabel = Strings.sheetDone,
            // Описание — только в шторке (SNA-272): редактор — отметки, их комментарии и голос.
            showDescription = false,
            colors = remember { SnapbugDebugFeedbackSdk.resolvedSheetTheme(this@AnnotationActivity).editorColors() },
            onDone = {
                // Клип закрывается по живым отметкам — как «Стоп» перед отправкой.
                endClip()
                voiceBeforeEdit = null
                editing = false
            },
        )
    }

    private fun cancelEdit() {
        endClip()
        // Клипы этой правки уходят вместе с её отметками: иначе Send отправил бы голос к
        // отменённым стрелкам (pack берёт каждый клип с файлом).
        voiceBeforeEdit?.let { checkpoint ->
            voiceSession.rollback(checkpoint).forEach { clip -> clipFiles.remove(clip)?.delete() }
            totalSeconds = (voiceSession.totalMs() / 1000).toInt()
        }
        voiceBeforeEdit = null
        marks.clear()
        marks.addAll(beforeEdit)
        editing = false
    }

    /**
     * «Записать видео»: этот отчёт со скриншотом бросается, запись ведёт пузырь (тап по нему —
     * стоп, затем такая же шторка с видео в [io.snapbug.sdk.debugfeedback.video.RecorderActivity]).
     */
    private fun recordVideoInstead() {
        if (sending) return
        // SNA-271: пузырь (единственная кнопка «Стоп» на экране) рисуется только с разрешением
        // «поверх окон», а по умолчанию оно больше не спрашивается на старте. Без него — сначала
        // разрешение; шторка остаётся, вернувшись, человек жмёт «Записать видео» ещё раз.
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

    /**
     * «Отправить» шторки — путь прежней кнопки «Отправить» редактора: согласие (сид из
     * хранилища и правки в листе «Данные к отчёту» редактора), клипы по отметкам подряд,
     * описание с комментариями отметок, сборка и транспорт [AndroidReportSubmission].
     * Запись микрофона шторки — звуком отчёта, как у прежней голосовой заметки.
     */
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

        // Не activityScope: новый снимок (CLEAR_TASK) уничтожает эту шторку, и onDestroy
        // отменил бы сборку — отчёт, на который уже нажали «Отправить», пропал бы. Отправка
        // доходит до конца сама; экрану — только закрыться, если он ещё жив.
        reportSendScope.launch(Dispatchers.IO) {
            // User-typed description first, then «#N: comment» per numbered mark.
            val fullText = reportDescriptionWithMarkComments(descriptionSnapshot, annotations)

            // Согласие уже зафиксировано выше. Скриншот, отрисованную копию и
            // аннотации по нему режет ReportBuilder — здесь не дублируем.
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
                )
            }
            // Сообщение — через контекст приложения: экран мог закрыться раньше.
            AndroidReportSubmission.showResult(appContext, result)
            withContext(Dispatchers.Main) { if (!isDestroyed) finish() }
        }
    }

    /** Миниатюра для шторки: отметки рисуются в полный размер (их координаты — пиксели скриншота),
     *  потом копия ужимается до ширины миниатюры. */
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
     * Шторку закрыли чем-то другим (Задачи, Спросить AI поверх неё, или ушли на рабочий
     * стол): запись микрофона и клип редактора останавливаются и остаются в черновике —
     * забытый микрофон не пишет в фоне до потолка.
     */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            endNote()
            endClip()
        }
    }

    /**
     * Новый снимок, пока этот экран жив. [launch] чистит задачу шторки (`CLEAR_TASK`), так что
     * обычно сюда не попадаем; это страховка от показа старого скриншота поверх нового отчёта:
     * черновик этого экрана (запись микрофона, клипы) бросается в [onDestroy], а экран
     * пересоздаётся под новый снимок. Пока идёт отправка, её не рвём — новый снимок
     * выбрасывается, отчёт уходит.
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

        /** Ширина миниатюры шторки: ~92 dp до xxxhdpi (как у lite). */
        private const val THUMBNAIL_WIDTH_PX = 400

        /** Потолок записи из шторки — тот же, что был у голосовой заметки пузыря. */
        private const val NOTE_MAX_MS = 5 * 60_000L

        /**
         * Шторка — в своей задаче (`taskAffinity=""`), всегда свежая: `CLEAR_TASK` закрывает
         * прежнюю шторку вместе с экранами, открытыми из неё (Задачи, Спросить AI), если
         * человек ушёл из них на рабочий стол, а не назад. Без этого следующий снимок
         * доставлялся в спрятанный старый экран, и шторка показывала прежний скриншот.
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
