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
import io.snapbug.sdk.debugfeedback.platform.IosAudioRecorder
import io.snapbug.sdk.debugfeedback.reports.IosReportSubmission
import io.snapbug.sdk.debugfeedback.reports.reportSendScope
import io.snapbug.sdk.debugfeedback.reports.reportProjectChoice
import io.snapbug.sdk.debugfeedback.reports.resetReportChoices
import io.snapbug.sdk.debugfeedback.reports.reportTypeChoice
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
    private val consentStore = createConsentStore()
    private val seedChecks: Map<ReportDataCategory, Boolean> =
        ConsentSelectionMapper.toChecks(ReportPolicyResolver.resolveSeed(consentStore))
    private var checks: Map<ReportDataCategory, Boolean> = seedChecks
    private var marks: List<Annotation> = emptyList()
    private val voice = AnnotationVoice()
    private var editor: UIViewController? = null
    private var sending = false
    private var closed = false

    private val noteRecorder = IosAudioRecorder()
    private var noteRecording = false
    private var noteStartedAt = 0.0
    private var noteSeconds = 0
    private var noteTimer: NSTimer? = null
    private var notePath: String? = null
    /** The desktop transcribes the sheet recording; the text goes into the description ([transcribeNote]). */
    private var noteTranscribing = false
    /** Bumped on every new/discarded recording: late text from an old recording is not inserted. */
    private var noteGeneration = 0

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
        // ~16 Hz: the live waveform under the description field follows the microphone level.
        noteTimer = NSTimer.scheduledTimerWithTimeInterval(NOTE_METER_INTERVAL, repeats = true) { _ ->
            val elapsed = NSProcessInfo.processInfo.systemUptime - noteStartedAt
            val seconds = elapsed.toInt()
            // Cap: a forgotten recording does not record audio forever.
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

    /** Stops the sheet recording; an empty file (recording never started) is discarded. */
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
     * The recording's text goes into the description field. The desktop transcribes it, so this
     * works only when connected; the recording is sent as audio anyway.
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

    private fun send() {
        if (sending) return
        sending = true
        controller.setSending(true)
        endNote()
        val annotations = marks
        val checksSnapshot = checks
        val consentCategories = ConsentSelectionMapper.fromChecks(checksSnapshot).consentCategories
        // Clips are closed by the sheet's marks and packed in sequence.
        val finished = voice.finish(annotations)
        val description = annotationReportDescription(controller.reportText, annotations)
        val audio = notePath
        notePath = null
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
                        reportType = reportTypeChoice.take(),
                        projectId = reportProjectChoice.take()?.id,
                    )
                }
                message = IosReportSubmission.messageFor(result)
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
        noteTimer?.invalidate()
        noteTimer = null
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
    private var closed = false
    private var sending = false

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
        scope.watchSheetState { if (!closed) controller.setExtras(extras()) }
    }

    private fun extras(): ReportSheetExtras = ReportSheetExtras(
        closeDescription = Strings.menuClose,
        shake = shakeSlot { if (!closed) controller.setExtras(extras()) },
        links = sheetLinkList(links, connectedNow(), FlowDecisions.pending.value.size),
        videoAttached = Strings.sheetVideoAttached,
    )

    private fun send(description: String) {
        if (sending) return
        sending = true
        controller.setSending(true)
        val config = SnapbugDebugFeedbackIos.currentConfig()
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
                        reportType = { reportTypeChoice.take() },
                        projectId = { reportProjectChoice.take()?.id },
                    )
                }
                message = IosReportSubmission.messageFor(result)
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

private fun deleteFile(path: String) {
    NSFileManager.defaultManager.removeItemAtPath(path, null)
}

private fun isNonEmptyFile(path: String): Boolean {
    val attrs = NSFileManager.defaultManager.attributesOfItemAtPath(path, null) ?: return false
    return ((attrs[platform.Foundation.NSFileSize] as? platform.Foundation.NSNumber)?.longLongValue ?: 0L) > 0L
}

/** Cap on a sheet recording. */
private const val NOTE_MAX_SECONDS = 5 * 60.0
private const val NOTE_METER_INTERVAL = 0.06

/**
 * Markup editor colors, exactly as on Android: graphite shared screen with the accent of the host
 * sheet's theme (`editorColors()`); without its own accent, [io.snapbug.annotation.AnnotationColorScheme.dark].
 */
private fun sheetEditorColors(): AnnotationColorScheme = SnapbugDebugFeedbackIos.resolvedSheetTheme().editorColors()
