@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package io.snapbug.sdk.debugfeedback.internal

import io.snapbug.reportpackage.ReportSource
import io.snapbug.sdk.debugfeedback.consent.IosConsent
import io.snapbug.sdk.debugfeedback.reports.ReportDraftFactory
import kotlinx.io.files.Path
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
import io.snapbug.sdk.debugfeedback.reports.IosReportSubmission
import io.snapbug.sdk.debugfeedback.reports.reportSendScope
import io.snapbug.sdk.debugfeedback.reports.reportProjectChoice
import io.snapbug.sdk.debugfeedback.reports.resetReportChoices
import io.snapbug.sdk.debugfeedback.reports.reportRunChoice
import io.snapbug.sdk.debugfeedback.reports.reportTypeChoice
import io.snapbug.sdk.debugfeedback.runoptions.RunOptionsPresenter
import io.snapbug.sdk.debugfeedback.runoptions.watchRunOptions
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
import platform.AVFoundation.AVAssetImageGenerator
import platform.AVFoundation.AVURLAsset
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.CoreMedia.CMTimeMake
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIImage
import platform.UIKit.UIModalPresentationFullScreen
import platform.UIKit.UIViewController

/**
 * Links and the shake toggle of the full-SDK sheet on iOS, the twin of Android
 * `rememberSdkSheetExtras`: "Tasks" (with a count of decisions waiting for a human), "Ask AI" when
 * connected to the desktop, "Connect" when not. Links open SDK screens on top of the sheet (windows
 * one level higher); after closing them the user sees the sheet with the same text.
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

/** The host may disable shake (config, no accelerometer); then there is no toggle either. */
private fun shakeSlot(onToggled: () -> Unit): ReportSheetShake? {
    val shake = SnapbugDebugFeedbackIos.shakeController()
    if (!shake.isAvailable()) return null
    return ReportSheetShake(Strings.sheetShake, shake.isToggleEnabled()) { on ->
        shake.setToggleEnabled(on)
        onToggled()
    }
}

/**
 * While the sheet is open, the desktop connection and the "Tasks" count are live: [refresh] on every change.
 */
private fun CoroutineScope.watchSheetState(refresh: () -> Unit): Job = launch {
    val connection = runCatching { Snapbug.instance?.connectionState }.getOrNull() ?: MutableStateFlow(null)
    val lobby = runCatching { Snapbug.instance?.lobbyPresence }.getOrNull() ?: MutableStateFlow(null)
    combine(connection, FlowDecisions.pending, lobby) { _, _, _ -> Unit }.collect { refresh() }
}

/**
 * The sheet's live waveform follows the microphone level while [note] records; the mic slot
 * ([refresh]) is rebuilt when what it shows changes.
 */
private fun CoroutineScope.watchSheetMic(
    note: DictationController,
    controller: ReportSheetController,
    isClosed: () -> Boolean,
    refresh: () -> Unit,
): Job = launch {
    var last: DictationUi? = null
    note.state.collect { s ->
        if (isClosed()) return@collect
        if (s.recording) {
            controller.pushVoiceLevel(Strings.voiceRecording, s.level, formatRecordingTime(s.seconds))
        } else if (last?.recording == true) {
            controller.hideVoiceMeter()
        }
        val prev = last
        if (prev == null || prev.recording != s.recording || prev.transcribing != s.transcribing ||
            prev.seconds != s.seconds || (prev.audioPath == null) != (s.audioPath == null)
        ) {
            refresh()
        }
        last = s
    }
}

/** The sheet's mic slot for [s]; "Audio 0:12" only while a recording is attached. */
private fun sheetMic(s: DictationUi, onClick: () -> Unit): ReportSheetMic = ReportSheetMic(
    recording = s.recording,
    attachedLabel = if (s.transcribing && !s.recording) {
        Strings.sheetTranscribing
    } else if (s.recording || s.audioPath != null) {
        Strings.audioAttached(formatRecordingTime(if (s.recording) s.seconds else s.audioSeconds))
    } else {
        null
    },
    startDescription = Strings.a11yRecordVoice,
    stopDescription = Strings.a11yStopVoice,
    onClick = onClick,
)

/**
 * Full-SDK report sheet with a screenshot on iOS, the twin of Android `AnnotationActivity`:
 * the shared UIKit sheet from `:annotation` [ReportSheetController] + full-SDK slots. Tapping the thumbnail
 * opens the markup editor ([AnnotationViewController] in [SheetEditing] mode: "Done" returns
 * the marks here, ✕ cancels the edit). Marks, per-mark voice, choosing report data and the sheet's
 * microphone recording live here.
 *
 * "Send": consent (seed from storage, edits in the
 * "Report data" sheet, local override), per-mark clips, description with arrow comments,
 * [IosReportSubmission.screenshotDraft]; the microphone recording goes out as the report audio.
 */
internal class ScreenshotReportSheet(
    private val taskId: String,
    private val screenshotPath: String,
    private val image: UIImage,
    private val config: DebugFeedbackConfig,
    private val links: SheetLinkActions,
    private val onAskAiWithScreenshot: (path: String) -> Unit,
    private val onRecordVideo: () -> Unit,
    /** Sheet closed (any outcome): the host removes its window and brings the bubble back. */
    private val onClosed: () -> Unit,
    private val onResult: (String) -> Unit,
) {
    init {
        // The sheet is created as it opens: no type/project left by another screen rides along.
        resetReportChoices()
    }

    private val scope = CoroutineScope(Dispatchers.Main + Job())
    /** "More options": built after [resetReportChoices], so it starts from this report's defaults. */
    private val runOptions = RunOptionsPresenter()
    private val consentStore = createConsentStore()
    private val seedChecks: Map<ReportDataCategory, Boolean> =
        ConsentSelectionMapper.toChecks(ReportPolicyResolver.resolveSeed(consentStore))
    private var checks: Map<ReportDataCategory, Boolean> = seedChecks
    private var marks: List<Annotation> = emptyList()
    private val voice = AnnotationVoice()
    private var editor: UIViewController? = null
    private var sending = false
    private var closed = false

    /** Sheet mic: the recording goes out as the report audio, its text into the description. */
    private val note = sdkDictationController(
        scope = scope,
        recorder = IosDictationRecorder(),
        read = { controller.reportText },
        write = { text -> if (!closed) controller.setReportText(text) },
        keepAudio = true,
        onStartFailed = { onResult(Strings.recordingStartFailed) },
    )

    /**
     * Links open SDK screens on top of the sheet: the sheet's microphone recording is stopped
     * first (and stays in the draft), otherwise it would keep recording under "Tasks" until the cap.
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
        scope.watchRunOptions(runOptions) { refreshExtras() }
        scope.watchSheetMic(note, controller, isClosed = { closed }, refresh = ::refreshExtras)
    }

    private fun extras(): ReportSheetExtras = ReportSheetExtras(
        closeDescription = Strings.menuClose,
        recordVideo = ReportSheetRecordVideo(Strings.sheetRecordVideo) { recordVideoInstead() },
        mic = sheetMic(note.state.value) { if (note.isRecording) endNote() else startNote() },
        shake = shakeSlot(::refreshExtras),
        links = sheetLinkList(linksStoppingNote, connectedNow(), FlowDecisions.pending.value.size),
        runOptions = runOptions.model.value,
    )

    private fun refreshExtras() {
        if (!closed) controller.setExtras(extras())
    }

    private fun openEditor() {
        if (sending || closed || editor != null) return
        endNote()
        // ✕ also rolls back voice: this edit's clips do not go into the report, same as its marks.
        val beforeEdit = voice.checkpoint()
        val opened = AnnotationViewController(
            screenshotImage = image,
            initialChecks = checks,
            onSend = { _, _, _, _, _, _ -> },
            // ✕ cancels the edit: marks and clips stay as they were before it.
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
            // Video instead of a screenshot: the same "Record video" button as on the sheet.
            onRecordVideo = { recordVideoInstead() },
        )
        // Editor callbacks refer to the sheet, not to the editor itself: the only reference to it is
        // this field, cleared on close (otherwise the editor would retain itself through ObjC).
        editor = opened
        opened.modalPresentationStyle = UIModalPresentationFullScreen
        controller.presentViewController(opened, animated = true, completion = null)
    }

    private fun closeEditor() {
        // Voice counts the sheet's marks again, not the editor's.
        voice.currentAnnotations = { marks }
        voice.onRecordingChanged = null
        // Done and ✕ both end here: "Idea" picked in the editor (written at once) rules out "Quick"/"Don't verify".
        runOptions.onTypeChanged()
        val opened = editor ?: return
        editor = null
        opened.dismissViewControllerAnimated(true, completion = null)
    }

    /** Thumbnail with marks, drawn at the screenshot size, as in the report. */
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

    /** A new recording replaces the previous one. No permission: we ask; denied: a hint. */
    private fun startNote() {
        if (note.isRecording || sending) return
        withMicPermission(onGranted = ::beginNote, onDenied = { onResult(Strings.micPermissionDenied) })
    }

    private fun beginNote() {
        if (note.isRecording || closed) return
        note.start()
    }

    /** Stops the sheet recording; an empty file (recording never started) is discarded. */
    private fun endNote() = note.stop()

    private fun discardNote() = note.discard()

    private fun send() {
        if (sending) return
        sending = true
        controller.setSending(true)
        // Text dictated live so far goes out even though its final is not in yet.
        note.stopKeepingShownText()
        val annotations = marks
        val checksSnapshot = checks
        val consentCategories = ConsentSelectionMapper.fromChecks(checksSnapshot).consentCategories
        // Clips are closed by the sheet's marks and packed in sequence.
        val finished = voice.finish(annotations)
        val description = annotationReportDescription(controller.reportText, annotations)
        val audio = note.takeAudio()
        // One reading at the tap: the draft and the confirmation describe the same choice.
        val type = reportTypeChoice.take()
        val run = reportRunChoice.take()
        val projectId = reportProjectChoice.take()?.id
        val verifyOff = RunOptionsPresenter.verifyOff(run, type, runOptions.availability)
        // Not the sheet's [scope]: dispose() (hiding the overlay mid-send) would cancel the build, and
        // a report the user already pressed "Send" on would be lost. Sending runs to completion on its own.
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
                        reportType = type,
                        projectId = projectId,
                        runOptions = run,
                    )
                }
                message = IosReportSubmission.messageFor(result, run, verifyOff)
            } finally {
                // The sheet closes in any outcome (if it was already closed from outside, only the outcome
                // is shown).
                withContext(NonCancellable + Dispatchers.Main) {
                    close(animated = true)
                    message?.let(onResult)
                }
            }
        }
    }

    /** "Record video": this report is dropped, the bubble records (tap stops and shows the sheet with the video). */
    private fun recordVideoInstead() {
        if (sending) return
        voice.release()
        discardNote()
        close(animated = true) { onRecordVideo() }
    }

    /** ✕ and swipe down: clips and the recording are discarded. */
    private fun discardAndClose() {
        voice.release()
        discardNote()
        finish()
    }

    /** From outside: overlay hidden / a new report on top. */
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
        scope.cancel()
        onClosed()
    }
}

/**
 * Video report sheet, the twin of Android `RecorderActivity` in the `Sheet` state: first
 * frame, description, "Send". Send packs the whole video; the desktop cuts it into frames by the
 * voice track, so the phone does no frame work.
 */
internal class VideoReportSheet(
    private val videoPath: String,
    private val links: SheetLinkActions,
    private val onClosed: () -> Unit,
    private val onResult: (String) -> Unit,
) {
    init {
        // The sheet is created as it opens: no type/project left by another screen rides along.
        resetReportChoices()
    }

    private val scope = CoroutineScope(Dispatchers.Main + Job())
    /** "More options": built after [resetReportChoices], so it starts from this report's defaults. */
    private val runOptions = RunOptionsPresenter()
    private var closed = false
    private var sending = false

    /** Description mic: only the text is kept, the video carries its own sound. */
    private val note = sdkDictationController(
        scope = scope,
        recorder = IosDictationRecorder(),
        read = { controller.reportText },
        write = { text -> if (!closed) controller.setReportText(text) },
        onStartFailed = { onResult(Strings.recordingStartFailed) },
        onNoText = { failure -> if (!closed) onResult(failure ?: Strings.transcriptionFailed) },
    )

    val controller: ReportSheetController = ReportSheetController(
        preview = videoFrame(videoPath) ?: placeholderFrame(),
        strings = sdkSheetStrings(video = true),
        onMarkUp = null,
        onSend = ::send,
        onDismissed = ::finish,
        extras = extras(),
        previewIsVideo = true,
        theme = SnapbugDebugFeedbackIos.resolvedSheetTheme(),
    )

    init {
        scope.watchSheetState { refreshExtras() }
        scope.watchRunOptions(runOptions) { refreshExtras() }
        scope.watchSheetMic(note, controller, isClosed = { closed }, refresh = ::refreshExtras)
    }

    private fun refreshExtras() {
        if (!closed) controller.setExtras(extras())
    }

    private fun extras(): ReportSheetExtras = ReportSheetExtras(
        closeDescription = Strings.menuClose,
        // The text comes from the desktop: no mic without a connection (unless a recording is under way).
        mic = note.state.value.takeIf { connectedNow() || it.recording || it.transcribing }?.let { s ->
            sheetMic(s, ::toggleNote)
        },
        shake = shakeSlot(::refreshExtras),
        links = sheetLinkList(links, connectedNow(), FlowDecisions.pending.value.size),
        videoAttached = Strings.sheetVideoAttached,
        runOptions = runOptions.model.value,
    )

    private fun toggleNote() {
        if (note.isRecording) {
            note.stop()
            return
        }
        if (sending) return
        withMicPermission(onGranted = { if (!closed) note.start() }, onDenied = { onResult(Strings.micPermissionDenied) })
    }

    private fun send(@Suppress("UNUSED_PARAMETER") typed: String) {
        if (sending) return
        sending = true
        controller.setSending(true)
        // Text dictated live so far goes out even though its final is not in yet.
        note.stopKeepingShownText()
        val description = controller.reportText
        val config = SnapbugDebugFeedbackIos.currentConfig()
        // One reading at the tap: the draft and the confirmation describe the same choice.
        val type = reportTypeChoice.take()
        val run = reportRunChoice.take()
        val projectId = reportProjectChoice.take()?.id
        val verifyOff = RunOptionsPresenter.verifyOff(run, type, runOptions.availability)
        // Not the sheet's [scope]: hiding the overlay mid-send must not lose a report already sent.
        reportSendScope.launch(Dispatchers.IO) {
            var message: String? = null
            try {
                val result = IosReportSubmission.buildAndSubmit { temporary ->
                    temporary.add(videoPath)
                    val reportId = IosReportSubmission.reportIdFor(generateTaskId())
                    val consentCategories = IosConsent.resolveCategories()
                    val extraFiles = IosConsent.collect(reportId, consentCategories)
                    extraFiles.forEach { temporary.add(it.localPath) }
                    ReportDraftFactory.draft(
                        reportId = reportId,
                        source = ReportSource.IOS_SDK,
                        config = config,
                        description = description,
                        consentCategories = consentCategories,
                        video = Path(videoPath),
                        extraFiles = extraFiles,
                        temporaryFiles = temporary.toList(),
                        reportType = { type },
                        projectId = { projectId },
                        runOptions = { run },
                    )
                }
                message = IosReportSubmission.messageFor(result, run, verifyOff)
            } finally {
                withContext(NonCancellable + Dispatchers.Main) {
                    dispose()
                    message?.let(onResult)
                }
            }
        }
    }

    /** From outside (overlay hidden, a new report on top) or after sending: the sheet goes away. */
    fun dispose() {
        if (closed) return
        controller.presentingViewController?.dismissViewControllerAnimated(true, completion = null)
        finish()
    }

    private fun finish() {
        if (closed) return
        note.discard()
        closed = true
        scope.cancel()
        onClosed()
    }
}

/** Screenshot with baked-in marks, for the sheet thumbnail. */
private fun renderedImage(path: String, annotations: List<Annotation>): UIImage? {
    val data = NSFileManager.defaultManager.contentsAtPath(path) ?: return null
    val bytes = ByteArray(data.length.toInt())
    if (bytes.isEmpty()) return null
    bytes.usePinned { platform.posix.memcpy(it.addressOf(0), data.bytes, data.length) }
    val rendered = renderAnnotations(bytes, annotations) ?: return null
    val out = rendered.usePinned { NSData.create(bytes = it.addressOf(0), length = rendered.size.toULong()) }
    return UIImage.imageWithData(out)
}

/** First video frame for the thumbnail; `null` if it could not be taken. */
private fun videoFrame(path: String): UIImage? = runCatching {
    val asset = AVURLAsset(uRL = NSURL.fileURLWithPath(path), options = null)
    val generator = AVAssetImageGenerator(asset = asset).apply {
        appliesPreferredTrackTransform = true
        maximumSize = CGSizeMake(400.0, 800.0)
    }
    val image = generator.copyCGImageAtTime(CMTimeMake(0, 600), actualTime = null, error = null) ?: return@runCatching null
    UIImage.imageWithCGImage(image).also { CGImageRelease(image) }
}.getOrNull()

private fun placeholderFrame(): UIImage =
    UIGraphicsImageRenderer(size = CGSizeMake(90.0, 160.0)).imageWithActions { context ->
        SnapbugInk.colorWithAlphaComponent(0.2).setFill()
        context?.fillRect(CGRectMake(0.0, 0.0, 90.0, 160.0))
    }

/**
 * Markup editor colors, exactly as on Android: graphite shared screen with the accent of the host
 * sheet's theme (`editorColors()`); without its own accent, [io.snapbug.annotation.AnnotationColorScheme.dark].
 */
private fun sheetEditorColors(): AnnotationColorScheme = SnapbugDebugFeedbackIos.resolvedSheetTheme().editorColors()
