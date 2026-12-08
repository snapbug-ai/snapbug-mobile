@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlinx.cinterop.BetaInteropApi::class,
    kotlin.experimental.ExperimentalObjCRefinement::class,
)

package io.snapbug.sdk.debugfeedback.video

import io.snapbug.annotation.Annotation
import io.snapbug.sdk.debugfeedback.annotation.renderAnnotationsOnImage
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackIos
import io.snapbug.sdk.debugfeedback.consent.IosConsent
import io.snapbug.sdk.debugfeedback.internal.AnnotationViewController
import io.snapbug.reportpackage.ManifestAnnotation
import io.snapbug.reportpackage.ReportSource
import io.snapbug.sdk.debugfeedback.reports.DraftScreenshot
import io.snapbug.sdk.debugfeedback.reports.IosReportSubmission
import io.snapbug.sdk.debugfeedback.reports.ReportDraftFactory
import kotlinx.io.files.Path
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.internal.generateTaskId
import io.snapbug.sdk.debugfeedback.internal.logError
import io.snapbug.sdk.debugfeedback.internal.logWarning
import io.snapbug.sdk.debugfeedback.recorder.SnapbugOwnedWindows
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import io.snapbug.sdk.utils.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerLayer
import platform.AVFoundation.AVPlayerTimeControlStatusPlaying
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.duration
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.timeControlStatus
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.CoreMedia.CMTimeMake
import platform.CoreMedia.CMTimeGetSeconds
import platform.Foundation.NSFileManager
import platform.Foundation.NSData
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSTimer
import platform.Foundation.NSURL
import platform.UIKit.*
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.roundToLong

private val AccentColor = UIColor(red = 1.0, green = 0.341, blue = 0.133, alpha = 1.0) // #FF5722
private val BackgroundColor = UIColor(red = 0.051, green = 0.067, blue = 0.09, alpha = 1.0) // #0D1117
private val MutedTextColor = UIColor(red = 0.545, green = 0.58, blue = 0.62, alpha = 1.0) // #8B949E

/**
 * Full-screen view controller managing the video feedback flow:
 *
 * 1. **Preview** — play recorded video, mark key moments
 * 2. **Uploading** — upload to Desktop for transcription + frame extraction
 * 3. **Review** — edit transcript, add description, select frames
 * 4. **Sending** — сборка пакета `.snapbug` через [IosReportSubmission]; отправит очередь
 *
 * Mirrors the flow of Android's `RecorderActivity`. Since SNA-268 it is opened from the video
 * report sheet: a tap on the frame opens Preview ([onBack] returns the moments to the sheet),
 * Send opens it straight into the draft ([startPreparing]) with the sheet's description.
 */
internal class VideoFlowViewController(
    private val videoFilePath: String,
    private val onDismiss: () -> Unit,
    /** Локализованный итог сборки отчёта для пользователя; вызывается на главном потоке до [onDismiss]. */
    private val onReportResult: (String) -> Unit = {},
    /** Моменты, уже отмеченные из шторки. */
    initialMarkers: List<Long> = emptyList(),
    /** Описание из шторки: им заполнено поле «Описание» на ревью. */
    initialDescription: String = "",
    /** Сразу «Подготовить» (Send шторки), без экрана просмотра. */
    private val startPreparing: Boolean = false,
    /**
     * «Отмена» экрана, открытого из шторки (просмотр или черновик после «Отправить»): назад к
     * ней с моментами и описанием, отчёт не бросается. `null` — «Отмена» бросает отчёт.
     */
    private val onBack: ((markers: List<Long>, description: String) -> Unit)? = null,
) : UIViewController(nibName = null, bundle = null) {

    private sealed interface State {
        data object Preview : State
        data class Uploading(val message: String) : State
        data object Review : State
        data class Sending(val message: String) : State
    }

    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private val draftClient = DraftApiClientIos()

    private var state: State = State.Preview
    private val markers = initialMarkers.toMutableList()
    private var feedbackDescription = initialDescription
    private var transcript = ""
    private var draftId: String? = null
    private val frameRefs = mutableListOf<FrameRefIos>()

    /**
     * PNG кадров, записанные при разметке (`snapbug-debug-feedback/frames/<frameId>.png`).
     * Нужны только на время отрисовки превью; удаляет их сборка отчёта (временные файлы
     * черновика) или закрытие экрана без отправки. Только главный поток.
     */
    private val annotatedFramePaths = mutableSetOf<String>()
    private var annotationWindow: UIWindow? = null

    // Player
    private var player: AVPlayer? = null
    private var playerLayer: AVPlayerLayer? = null
    private var positionTimer: NSTimer? = null
    private var currentPositionMs: Long = 0
    private var totalDurationMs: Long = 0

    // UI refs for Preview
    private var timeLabel: UILabel? = null
    private var markersStack: UIStackView? = null
    private var markCountLabel: UILabel? = null

    // UI ref for Review: «Отмена» уносит в шторку и недосланное описание.
    private var descriptionField: UITextField? = null

    /** Экран убран ([cleanup]): отложенный старт подготовки уже не нужен. */
    private var disposed = false

    // Tag-based button actions (same pattern as AnnotationViewController)
    private val buttonActions = mutableMapOf<Long, () -> Unit>()
    private var nextTag = 500L

    override fun viewDidLoad() {
        super.viewDidLoad()
        logWarning(VIDEO_FLOW_TAG, "viewDidLoad, videoFilePath=$videoFilePath")
        view.backgroundColor = BackgroundColor
        if (startPreparing) {
            // Не изнутри viewDidLoad: он идёт, пока хост ещё ставит окно (`rootViewController =`),
            // и onDismiss() пропавшего файла пришёл бы раньше, чем хост запомнил окно, — оно
            // осталось бы чёрным ключевым окном поверх приложения. Следующий оборот главной
            // очереди — уже после показа.
            transitionTo(State.Uploading(Strings.processingVideo))
            dispatch_async(dispatch_get_main_queue()) { if (!disposed) prepareDraft() }
        } else {
            rebuildUI()
        }
    }

    override fun viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        val bounds = playerLayer?.superlayer?.bounds ?: CGRectMake(0.0, 0.0, 0.0, 0.0)
        playerLayer?.frame = bounds
    }

    override fun viewWillDisappear(animated: Boolean) {
        super.viewWillDisappear(animated)
        if (isBeingDismissed() || isMovingFromParentViewController()) {
            cleanup()
        }
    }

    private fun cleanup() {
        logWarning(VIDEO_FLOW_TAG, "cleanup")
        disposed = true
        positionTimer?.invalidate()
        positionTimer = null
        player?.pause()
        scope.cancel()
    }

    /**
     * Внешний teardown, парный `AskAiViewController.dispose()`: его зовёт
     * `OverlayWindow.dismissVideoFlow()`.
     *
     * Своими силами этот контроллер не убирается никогда: [viewWillDisappear] с
     * `isBeingDismissed() == true` у КОРНЕВОГО контроллера окна не приходит, окно
     * просто прячут и обнуляют. Без [dispose] полноэкранное окно покадровой
     * аннотации (`UIWindowLevelAlert + 300`) переживало и `stop()`, и
     * `updateConfig(enabled = false)`: оставалось на экране поверх приложения хоста,
     * оставалось ключевым и оставалось в [SnapbugOwnedWindows] до конца процесса —
     * то есть при выключенном Snapbug его окно продолжало закрывать хост.
     *
     * Идемпотентен и безопасен, когда покадровую аннотацию вообще не открывали:
     * [dismissFrameAnnotation] полностью null-safe, [cleanup] переживает повторный
     * вызов (`NSTimer.invalidate` и `scope.cancel()` идемпотентны).
     */
    internal fun dispose() {
        dismissFrameAnnotation()
        cleanup()
    }

    // ── State machine ───────────────────────────────────────────────────

    private fun transitionTo(newState: State) {
        logWarning(VIDEO_FLOW_TAG, "transitionTo $newState")
        state = newState
        rebuildUI()
    }

    private fun rebuildUI() {
        logWarning(VIDEO_FLOW_TAG, "rebuildUI state=$state")
        // Tear down
        positionTimer?.invalidate()
        positionTimer = null
        view.subviews.forEach { (it as? UIView)?.removeFromSuperview() }
        buttonActions.clear()
        nextTag = 500L
        playerLayer?.removeFromSuperlayer()
        playerLayer = null
        timeLabel = null
        markersStack = null
        markCountLabel = null
        descriptionField = null

        when (val s = state) {
            State.Preview -> buildPreviewUI()
            is State.Uploading -> buildLoadingUI(s.message)
            State.Review -> buildReviewUI()
            is State.Sending -> buildLoadingUI(s.message)
        }
    }

    // ── Preview ─────────────────────────────────────────────────────────

    private fun buildPreviewUI() {
        logWarning(VIDEO_FLOW_TAG, "buildPreviewUI fileExists=${NSFileManager.defaultManager.fileExistsAtPath(videoFilePath)}")
        val vw = view.bounds.useContents { size.width }
        val vh = view.bounds.useContents { size.height }
        val safeTop = 60.0
        val safeBottom = 34.0

        // Cancel button
        val cancelBtn = makeButton(Strings.cancel, x = 8.0, y = safeTop) {
            val back = onBack
            if (back != null) {
                player?.pause()
                back(markers.toList(), feedbackDescription)
            } else {
                onDismiss()
            }
        }
        cancelBtn.setTitleColor(MutedTextColor, forState = UIControlStateNormal)
        view.addSubview(cancelBtn)

        // Header label
        markCountLabel = UILabel(frame = CGRectMake(vw - 250.0, safeTop, 240.0, 40.0)).apply {
            text = Strings.markMoments(markers.size, MAX_MARKERS)
            textColor = UIColor.whiteColor
            font = UIFont.boldSystemFontOfSize(15.0)
            textAlignment = NSTextAlignmentRight
        }
        view.addSubview(markCountLabel!!)

        // Video player area
        val playerTop = safeTop + 50.0
        val playerHeight = (vw * 16.0 / 9.0).coerceAtMost(vh * 0.45)
        val playerContainer = UIView(frame = CGRectMake(0.0, playerTop, vw, playerHeight)).apply {
            backgroundColor = UIColor.blackColor
        }
        view.addSubview(playerContainer)

        val avPlayer = AVPlayer(uRL = NSURL.fileURLWithPath(videoFilePath))
        player = avPlayer
        val layer = AVPlayerLayer.playerLayerWithPlayer(avPlayer)
        layer.frame = playerContainer.bounds
        layer.setVideoGravity(platform.AVFoundation.AVLayerVideoGravityResizeAspect)
        playerContainer.layer.addSublayer(layer)
        playerLayer = layer

        // Controls row
        val controlsY = playerTop + playerHeight + 8.0

        val playBtn = makeButton(Strings.play, x = 12.0, y = controlsY) {
            val p = player ?: return@makeButton
            if (p.timeControlStatus == AVPlayerTimeControlStatusPlaying) {
                p.pause()
            } else {
                p.play()
            }
        }
        view.addSubview(playBtn)

        timeLabel = UILabel(frame = CGRectMake(80.0, controlsY, 150.0, 40.0)).apply {
            text = "00:00.0 / 00:00.0"
            textColor = MutedTextColor
            font = UIFont.monospacedDigitSystemFontOfSize(13.0, weight = UIFontWeightRegular)
        }
        view.addSubview(timeLabel!!)

        val markBtn = makeButton(Strings.mark, x = vw - 90.0, y = controlsY) { addMarkerAtCurrentPosition() }
        markBtn.backgroundColor = AccentColor
        view.addSubview(markBtn)

        // Markers list (scrollable stack)
        val markersY = controlsY + 50.0
        val markersHeight = vh - markersY - 80.0 - safeBottom
        val scrollView = UIScrollView(frame = CGRectMake(12.0, markersY, vw - 24.0, markersHeight))
        view.addSubview(scrollView)

        val stack = UIStackView(frame = CGRectMake(0.0, 0.0, vw - 24.0, 0.0)).apply {
            axis = UILayoutConstraintAxisVertical
            spacing = 4.0
        }
        scrollView.addSubview(stack)
        markersStack = stack
        rebuildMarkersList()

        // Prepare button
        val prepareBtn = makeButton(Strings.prepare, x = 12.0, y = vh - 60.0 - safeBottom, width = vw - 24.0) {
            prepareDraft()
        }
        prepareBtn.backgroundColor = AccentColor
        prepareBtn.layer.cornerRadius = 12.0
        view.addSubview(prepareBtn)

        // Start position polling
        startPositionTimer()
    }

    private fun startPositionTimer() {
        positionTimer = NSTimer.scheduledTimerWithTimeInterval(0.1, repeats = true) { _ ->
            val p = player ?: return@scheduledTimerWithTimeInterval
            val cur = CMTimeGetSeconds(p.currentTime())
            val dur = CMTimeGetSeconds(p.currentItem?.duration ?: CMTimeMake(0, 1))
            if (!cur.isNaN()) currentPositionMs = (cur * 1000).roundToLong()
            if (!dur.isNaN() && dur > 0) totalDurationMs = (dur * 1000).roundToLong()
            timeLabel?.text = "${formatMs(currentPositionMs)} / ${formatMs(totalDurationMs)}"
        }
    }

    private fun addMarkerAtCurrentPosition() {
        if (markers.size >= MAX_MARKERS) return
        if (markers.any { abs(it - currentPositionMs) < 250 }) return
        markers.add(currentPositionMs)
        markers.sort()
        markCountLabel?.text = Strings.markMoments(markers.size, MAX_MARKERS)
        rebuildMarkersList()
    }

    private fun rebuildMarkersList() {
        val stack = markersStack ?: return
        stack.arrangedSubviews.forEach { (it as? UIView)?.removeFromSuperview() }

        if (markers.isEmpty()) {
            val hint = UILabel(frame = CGRectMake(0.0, 0.0, 300.0, 30.0)).apply {
                text = Strings.tapMarkHint
                textColor = MutedTextColor
                font = UIFont.systemFontOfSize(12.0)
            }
            stack.addArrangedSubview(hint)
        } else {
            for (marker in markers) {
                val row = UIView(frame = CGRectMake(0.0, 0.0, 300.0, 36.0))
                row.heightAnchor.constraintEqualToConstant(36.0).active = true

                val dot = UIView(frame = CGRectMake(0.0, 13.0, 10.0, 10.0)).apply {
                    backgroundColor = UIColor.redColor
                    layer.cornerRadius = 5.0
                }
                row.addSubview(dot)

                val label = UILabel(frame = CGRectMake(18.0, 0.0, 100.0, 36.0)).apply {
                    text = formatMs(marker)
                    textColor = UIColor.whiteColor
                    font = UIFont.monospacedDigitSystemFontOfSize(14.0, weight = UIFontWeightRegular)
                }
                row.addSubview(label)

                val removeBtn = makeButton(Strings.remove, x = 200.0, y = 0.0) {
                    markers.remove(marker)
                    markCountLabel?.text = Strings.markMoments(markers.size, MAX_MARKERS)
                    rebuildMarkersList()
                }
                removeBtn.setTitleColor(MutedTextColor, forState = UIControlStateNormal)
                removeBtn.backgroundColor = UIColor.clearColor
                row.addSubview(removeBtn)

                stack.addArrangedSubview(row)
            }
        }

        // Resize stack content
        val h = stack.arrangedSubviews.size * 40.0
        val stackW = stack.frame.useContents { size.width }
        stack.setFrame(CGRectMake(0.0, 0.0, stackW, h))
        (stack.superview as? UIScrollView)?.setContentSize(CGSizeMake(stackW, h))
    }

    // ── Loading ─────────────────────────────────────────────────────────

    private fun buildLoadingUI(message: String) {
        val vw = view.bounds.useContents { size.width }
        val vh = view.bounds.useContents { size.height }

        val spinner = UIActivityIndicatorView(activityIndicatorStyle = UIActivityIndicatorViewStyleLarge).apply {
            color = AccentColor
            center = CGPointMake(vw / 2.0, vh / 2.0 - 20.0)
            startAnimating()
        }
        view.addSubview(spinner)

        val label = UILabel(frame = CGRectMake(20.0, vh / 2.0 + 20.0, vw - 40.0, 30.0)).apply {
            text = message
            textColor = UIColor.whiteColor
            textAlignment = NSTextAlignmentCenter
            font = UIFont.systemFontOfSize(14.0)
        }
        view.addSubview(label)
    }

    // ── Review ──────────────────────────────────────────────────────────

    private fun buildReviewUI() {
        val vw = view.bounds.useContents { size.width }
        val vh = view.bounds.useContents { size.height }
        val safeTop = 60.0
        val safeBottom = 34.0

        val scrollView = UIScrollView(frame = CGRectMake(0.0, safeTop, vw, vh - safeTop))
        view.addSubview(scrollView)
        var y = 8.0

        // Cancel
        val cancelBtn = makeButton(Strings.cancel, x = 8.0, y = y) { cancelFlow() }
        cancelBtn.setTitleColor(MutedTextColor, forState = UIControlStateNormal)
        scrollView.addSubview(cancelBtn)
        y += 48.0

        // Frames section
        if (frameRefs.isNotEmpty()) {
            val framesLabel = UILabel(frame = CGRectMake(12.0, y, vw - 24.0, 20.0)).apply {
                text = Strings.extractedFrames
                textColor = MutedTextColor
                font = UIFont.systemFontOfSize(12.0)
            }
            scrollView.addSubview(framesLabel)
            y += 24.0

            val frameHeight = 120.0
            val frameWidth = 68.0 // ~9:16 ratio
            val framesScroll = UIScrollView(frame = CGRectMake(12.0, y, vw - 24.0, frameHeight)).apply {
                showsHorizontalScrollIndicator = false
            }
            scrollView.addSubview(framesScroll)

            frameRefs.forEachIndexed { index, ref ->
                val cardX = index * (frameWidth + 6.0)
                val cardView = UIView(frame = CGRectMake(cardX, 0.0, frameWidth, frameHeight)).apply {
                    backgroundColor = UIColor.blackColor
                    layer.cornerRadius = 6.0
                    clipsToBounds = true
                    layer.borderWidth = 2.0
                    layer.borderColor = if (ref.selected) AccentColor.CGColor else UIColor.darkGrayColor.CGColor
                }
                framesScroll.addSubview(cardView)

                val imgView = UIImageView(frame = CGRectMake(0.0, 0.0, frameWidth, frameHeight)).apply {
                    contentMode = UIViewContentMode.UIViewContentModeScaleAspectFill
                    clipsToBounds = true
                    backgroundColor = UIColor.darkGrayColor
                }
                cardView.addSubview(imgView)

                if (!ref.selected) {
                    val dimView = UIView(frame = imgView.bounds).apply {
                        backgroundColor = UIColor.blackColor.colorWithAlphaComponent(0.55)
                        autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
                    }
                    cardView.addSubview(dimView)
                }

                val editButton = UIButton.buttonWithType(UIButtonTypeSystem) as UIButton
                editButton.setFrame(CGRectMake(4.0, 4.0, 26.0, 26.0))
                editButton.setTitle(if (ref.annotatedBytes != null) "\u270E" else "\u25CE", forState = UIControlStateNormal)
                editButton.setTitleColor(UIColor.whiteColor, forState = UIControlStateNormal)
                editButton.backgroundColor = if (ref.annotatedBytes != null) AccentColor else UIColor.blackColor.colorWithAlphaComponent(0.7)
                editButton.layer.cornerRadius = 13.0
                val editTag = nextTag++
                editButton.tag = editTag
                buttonActions[editTag] = { openFrameAnnotation(ref.frameId) }
                editButton.addTarget(
                    target = this,
                    action = NSSelectorFromString("flowButtonTapped:"),
                    forControlEvents = UIControlEventTouchUpInside,
                )
                cardView.addSubview(editButton)

                val toggleButton = UIButton.buttonWithType(UIButtonTypeSystem) as UIButton
                toggleButton.setFrame(CGRectMake(frameWidth - 30.0, 4.0, 26.0, 26.0))
                toggleButton.setTitle(if (ref.selected) "\u2713" else "", forState = UIControlStateNormal)
                toggleButton.setTitleColor(UIColor.whiteColor, forState = UIControlStateNormal)
                toggleButton.backgroundColor = if (ref.selected) AccentColor else UIColor.blackColor.colorWithAlphaComponent(0.7)
                toggleButton.layer.cornerRadius = 13.0
                val toggleTag = nextTag++
                toggleButton.tag = toggleTag
                buttonActions[toggleTag] = {
                    toggleFrame(ref.frameId)
                    transitionTo(State.Review)
                }
                toggleButton.addTarget(
                    target = this,
                    action = NSSelectorFromString("flowButtonTapped:"),
                    forControlEvents = UIControlEventTouchUpInside,
                )
                cardView.addSubview(toggleButton)

                val tapGesture = UITapGestureRecognizer(
                    this,
                    NSSelectorFromString("frameCardTapped:"),
                )
                val tapTag = nextTag++
                cardView.tag = tapTag
                buttonActions[tapTag] = { openFrameAnnotation(ref.frameId) }
                cardView.addGestureRecognizer(tapGesture)
                cardView.setUserInteractionEnabled(true)

                // Load frame asynchronously
                scope.launch(Dispatchers.IO) {
                    val bytes = loadFrameBytes(ref)
                    if (bytes != null) {
                        val nsData = bytes.toNSData()
                        val uiImage = UIImage.imageWithData(nsData)
                        withContext(Dispatchers.Main) {
                            imgView.image = uiImage
                        }
                    }
                }
            }
            framesScroll.setContentSize(
                CGSizeMake(frameRefs.size * (frameWidth + 6.0), frameHeight),
            )
            y += frameHeight + 16.0
        }

        // Transcript
        val transcriptLabel = UILabel(frame = CGRectMake(12.0, y, vw - 24.0, 20.0)).apply {
            text = Strings.transcriptEditable
            textColor = MutedTextColor
            font = UIFont.systemFontOfSize(12.0)
        }
        scrollView.addSubview(transcriptLabel)
        y += 24.0

        val transcriptView = UITextView(frame = CGRectMake(12.0, y, vw - 24.0, 100.0)).apply {
            text = transcript
            textColor = UIColor.whiteColor
            backgroundColor = UIColor.darkGrayColor
            font = UIFont.systemFontOfSize(14.0)
            layer.cornerRadius = 10.0
        }
        scrollView.addSubview(transcriptView)
        y += 112.0

        // Description
        val descLabel = UILabel(frame = CGRectMake(12.0, y, vw - 24.0, 20.0)).apply {
            text = Strings.description
            textColor = MutedTextColor
            font = UIFont.systemFontOfSize(12.0)
        }
        scrollView.addSubview(descLabel)
        y += 24.0

        val descField = UITextField(frame = CGRectMake(12.0, y, vw - 24.0, 44.0)).apply {
            placeholder = Strings.descriptionPlaceholder
            text = feedbackDescription
            textColor = UIColor.whiteColor
            backgroundColor = UIColor.darkGrayColor
            layer.cornerRadius = 10.0
            val padding = UIView(frame = CGRectMake(0.0, 0.0, 10.0, 44.0))
            leftView = padding
            leftViewMode = UITextFieldViewMode.UITextFieldViewModeAlways
        }
        scrollView.addSubview(descField)
        descriptionField = descField
        y += 56.0

        // Send button
        val sendBtn = makeButton(Strings.send, x = 12.0, y = y, width = vw - 24.0) {
            feedbackDescription = descField.text ?: ""
            transcript = transcriptView.text ?: ""
            sendReview()
        }
        sendBtn.backgroundColor = AccentColor
        sendBtn.layer.cornerRadius = 12.0
        scrollView.addSubview(sendBtn)
        y += 60.0

        scrollView.setContentSize(CGSizeMake(vw, y + safeBottom))
    }

    // ── Draft flow ──────────────────────────────────────────────────────

    private fun prepareDraft() {
        if (!NSFileManager.defaultManager.fileExistsAtPath(videoFilePath)) {
            logError(VIDEO_FLOW_TAG, "Video file not found at $videoFilePath")
            onDismiss()
            return
        }
        transitionTo(State.Uploading(Strings.processingVideo))

        scope.launch {
            val result = draftClient.uploadDraft(
                videoFilePath = videoFilePath,
                userTimestampsMs = markers.toList(),
            )
            result.fold(
                onSuccess = { response ->
                    draftId = response.draftId
                    transcript = response.transcript
                    frameRefs.clear()
                    frameRefs.addAll(response.frames.map { FrameRefIos(frameId = it, selected = true) })
                    transitionTo(State.Review)
                },
                onFailure = { e ->
                    logWarning(VIDEO_FLOW_TAG, "${Strings.desktopDraftUnavailable}: ${e.message}")
                    sendVideoDirectly()
                },
            )
        }
    }

    private fun sendReview() {
        transitionTo(State.Sending(Strings.sendingFeedback))
        val fullDescription = buildString {
            if (feedbackDescription.isNotBlank()) append(feedbackDescription)
            if (transcript.isNotBlank()) {
                if (isNotBlank()) append("\n\n---\n\n")
                append("Transcript:\n$transcript")
            }
        }
        submitVideoReport(
            description = fullDescription,
            currentDraftId = draftId,
            selectedFrames = frameRefs.filter { it.selected },
        )
    }

    /** Fallback: send video directly without Desktop draft processing. */
    private fun sendVideoDirectly() {
        transitionTo(State.Sending(Strings.sendingVideo))
        submitVideoReport(
            description = feedbackDescription,
            currentDraftId = null,
            selectedFrames = emptyList(),
        )
    }

    /**
     * Сборка отчёта с видео в пакет `.snapbug` — как `RecorderActivity.submitVideoReport` на
     * Android. Состояние экрана (маркеры, кадры, черновик) снимается здесь, на главном потоке.
     * Порядок: пакет собран → сообщение и закрытие экрана → отмена черновика на десктопе.
     * Отмена черновика — в `finally` и под [NonCancellable]: закрытие экрана отменяет [scope]
     * (`onDismiss` → `dispose`), а черновик на десктопе должен быть удалён и тогда, когда экран
     * закрыли посреди подготовки. Ожидания доставки нет — её ведёт очередь; видео, кадры и
     * файлы `extra` удаляет сборка.
     *
     * Кадры берутся из черновика без разметки (`fetchFrame`), разметка кадра рисуется в
     * отдельную копию; в манифест уходят аннотации только кадра 0 (как на Android).
     */
    private fun submitVideoReport(
        description: String,
        currentDraftId: String?,
        selectedFrames: List<FrameRefIos>,
    ) {
        val config = SnapbugDebugFeedbackIos.currentConfig()
        val keyPositions = markers.toList()
        val frameFiles = annotatedFramePaths.toList()
        annotatedFramePaths.clear()
        scope.launch(Dispatchers.IO) {
            try {
                val result = IosReportSubmission.buildAndSubmit { temporary ->
                    temporary.add(videoFilePath)
                    // PNG разметки кадров в пакет не идут (кадры берутся с десктопа заново),
                    // но и оставлять их во временном каталоге незачем — удалит сборка.
                    frameFiles.forEach(temporary::add)
                    val reportId = IosReportSubmission.reportIdFor(generateTaskId())
                    // Те же согласия, что у скриншотного пути: центральная политика плюс
                    // сохранённый локальный выбор.
                    val consentCategories = IosConsent.resolveCategories()
                    val extraFiles = IosConsent.collect(reportId, consentCategories)
                    extraFiles.forEach { temporary.add(it.localPath) }

                    val screenshots = mutableListOf<DraftScreenshot>()
                    var manifestAnnotations = emptyList<ManifestAnnotation>()
                    var thumbnail: ByteArray? = null
                    if (currentDraftId != null) {
                        for (frame in selectedFrames) {
                            val bytes = draftClient.fetchFrame(currentDraftId, frame.frameId).getOrNull()
                                ?: continue
                            val index = screenshots.size
                            val prepared = IosReportSubmission.prepareFrame(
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
                    }

                    ReportDraftFactory.draft(
                        reportId = reportId,
                        source = ReportSource.IOS_SDK,
                        config = config,
                        description = description,
                        consentCategories = consentCategories,
                        screenshots = screenshots,
                        annotations = manifestAnnotations,
                        video = Path(videoFilePath),
                        keyPositionsMs = keyPositions,
                        extraFiles = extraFiles,
                        temporaryFiles = temporary.toList(),
                        thumbnail = thumbnail,
                    )
                }
                val message = IosReportSubmission.messageFor(result)
                withContext(Dispatchers.Main + NonCancellable) {
                    logWarning(VIDEO_FLOW_TAG, message)
                    onReportResult(message)
                    onDismiss()
                }
            } finally {
                if (currentDraftId != null) {
                    withContext(NonCancellable) { draftClient.cancelDraft(currentDraftId) }
                }
            }
        }
    }

    private fun cancelFlow() {
        dismissFrameAnnotation()
        val frameFiles = annotatedFramePaths.toList()
        annotatedFramePaths.clear()
        if (frameFiles.isNotEmpty()) {
            // Отчёт не отправляется — PNG разметки кадров больше никому не нужны.
            scope.launch(Dispatchers.IO + NonCancellable) {
                frameFiles.forEach { NSFileManager.defaultManager.removeItemAtPath(it, error = null) }
            }
        }
        draftId?.let { id ->
            // NonCancellable: onDismiss() ниже доводит до dispose() → scope.cancel(),
            // а отмена черновика на десктопе обязана дойти.
            scope.launch(NonCancellable) { draftClient.cancelDraft(id) }
        }
        draftId = null
        val back = onBack
        if (back != null) {
            // Открыт из шторки: назад к ней, отчёт остаётся черновиком (Android — тоже).
            back(markers.toList(), descriptionField?.text ?: feedbackDescription)
        } else {
            onDismiss()
        }
    }

    private fun toggleFrame(frameId: String) {
        val index = frameRefs.indexOfFirst { it.frameId == frameId }
        if (index >= 0) {
            val current = frameRefs[index]
            frameRefs[index] = current.copy(selected = !current.selected)
        }
    }

    /**
     * Разметка кадра: [annotatedBytes] — превью с разметкой для экрана ревью, [annotations] —
     * новые аннотации в пикселях кадра. Повторная разметка рисуется поверх уже размеченного
     * превью, поэтому аннотации накапливаются: в отчёте они целиком рисуются на исходном кадре.
     */
    private fun onFrameAnnotated(frameId: String, annotatedBytes: ByteArray, annotations: List<Annotation>) {
        val index = frameRefs.indexOfFirst { it.frameId == frameId }
        if (index >= 0) {
            val current = frameRefs[index]
            frameRefs[index] = current.copy(
                selected = true,
                annotatedBytes = annotatedBytes,
                annotations = current.annotations + annotations,
            )
        }
    }

    private suspend fun loadFrameBytes(frame: FrameRefIos): ByteArray? {
        frame.annotatedBytes?.let { return it }
        val id = draftId ?: return null
        return draftClient.fetchFrame(id, frame.frameId).getOrNull()
    }

    private fun openFrameAnnotation(frameId: String) {
        scope.launch {
            val frame = frameRefs.firstOrNull { it.frameId == frameId } ?: return@launch
            val frameBytes = withContext(Dispatchers.IO) { loadFrameBytes(frame) } ?: return@launch
            val image = UIImage.imageWithData(frameBytes.toNSData()) ?: return@launch
            showFrameAnnotation(frameId, image)
        }
    }

    private fun showFrameAnnotation(frameId: String, image: UIImage) {
        // A previous, undismissed frame-annotation window must not be silently
        // overwritten below — that would orphan it (and its SnapbugOwnedWindows
        // entry) forever, the same class of leak fixed on OverlayWindow's screens.
        dismissFrameAnnotation()
        val annotationVC = AnnotationViewController(
            screenshotImage = image,
            showConsentSection = false,
            showDescription = false,
            onSend = { annotations, _, _, _, _, _ ->
                scope.launch(Dispatchers.IO) {
                    var annotatedBytes: ByteArray? = null
                    var writtenFramePath: String? = null
                    try {
                        val tempDir = NSTemporaryDirectory() + "snapbug-debug-feedback/frames"
                        NSFileManager.defaultManager.createDirectoryAtPath(
                            tempDir,
                            withIntermediateDirectories = true,
                            attributes = null,
                            error = null,
                        )
                        val framePath = "$tempDir/${frameId}.png"
                        val pngData = UIImagePNGRepresentation(image)
                        if (pngData == null) {
                            logError(VIDEO_FLOW_TAG, "showFrameAnnotation: UIImagePNGRepresentation returned null for frame $frameId")
                        } else {
                            // Запоминаем до записи: недописанный файл тоже должен быть удалён.
                            writtenFramePath = framePath
                            NSFileManager.defaultManager.createFileAtPath(framePath, contents = pngData, attributes = null)
                            val renderedPath = if (annotations.isNotEmpty()) {
                                renderAnnotationsOnImage(
                                    imagePath = framePath,
                                    annotations = annotations,
                                )
                            } else {
                                framePath
                            }
                            val bytes = NSFileManager.defaultManager.contentsAtPath(renderedPath)?.toByteArray()
                            if (bytes == null) {
                                logError(VIDEO_FLOW_TAG, "showFrameAnnotation: failed to read rendered frame at $renderedPath")
                            } else {
                                annotatedBytes = bytes
                            }
                        }
                    } catch (t: Throwable) {
                        if (t !is CancellationException) {
                            logError(VIDEO_FLOW_TAG, "showFrameAnnotation: send failed for frame $frameId: ${t.message}")
                        }
                        // Отмену НЕ глотаем — пробрасываем как есть, teardown ниже всё равно
                        // выполнится, потому что он в finally и под NonCancellable.
                        throw t
                    } finally {
                        // Окно обязано закрыться, даже если рендер или чтение файла бросили,
                        // либо scope отменили до перехода на главную очередь. Иначе
                        // полноэкранное окно аннотации кадра остаётся на экране и в
                        // SnapbugOwnedWindows до конца процесса.
                        withContext(NonCancellable + Dispatchers.Main) {
                            writtenFramePath?.let { annotatedFramePaths += it }
                            val bytes = annotatedBytes
                            if (bytes != null) onFrameAnnotated(frameId, bytes, annotations)
                            dismissFrameAnnotation()
                            if (bytes != null) transitionTo(State.Review)
                        }
                    }
                }
            },
            onDismiss = {
                dismissFrameAnnotation()
            },
        )

        val windowScene = view.window?.windowScene ?: return
        val window = UIWindow(windowScene = windowScene)
        // Регистрация СРАЗУ после конструктора, до любой настройки окна — тот же
        // инвариант, что и у окон OverlayWindow: до попадания в реестр окно не должно
        // ни стать видимым, ни стать ключевым.
        SnapbugOwnedWindows.register(window)
        window.apply {
            windowLevel = UIWindowLevelAlert + 300
            rootViewController = annotationVC
            setHidden(false)
        }
        annotationWindow = window
        window.makeKeyAndVisible()
    }

    private fun dismissFrameAnnotation() {
        annotationWindow?.let(SnapbugOwnedWindows::unregister)
        annotationWindow?.setHidden(true)
        annotationWindow?.rootViewController = null
        annotationWindow = null
        view.window?.makeKeyWindow()
    }

    // ── Helpers ─────────────────────────────────────────────────────────

    private fun makeButton(
        title: String,
        x: Double,
        y: Double,
        width: Double = 80.0,
    ): UIButton {
        val btn = UIButton.buttonWithType(UIButtonTypeSystem) as UIButton
        btn.setFrame(CGRectMake(x, y, width, 40.0))
        btn.setTitle(title, forState = UIControlStateNormal)
        btn.setTitleColor(UIColor.whiteColor, forState = UIControlStateNormal)
        btn.backgroundColor = UIColor.darkGrayColor
        btn.layer.cornerRadius = 6.0

        val tag = nextTag++
        btn.tag = tag
        buttonActions[tag] = {}
        btn.addTarget(
            target = this,
            action = NSSelectorFromString("flowButtonTapped:"),
            forControlEvents = UIControlEventTouchUpInside,
        )
        return btn
    }

    /** Variant that captures the action closure. */
    private fun makeButton(
        title: String,
        x: Double,
        y: Double,
        width: Double = 80.0,
        action: () -> Unit,
    ): UIButton {
        val btn = makeButton(title, x, y, width)
        buttonActions[btn.tag] = action
        return btn
    }

    @ObjCAction
    fun flowButtonTapped(sender: UIButton) {
        buttonActions[sender.tag]?.invoke()
    }

    @ObjCAction
    fun frameCardTapped(gesture: UITapGestureRecognizer) {
        val tag = gesture.view?.tag ?: return
        buttonActions[tag]?.invoke()
    }

}

private const val VIDEO_FLOW_TAG = "SnapbugVideoFlow"

private const val MAX_MARKERS = 8

/**
 * Кадр черновика на экране ревью. [annotatedBytes] — превью с разметкой (только для показа),
 * [annotations] — вся разметка кадра в его пикселях: по ней в отчёт рисуется отрисованная копия,
 * а исходный кадр уходит без разметки.
 */
internal data class FrameRefIos(
    val frameId: String,
    val selected: Boolean,
    val annotatedBytes: ByteArray? = null,
    val annotations: List<Annotation> = emptyList(),
)

private fun formatMs(ms: Long): String {
    val total = ms.coerceAtLeast(0)
    val minutes = total / 60_000
    val seconds = (total % 60_000) / 1000
    val tenths = (total % 1000) / 100
    return "${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}.$tenths"
}

// toNSData() extension is provided by DraftApiClientIos.kt
