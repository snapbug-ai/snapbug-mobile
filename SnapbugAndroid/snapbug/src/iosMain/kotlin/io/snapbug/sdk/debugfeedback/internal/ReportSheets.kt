@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package io.snapbug.sdk.debugfeedback.internal

import io.snapbug.annotation.Annotation
import io.snapbug.annotation.AnnotationColorScheme
import io.snapbug.annotation.editorColors
import io.snapbug.annotation.ReportSheetController
import io.snapbug.annotation.ReportSheetExtras
import io.snapbug.annotation.ReportSheetLink
import io.snapbug.annotation.ReportSheetMic
import io.snapbug.annotation.ReportSheetRecordVideo
import io.snapbug.annotation.ReportSheetShake
import io.snapbug.annotation.renderAnnotations
import io.snapbug.annotation.report.ReportDataCategory
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConnectionState
import io.snapbug.sdk.debugfeedback.DebugFeedbackConfig
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackIos
import io.snapbug.sdk.debugfeedback.consent.ConsentSelectionMapper
import io.snapbug.sdk.debugfeedback.consent.ReportPolicyResolver
import io.snapbug.sdk.debugfeedback.consent.createConsentStore
import io.snapbug.sdk.debugfeedback.flow.FlowDecisions
import io.snapbug.sdk.debugfeedback.platform.IosAudioRecorder
import io.snapbug.sdk.debugfeedback.reports.IosReportSubmission
import io.snapbug.sdk.debugfeedback.reports.reportSendScope
import io.snapbug.sdk.debugfeedback.sheet.SheetLink
import io.snapbug.sdk.debugfeedback.sheet.sdkSheetStrings
import io.snapbug.sdk.debugfeedback.sheet.sheetLinks
import io.snapbug.sdk.debugfeedback.sheet.connectLinkLabel
import io.snapbug.sdk.utils.IO
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionRecordPermissionDenied
import platform.AVFAudio.AVAudioSessionRecordPermissionGranted
import platform.AVFoundation.AVAssetImageGenerator
import platform.AVFoundation.AVURLAsset
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.CoreMedia.CMTimeMake
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSTimer
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIImage
import platform.UIKit.UIModalPresentationFullScreen
import platform.UIKit.UIViewController

/**
 * Ссылки и переключатель шейка шторки полного SDK на iOS — двойник Android
 * `rememberSdkSheetExtras`: «Задачи» (со счётчиком решений, ждущих человека), «Спросить AI» при
 * связи с десктопом, «Подключить» без неё. Ссылки открывают экраны SDK поверх шторки (окна
 * уровнем выше) — закрыв их, человек видит шторку с тем же текстом.
 */
internal class SheetLinkActions(
    val onIssues: () -> Unit,
    val onAskAi: () -> Unit,
    val onConnect: () -> Unit,
)

private fun connectedNow(): Boolean =
    runCatching { Snapbug.instance?.connectionState?.value is SnapbugConnectionState.Connected }.getOrDefault(false)

private fun connectLinkLabelNow(): String = runCatching {
    val sdk = Snapbug.instance
    connectLinkLabel(sdk?.lobbyPresence?.value, sdk?.hasManualPairing == true)
}.getOrDefault(Strings.menuConnect)

private fun sheetLinkList(links: SheetLinkActions, connected: Boolean, pending: Int): List<ReportSheetLink> =
    sheetLinks(connected).map { link ->
        when (link) {
            SheetLink.ISSUES -> ReportSheetLink(Strings.menuIssues, badge = pending, kind = link.kind, onClick = links.onIssues)
            SheetLink.ASK_AI -> ReportSheetLink(Strings.menuAskAi, kind = link.kind, onClick = links.onAskAi)
            SheetLink.CONNECT -> ReportSheetLink(connectLinkLabelNow(), kind = link.kind, onClick = links.onConnect)
        }
    }

/** Хост может запретить шейк (конфиг, нет акселерометра) — тогда и переключателя нет. */
private fun shakeSlot(onToggled: () -> Unit): ReportSheetShake? {
    val shake = SnapbugDebugFeedbackIos.shakeController()
    if (!shake.isAvailable()) return null
    return ReportSheetShake(Strings.sheetShake, shake.isToggleEnabled()) { on ->
        shake.setToggleEnabled(on)
        onToggled()
    }
}

/**
 * Пока шторка открыта, связь с десктопом и счётчик «Задач» живые: [refresh] на каждое изменение.
 */
private fun CoroutineScope.watchSheetState(refresh: () -> Unit): Job = launch {
    val connection = runCatching { Snapbug.instance?.connectionState }.getOrNull() ?: MutableStateFlow(null)
    val lobby = runCatching { Snapbug.instance?.lobbyPresence }.getOrNull() ?: MutableStateFlow(null)
    combine(connection, FlowDecisions.pending, lobby) { _, _, _ -> Unit }.collect { refresh() }
}

/**
 * Шторка отчёта со скриншотом полного SDK на iOS (SNA-268) — двойник Android `AnnotationActivity`:
 * общая UIKit-шторка `:annotation` [ReportSheetController] + слоты полного SDK. Тап по миниатюре —
 * редактор разметки ([AnnotationViewController] в режиме [SheetEditing]: «Готово» возвращает
 * отметки сюда, ✕ отменяет правку). Отметки, голос по отметкам, выбор данных к отчёту и запись
 * микрофона шторки живут здесь.
 *
 * «Отправить» — путь прежней кнопки редактора: согласие (сид из хранилища, правки в листе
 * «Данные к отчёту», локальный override), клипы по отметкам, описание с комментариями стрелок,
 * [IosReportSubmission.screenshotDraft]; запись микрофона уходит звуком отчёта, как раньше
 * «Голосовая заметка» меню пузыря.
 */
internal class ScreenshotReportSheet(
    private val taskId: String,
    private val screenshotPath: String,
    private val image: UIImage,
    private val config: DebugFeedbackConfig,
    private val links: SheetLinkActions,
    private val onAskAiWithScreenshot: (path: String) -> Unit,
    private val onRecordVideo: () -> Unit,
    /** Шторка закрыта (любой исход) — хост убирает её окно и возвращает пузырь. */
    private val onClosed: () -> Unit,
    private val onResult: (String) -> Unit,
) {
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private val consentStore = createConsentStore()
    private val seedChecks: Map<ReportDataCategory, Boolean> =
        ConsentSelectionMapper.toChecks(ReportPolicyResolver.resolveSeed(consentStore))
    private var checks: Map<ReportDataCategory, Boolean> = seedChecks
    private var marks: List<Annotation> = emptyList()
    private val voice = AnnotationVoice()
    /** Открытый редактор разметки; `null` — закрыт. */
    private var editor: UIViewController? = null
    private var sending = false
    private var closed = false

    // Микрофон шторки — бывшая «Голосовая заметка».
    private val noteRecorder = IosAudioRecorder()
    private var noteRecording = false
    private var noteStartedAt = 0.0
    private var noteSeconds = 0
    private var noteTimer: NSTimer? = null
    private var notePath: String? = null
    /** Десктоп распознаёт запись шторки — текст ляжет в описание ([transcribeNote]). */
    private var noteTranscribing = false
    /** Растёт на каждую новую/выброшенную запись: опоздавший текст старой записи не вставляется. */
    private var noteGeneration = 0

    /**
     * Ссылки открывают экраны SDK поверх шторки: запись микрофона шторки сначала
     * останавливается (и остаётся в черновике) — иначе она писала бы под «Задачами» до потолка.
     */
    private val linksStoppingNote = SheetLinkActions(
        onIssues = { endNote(); links.onIssues() },
        onAskAi = { endNote(); links.onAskAi() },
        onConnect = { endNote(); links.onConnect() },
    )

    val controller: ReportSheetController = ReportSheetController(
        preview = image,
        strings = sdkSheetStrings(),
        onMarkUp = ::openEditor,
        onSend = { send() },
        onDismissed = ::discardAndClose,
        extras = extras(),
        theme = SnapbugDebugFeedbackIos.resolvedSheetTheme(),
    )

    init {
        voice.currentAnnotations = { marks }
        scope.watchSheetState { refreshExtras() }
    }

    private fun extras(): ReportSheetExtras = ReportSheetExtras(
        closeDescription = Strings.menuClose,
        recordVideo = ReportSheetRecordVideo(Strings.sheetRecordVideo) { recordVideoInstead() },
        mic = ReportSheetMic(
            recording = noteRecording,
            attachedLabel = if (noteTranscribing && !noteRecording) {
                Strings.sheetTranscribing
            } else if (notePath != null || noteRecording) {
                Strings.audioAttached(formatRecordingTime(noteSeconds))
            } else {
                null
            },
            startDescription = Strings.a11yRecordVoice,
            stopDescription = Strings.a11yStopVoice,
            onClick = { if (noteRecording) endNote() else startNote() },
        ),
        shake = shakeSlot(::refreshExtras),
        links = sheetLinkList(linksStoppingNote, connectedNow(), FlowDecisions.pending.value.size),
    )

    private fun refreshExtras() {
        if (!closed) controller.setExtras(extras())
    }

    // ── Редактор ────────────────────────────────────────────────────────

    private fun openEditor() {
        if (sending || closed || editor != null) return
        endNote()
        // ✕ откатывает и голос: клипы этой правки в отчёт не идут, как и её отметки.
        val beforeEdit = voice.checkpoint()
        val opened = AnnotationViewController(
            screenshotImage = image,
            initialChecks = checks,
            onSend = { _, _, _, _, _, _ -> },
            // ✕ — отмена правки: отметки и клипы остаются как до неё.
            onDismiss = {
                voice.rollback(beforeEdit)
                closeEditor()
            },
            onAskAi = { onAskAiWithScreenshot(screenshotPath) },
            fromSheet = SheetEditing(
                voice = voice,
                annotations = marks,
                description = controller.reportText,
                doneLabel = Strings.sheetDone,
                onDone = { annotations, description, editedChecks ->
                    marks = annotations
                    checks = editedChecks
                    controller.setReportText(description)
                    closeEditor()
                    refreshPreview()
                },
            ),
            colors = sheetEditorColors(),
            // Видео вместо скриншота — та же кнопка шторки «Записать видео».
            onRecordVideo = { recordVideoInstead() },
        )
        // Колбэки редактора ссылаются на шторку, а не на сам редактор: ссылка на него — только
        // это поле, оно обнуляется при закрытии (иначе редактор держал бы сам себя через ObjC).
        editor = opened
        opened.modalPresentationStyle = UIModalPresentationFullScreen
        controller.presentViewController(opened, animated = true, completion = null)
    }

    private fun closeEditor() {
        // Голос снова считает отметки шторки, а не редактора.
        voice.currentAnnotations = { marks }
        voice.onRecordingChanged = null
        val opened = editor ?: return
        editor = null
        opened.dismissViewControllerAnimated(true, completion = null)
    }

    /** Миниатюра с отметками — рисуются в размер скриншота, как в отчёте. */
    private fun refreshPreview() {
        val drawn = marks
        if (drawn.isEmpty()) {
            controller.setPreview(image, 0)
            return
        }
        scope.launch {
            val rendered = withContext(Dispatchers.IO) { renderedImage(screenshotPath, drawn) }
            if (!closed) controller.setPreview(rendered ?: image, drawn.size)
        }
    }

    // ── Микрофон шторки ─────────────────────────────────────────────────

    /** Новая запись заменяет прежнюю. Нет разрешения — спросим; отказали — подсказка. */
    private fun startNote() {
        if (noteRecording || sending) return
        val session = AVAudioSession.sharedInstance()
        when (session.recordPermission()) {
            AVAudioSessionRecordPermissionGranted -> beginNote()
            AVAudioSessionRecordPermissionDenied -> onResult(Strings.micPermissionDenied)
            else -> session.requestRecordPermission { granted ->
                platform.darwin.dispatch_async(platform.darwin.dispatch_get_main_queue()) {
                    if (granted) beginNote() else onResult(Strings.micPermissionDenied)
                }
            }
        }
    }

    private fun beginNote() {
        if (noteRecording || closed) return
        notePath?.let(::deleteFile)
        notePath = null
        noteGeneration++
        noteTranscribing = false
        if (!noteRecorder.start()) {
            onResult(Strings.recordingStartFailed)
            return
        }
        noteRecording = true
        noteSeconds = 0
        noteStartedAt = NSProcessInfo.processInfo.systemUptime
        // ~16 Гц: живая волна под полем описания едет от громкости микрофона.
        noteTimer = NSTimer.scheduledTimerWithTimeInterval(NOTE_METER_INTERVAL, repeats = true) { _ ->
            val elapsed = NSProcessInfo.processInfo.systemUptime - noteStartedAt
            val seconds = elapsed.toInt()
            // Потолок прежней заметки: забытая запись не пишет звук бесконечно.
            if (elapsed >= NOTE_MAX_SECONDS) {
                endNote()
                return@scheduledTimerWithTimeInterval
            }
            if (seconds != noteSeconds) {
                noteSeconds = seconds
                refreshExtras()
            }
            if (!closed) controller.pushVoiceLevel(Strings.voiceRecording, noteRecorder.level(), formatRecordingTime(seconds))
        }
        refreshExtras()
        controller.pushVoiceLevel(Strings.voiceRecording, 0f, formatRecordingTime(0))
    }

    /** Стоп записи шторки; пустой файл (запись не пошла) выбрасывается. */
    private fun endNote() {
        if (!noteRecording) return
        noteTimer?.invalidate()
        noteTimer = null
        noteRecording = false
        if (!closed) controller.hideVoiceMeter()
        val path = noteRecorder.stop()
        notePath = path?.takeIf(::isNonEmptyFile)
        if (notePath == null) path?.let(::deleteFile)
        notePath?.let(::transcribeNote)
        refreshExtras()
    }

    /**
     * Текст записи — в поле описания, как на лендинге. Распознаёт десктоп/сервер (Whisper демона),
     * поэтому только при связи; запись всё равно уходит в отчёт звуком.
     */
    private fun transcribeNote(path: String) {
        if (!connectedNow()) return
        val generation = ++noteGeneration
        noteTranscribing = true
        scope.launch {
            val text = try {
                withContext(Dispatchers.IO) { VoiceTranscriber.transcribe(path) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            if (generation != noteGeneration || closed) return@launch
            noteTranscribing = false
            if (!text.isNullOrBlank()) controller.setReportText(appendTranscript(controller.reportText, text.trim()))
            refreshExtras()
        }
    }

    private fun discardNote() {
        noteTimer?.invalidate()
        noteTimer = null
        if (noteRecording) noteRecorder.cancel()
        if (noteRecording && !closed) controller.hideVoiceMeter()
        noteRecording = false
        noteGeneration++
        noteTranscribing = false
        notePath?.let(::deleteFile)
        notePath = null
    }

    // ── Отправка и закрытие ─────────────────────────────────────────────

    private fun send() {
        if (sending) return
        sending = true
        controller.setSending(true)
        endNote()
        val annotations = marks
        val checksSnapshot = checks
        val consentCategories = ConsentSelectionMapper.fromChecks(checksSnapshot).consentCategories
        // Клипы закрываются по отметкам шторки и упаковываются подряд.
        val finished = voice.finish(annotations)
        val description = annotationReportDescription(controller.reportText, annotations)
        val audio = notePath
        notePath = null
        // Не [scope] шторки: dispose() (скрытие оверлея посреди отправки) отменил бы сборку, и
        // отчёт, на который уже нажали «Отправить», пропал бы. Отправка доходит до конца сама.
        reportSendScope.launch(Dispatchers.IO) {
            var message: String? = null
            try {
                runCatching {
                    ReportPolicyResolver.saveOverrideIfChanged(
                        store = consentStore,
                        seedChecks = seedChecks,
                        currentChecks = checksSnapshot,
                    )
                }
                val result = IosReportSubmission.buildAndSubmit { temporary ->
                    IosReportSubmission.screenshotDraft(
                        temporary = temporary,
                        taskId = taskId,
                        config = config,
                        description = description,
                        consentCategories = consentCategories,
                        screenshotPath = screenshotPath,
                        image = image,
                        annotations = finished.annotations,
                        audioPath = audio,
                        voiceClipPaths = finished.clipPaths,
                    )
                }
                message = IosReportSubmission.messageFor(result)
            } finally {
                // Шторка закрывается в любом исходе, как прежде экран аннотации (уже закрытая
                // снаружи — только итог).
                withContext(NonCancellable + Dispatchers.Main) {
                    close(animated = true)
                    message?.let(onResult)
                }
            }
        }
    }

    /** «Записать видео»: этот отчёт бросается, запись ведёт пузырь (тап — стоп и шторка с видео). */
    private fun recordVideoInstead() {
        if (sending) return
        voice.release()
        discardNote()
        close(animated = true) { onRecordVideo() }
    }

    /** ✕ и свайп вниз: клипы и запись выбрасываются. */
    private fun discardAndClose() {
        voice.release()
        discardNote()
        finish()
    }

    /** Снаружи: скрытие оверлея / новый отчёт поверх. */
    fun dispose() {
        if (closed) return
        voice.release()
        discardNote()
        controller.presentingViewController?.dismissViewControllerAnimated(false, completion = null)
        finish()
    }

    private fun close(animated: Boolean, then: () -> Unit = {}) {
        if (closed) {
            then()
            return
        }
        val host = controller.presentingViewController
        if (host == null) {
            finish()
            then()
            return
        }
        host.dismissViewControllerAnimated(animated) {
            finish()
            then()
        }
    }

    private fun finish() {
        if (closed) return
        closed = true
        editor = null
        noteTimer?.invalidate()
        noteTimer = null
        scope.cancel()
        onClosed()
    }
}

/**
 * Шторка отчёта с видео (SNA-268) — двойник Android `RecorderActivity` в состоянии `Sheet`: первый
 * кадр, описание, «Отправить». Тап по кадру — просмотр с ключевыми моментами ([onOpenPreview]),
 * «Отправить» — черновик на десктопе и ревью ([onSend]); моменты возвращаются в [setMarkers].
 */
internal class VideoReportSheet(
    private val videoPath: String,
    private val links: SheetLinkActions,
    private val onOpenPreview: (markers: List<Long>, description: String) -> Unit,
    private val onSend: (markers: List<Long>, description: String) -> Unit,
    private val onClosed: () -> Unit,
) {
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private var markers: List<Long> = emptyList()
    private var closed = false
    private val frame: UIImage = videoFrame(videoPath) ?: placeholderFrame()

    val controller: ReportSheetController = ReportSheetController(
        preview = frame,
        strings = sdkSheetStrings(video = true),
        onMarkUp = { onOpenPreview(markers, controller.reportText) },
        onSend = { description -> onSend(markers, description) },
        onDismissed = ::finish,
        extras = extras(),
        previewIsVideo = true,
        theme = SnapbugDebugFeedbackIos.resolvedSheetTheme(),
    )

    init {
        scope.watchSheetState { if (!closed) controller.setExtras(extras()) }
    }

    private fun extras(): ReportSheetExtras = ReportSheetExtras(
        closeDescription = Strings.menuClose,
        shake = shakeSlot { if (!closed) controller.setExtras(extras()) },
        links = sheetLinkList(links, connectedNow(), FlowDecisions.pending.value.size),
        videoAttached = Strings.sheetVideoAttached,
    )

    fun setMarkers(value: List<Long>) {
        markers = value
        controller.setPreview(frame, value.size)
    }

    /** Описание, правленое на экране видео, — обратно в поле шторки. */
    fun setDescription(value: String) {
        controller.setReportText(value)
    }

    /** Экран видео закрыт (отправлено или брошено) — шторка уходит вместе с ним. */
    fun dispose() {
        if (closed) return
        controller.presentingViewController?.dismissViewControllerAnimated(false, completion = null)
        finish()
    }

    private fun finish() {
        if (closed) return
        closed = true
        scope.cancel()
        onClosed()
    }
}

/** Скриншот с вшитыми отметками — для миниатюры шторки. */
private fun renderedImage(path: String, annotations: List<Annotation>): UIImage? {
    val data = NSFileManager.defaultManager.contentsAtPath(path) ?: return null
    val bytes = ByteArray(data.length.toInt())
    if (bytes.isEmpty()) return null
    bytes.usePinned { platform.posix.memcpy(it.addressOf(0), data.bytes, data.length) }
    val rendered = renderAnnotations(bytes, annotations) ?: return null
    val out = rendered.usePinned { NSData.create(bytes = it.addressOf(0), length = rendered.size.toULong()) }
    return UIImage.imageWithData(out)
}

/** Первый кадр видео для миниатюры; не вышел — `null`. */
private fun videoFrame(path: String): UIImage? = runCatching {
    val asset = AVURLAsset(uRL = NSURL.fileURLWithPath(path), options = null)
    val generator = AVAssetImageGenerator(asset = asset).apply {
        appliesPreferredTrackTransform = true
        maximumSize = CGSizeMake(400.0, 800.0)
    }
    val image = generator.copyCGImageAtTime(CMTimeMake(0, 600), actualTime = null, error = null) ?: return@runCatching null
    UIImage.imageWithCGImage(image).also { CGImageRelease(image) }
}.getOrNull()

/** Графитовая заглушка 9:16, когда кадр не достать. */
private fun placeholderFrame(): UIImage =
    UIGraphicsImageRenderer(size = CGSizeMake(90.0, 160.0)).imageWithActions { context ->
        SnapbugInk.colorWithAlphaComponent(0.2).setFill()
        context?.fillRect(CGRectMake(0.0, 0.0, 90.0, 160.0))
    }

private fun deleteFile(path: String) {
    NSFileManager.defaultManager.removeItemAtPath(path, null)
}

private fun isNonEmptyFile(path: String): Boolean {
    val attrs = NSFileManager.defaultManager.attributesOfItemAtPath(path, null) ?: return false
    return ((attrs[platform.Foundation.NSFileSize] as? platform.Foundation.NSNumber)?.longLongValue ?: 0L) > 0L
}

/** Потолок записи из шторки — тот же, что был у голосовой заметки пузыря. */
private const val NOTE_MAX_SECONDS = 5 * 60.0
private const val NOTE_METER_INTERVAL = 0.06

/**
 * Цвета редактора разметки (SNA-272) — ровно как на Android: графит общего экрана с акцентом темы
 * шторки хоста (`editorColors()`); без своего акцента — [io.snapbug.annotation.AnnotationColorScheme.dark].
 */
private fun sheetEditorColors(): AnnotationColorScheme = SnapbugDebugFeedbackIos.resolvedSheetTheme().editorColors()
