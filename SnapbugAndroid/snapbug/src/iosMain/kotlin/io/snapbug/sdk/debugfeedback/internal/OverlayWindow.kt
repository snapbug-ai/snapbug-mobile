@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package io.snapbug.sdk.debugfeedback.internal

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugApp
import io.snapbug.sdk.SnapbugConnectionError
import io.snapbug.sdk.SnapbugConnectionState
import io.snapbug.sdk.debugfeedback.sheet.lobbyStatusText
import io.snapbug.sdk.debugfeedback.DebugFeedbackConfig
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackIos
import io.snapbug.sdk.debugfeedback.overlay.BubbleAction
import io.snapbug.sdk.debugfeedback.overlay.BubbleDismissGeometry
import io.snapbug.sdk.debugfeedback.overlay.BubbleGesture
import io.snapbug.sdk.debugfeedback.overlay.ConnectionDot
import io.snapbug.sdk.debugfeedback.overlay.bubbleActionFor
import io.snapbug.sdk.debugfeedback.overlay.bubbleHoldGesturesEnabled
import io.snapbug.sdk.debugfeedback.overlay.bubbleVisible
import io.snapbug.sdk.debugfeedback.overlay.isOverDismissTarget
import io.snapbug.sdk.debugfeedback.overlay.showsDismissTarget
import io.snapbug.sdk.debugfeedback.overlay.toConnectionDot
import io.snapbug.annotation.Annotation
import io.snapbug.annotation.display
import io.snapbug.annotation.editableLabel
import io.snapbug.annotation.effectiveColorArgb
import io.snapbug.annotation.badgeDigitArgb
import io.snapbug.annotation.markBadgeAnchor
import io.snapbug.annotation.markNumberAt
import io.snapbug.annotation.supportsLabel
import io.snapbug.annotation.VoiceClaim
import io.snapbug.annotation.ReportSheetColors
import io.snapbug.annotation.ReportSheetMode
import io.snapbug.sdk.debugfeedback.sheet.ShakeChoice
import io.snapbug.sdk.debugfeedback.sheet.keepsShakeScreenshot
import io.snapbug.sdk.debugfeedback.sheet.label
import io.snapbug.sdk.debugfeedback.sheet.shakeChoices
import io.snapbug.sdk.debugfeedback.annotation.DebugFeedbackAnnotationStrings
import io.snapbug.annotation.report.ReportDataCategory
import io.snapbug.sdk.debugfeedback.consent.ConsentSelectionMapper
import io.snapbug.sdk.debugfeedback.recorder.SnapbugOwnedWindows
import io.snapbug.sdk.debugfeedback.issues.IssuesViewController
import io.snapbug.sdk.debugfeedback.qr.QrScannerViewController
import io.snapbug.sdk.debugfeedback.qr.parseConnectionUrl
import io.snapbug.sdk.debugfeedback.video.ScreenRecorderIos
import io.snapbug.sdk.debugfeedback.reports.reportAutopilot
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.set
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawLinearGradient
import platform.CoreGraphics.CGFloatVar
import platform.CoreGraphics.CGGradientCreateWithColorComponents
import platform.CoreGraphics.CGGradientRelease
import platform.CoreGraphics.CGPathRef
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRect
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.QuartzCore.CABasicAnimation
import platform.QuartzCore.CAShapeLayer
import platform.Foundation.NSFileManager
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSTimer
import platform.Foundation.NSUserDefaults
import platform.UIKit.*
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Manages the floating overlay UIWindow with the bubble, the report sheet and the video
 * recording flow.
 *
 * The bubble has no menu (as on Android): tap or a 0.5 s hold takes a screenshot and
 * opens the report sheet; a 2 s hold starts a screen recording, during which the bubble turns
 * red with the elapsed time and a tap stops it and opens the same sheet with the video.
 * Dragging the bubble shows a ✕ target at the bottom; dropping it there hides the bubble
 * (shake / the home-screen quick action bring it back).
 *
 * By default the bubble window exists but stays hidden — shake and the quick action
 * open the sheet directly — and shows only while recording; [alwaysShowBubble] keeps it up.
 * Either way it hides under Snapbug's own screens ([applyBubbleVisibility], shared rule
 * [bubbleVisible]).
 */
internal class OverlayWindowController(
    private val configProvider: () -> DebugFeedbackConfig,
    private val alwaysShowBubble: () -> Boolean = { true },
) {
    private var overlayWindow: UIWindow? = null
    /** Report sheet window: a transparent root from which the system sheet is presented. */
    private var sheetWindow: UIWindow? = null
    private var screenshotSheet: ScreenshotReportSheet? = null
    /** Shake chooser (Screenshot / Video / Issues), shown over the captured frame. */
    private var chooserWindow: UIWindow? = null
    private var cancelShakeChooser: (() -> Unit)? = null
    private var videoSheet: VideoReportSheet? = null
    /**
     * A snapshot is already queued on the main thread: a second tap before it runs doesn't see the
     * sheet ([sheetWindow] is still `null`) and would queue a second snapshot: two reports, an orphaned window.
     */
    private var captureInFlight = false
    /** Dismiss target cross at the bottom of the screen, only while the bubble is being dragged. */
    private var dismissTargetWindow: UIWindow? = null
    private var overDismissTarget = false
    private var qrScannerWindow: UIWindow? = null
    private var roomCodeWindow: UIWindow? = null
    private var askAiWindow: UIWindow? = null
    private var toastWindow: UIWindow? = null
    private var issuesWindow: UIWindow? = null
    private val scope = CoroutineScope(Dispatchers.Main)
    private var connectionJob: Job? = null

    /** NSNotificationCenter token held while waiting for the first window scene. */
    private var sceneObserver: Any? = null

    private var screenRecorder: ScreenRecorderIos? = null
    private var isRecording = false
    private var recordingSeconds = 0
    private var recordingTimer: NSTimer? = null
    private var videoOutputPath: String? = null

    fun show() {
        if (overlayWindow != null) return

        val windowScene = findWindowScene()
        if (windowScene == null) {
            // The documented one-liner is `Snapbug.start()` inside SwiftUI's `App.init()`,
            // which runs BEFORE any UIWindowScene is connected — so there is nothing to
            // attach a UIWindow to yet. Wait for the scene and attach as soon as it exists.
            awaitWindowScene()
            return
        }
        attach(windowScene)
    }

    /**
     * Arms a one-shot wait for the first activated window scene. Idempotent: repeated
     * [show] calls before a scene exists must not stack observers.
     *
     * `UISceneDidActivateNotification` also fires every time the app returns to the
     * foreground, so a scene that appeared during a missed window still gets picked up.
     */
    private fun awaitWindowScene() {
        if (sceneObserver != null) return
        sceneObserver = NSNotificationCenter.defaultCenter.addObserverForName(
            name = UISceneDidActivateNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) { _ ->
            // hide() may have run while we were waiting — honour the current config
            // rather than forcing an overlay the host has since turned off.
            if (overlayWindow == null && configProvider().enabled) {
                findWindowScene()?.let { attach(it) }
            }
            if (overlayWindow != null) stopAwaitingWindowScene()
        }
    }

    private fun stopAwaitingWindowScene() {
        sceneObserver?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
        sceneObserver = null
    }

    private fun attach(windowScene: UIWindowScene) {
        val fabSize = 56.0
        val screenW = UIScreen.mainScreen.bounds.useContents { size.width }
        val screenH = UIScreen.mainScreen.bounds.useContents { size.height }

        // Android parks the bubble on the right edge at a third of the screen height
        // (BaseBubbleService) — same starting spot here.
        val window = UIWindow(windowScene = windowScene)
        // Register RIGHT AFTER the constructor, before any window setup: a Snapbug window
        // must not be visible or key for a single statement while it's not in the
        // registry. `makeKeyAndVisible()` delivers UIWindowDidBecomeKeyNotification
        // synchronously, but a single `setHidden(false)` is enough too: if there is no key window
        // yet, UIKit may make the just-shown one key. attach() is called
        // precisely from UISceneDidActivateNotification, exactly such a moment. Then
        // the UiKitTapCapture recognizer would move to the 56×56 bubble, and nothing would bring
        // it back: no dismiss*() returns keyWindow to the host.
        SnapbugOwnedWindows.register(window)
        window.apply {
            setFrame(CGRectMake(screenW - fabSize - 8.0, screenH / 3, fabSize, fabSize))
            windowLevel = UIWindowLevelAlert + 100
            backgroundColor = UIColor.clearColor
            clipsToBounds = false
            rootViewController = FabViewController(
                onTap = { perform(bubbleActionFor(BubbleGesture.Up.TAP, isRecording, overDismissTarget = false)) },
                // No cross during recording: a hidden bubble would drop the recording (as on Android).
                onDragStart = { if (showsDismissTarget(isRecording)) showDismissTarget() },
                onDrag = { dx, dy ->
                    val f = frame.useContents { CGRectMake(origin.x + dx, origin.y + dy, size.width, size.height) }
                    setFrame(f)
                    updateDismissTarget()
                },
                onDragEnded = { cancelled ->
                    // A gesture taken over by the system doesn't hide the bubble, it only snaps it to the edge.
                    val over = !cancelled && overDismissTarget
                    dismissDismissTarget()
                    perform(bubbleActionFor(BubbleGesture.Up.DRAG_END, isRecording, overDismissTarget = over))
                },
                onLongPress = { perform(bubbleActionFor(BubbleGesture.Up.SCREENSHOT, isRecording, overDismissTarget = false)) },
                onHoldRecord = { startRecording() },
                // During recording a hold doesn't arm: a touch is always a tap (stop), as on Android.
                canLongPress = { bubbleHoldGesturesEnabled(isRecording) },
            )
        }
        overlayWindow = window
        applyBubbleVisibility()
        observeConnectionState()
    }

    /** Own Snapbug screen on top of the app: sheet, video, QR, code, "Ask AI", "Tasks". */
    private fun snapbugScreenInFront(): Boolean =
        sheetWindow != null || chooserWindow != null || qrScannerWindow != null ||
            roomCodeWindow != null || askAiWindow != null || issuesWindow != null

    /** The single place that decides whether the bubble is visible ([bubbleVisible], shared with Android). */
    private fun applyBubbleVisibility() {
        overlayWindow?.setHidden(
            !bubbleVisible(
                alwaysShowBubble = alwaysShowBubble(),
                isRecording = isRecording,
                snapbugScreenInFront = snapbugScreenInFront(),
            ),
        )
    }

    /** Bubble touch outcome -> action; the rule is shared with Android ([bubbleActionFor]). */
    private fun perform(action: BubbleAction) {
        when (action) {
            BubbleAction.OPEN_REPORT -> takeScreenshot()
            BubbleAction.STOP_RECORDING -> stopRecording()
            BubbleAction.SNAP_TO_EDGE -> snapBubbleToEdge()
            BubbleAction.DISMISS -> hideWithHint()
            // Only RecorderApp on Android has a bubble menu (tapOpensMenu); iOS doesn't ask for it.
            BubbleAction.TOGGLE_MENU, BubbleAction.NONE -> Unit
        }
    }

    /**
     * Keeps the bubble's status dot in sync with the SDK, the way Android's
     * BaseBubbleService collects `Snapbug.connectionState`. Without this the iOS bubble
     * gave no clue whether the inspector was reachable.
     */
    private fun observeConnectionState() {
        connectionJob?.cancel()
        connectionJob = scope.launch {
            // The overlay can go up before the SDK singleton is wired; a single read here
            // would leave the dot frozen and swallow pairing errors for good.
            val sdk = awaitValue(attempts = SDK_WAIT_ATTEMPTS, intervalMs = SDK_WAIT_INTERVAL_MS) {
                Snapbug.instance
            } ?: return@launch
            // Raised once per pairing attempt, and carried by events rather than the state:
            // the retry that follows a refusal overwrites the state with Connecting in the
            // same tick. Android shows the same wording as a Toast; without it a wrong code
            // looks exactly like one that just hasn't connected yet.
            launch {
                sdk.connectionEvents.collect { event ->
                    if (event == SnapbugConnectionError.RoomNotFound) showToast(Strings.roomNotFound)
                }
            }
            val flow = sdk.connectionState
            fabController()?.setConnectionDot(flow.value.toConnectionDot())
            flow.collect { state ->
                fabController()?.setConnectionDot(state.toConnectionDot())
            }
        }
    }

    private fun fabController(): FabViewController? =
        overlayWindow?.rootViewController as? FabViewController

    /** Slides the bubble to the nearest screen edge after a drag, like Android's snap animation. */
    private fun snapBubbleToEdge() {
        val window = overlayWindow ?: return
        val screenW = UIScreen.mainScreen.bounds.useContents { size.width }
        val screenH = UIScreen.mainScreen.bounds.useContents { size.height }
        // Every field has to be read inside the block: `useContents` places the struct in a
        // `memScoped` arena that is freed the moment the block returns, so a receiver that
        // escapes it dangles. Reading width/height off that freed memory collapsed the overlay
        // window to 0×0 in the top-left corner — the bubble vanished on drag release.
        val target = window.frame.useContents {
            val w = size.width
            val h = size.height
            val targetX = if (origin.x + w / 2 < screenW / 2) 4.0 else screenW - w - 4.0
            val targetY = origin.y.coerceIn(0.0, (screenH - h).coerceAtLeast(0.0))
            CGRectMake(targetX, targetY, w, h)
        }

        UIView.animateWithDuration(0.2) {
            window.setFrame(target)
        }
    }

    private fun showDismissTarget() {
        if (dismissTargetWindow != null) return
        val windowScene = findWindowScene() ?: return
        val screenW = UIScreen.mainScreen.bounds.useContents { size.width }
        val screenH = UIScreen.mainScreen.bounds.useContents { size.height }
        val side = BubbleDismissGeometry.SIZE.toDouble()
        val window = UIWindow(windowScene = windowScene)
        // Register before configuring the window: see the comment in attach().
        SnapbugOwnedWindows.register(window)
        window.apply {
            setFrame(CGRectMake((screenW - side) / 2, screenH - BubbleDismissGeometry.BOTTOM_MARGIN - side, side, side))
            // Below the bubble: the bubble passes over the target.
            windowLevel = UIWindowLevelAlert + 90
            backgroundColor = UIColor.clearColor
            // Display only: touches pass through.
            userInteractionEnabled = false
            rootViewController = DismissTargetViewController()
            alpha = 0.0
            setHidden(false)
        }
        UIView.animateWithDuration(0.15) { window.alpha = 1.0 }
        dismissTargetWindow = window
        overDismissTarget = false
    }

    private fun updateDismissTarget() {
        val target = dismissTargetWindow ?: return
        val bubble = overlayWindow ?: return
        val (bx, by) = bubble.frame.useContents { (origin.x + size.width / 2) to (origin.y + size.height / 2) }
        val (tx, ty) = target.frame.useContents { (origin.x + size.width / 2) to (origin.y + size.height / 2) }
        val over = isOverDismissTarget(
            bubbleCenterX = bx.toFloat(),
            bubbleCenterY = by.toFloat(),
            targetCenterX = tx.toFloat(),
            targetCenterY = ty.toFloat(),
            captureRadius = BubbleDismissGeometry.CAPTURE_RADIUS.toFloat(),
        )
        if (over != overDismissTarget) {
            overDismissTarget = over
            (target.rootViewController as? DismissTargetViewController)?.setHighlighted(over)
            if (over) UIImpactFeedbackGenerator(style = UIImpactFeedbackStyle.UIImpactFeedbackStyleLight).impactOccurred()
        }
    }

    private fun dismissDismissTarget() {
        dismissTargetWindow?.let(SnapbugOwnedWindows::unregister)
        dismissTargetWindow?.setHidden(true)
        dismissTargetWindow?.rootViewController = null
        dismissTargetWindow = null
        // Without the target the bubble is over nothing: a stale "over the cross" must not outlive the gesture.
        overDismissTarget = false
    }

    /** The bubble was dropped on the cross: hide it and hint how to bring it back. */
    private fun hideWithHint() {
        val shakeActive = SnapbugDebugFeedbackIos.shakeController().canRaiseOverlay()
        // React Native and Flutter never register a home-screen quick action on iOS
        // (Android-only there), so the shortcut hint would be a flat lie for their
        // users. Check the actual registration instead of assuming the Swift wrapper's
        // registerHomeScreenShortcut() ran.
        val hasShortcut = UIApplication.sharedApplication.shortcutItems?.isNotEmpty() == true
        hide()
        showToast(
            when {
                shakeActive -> Strings.overlayHiddenShakeHint
                hasShortcut -> Strings.overlayHiddenShortcutHint
                else -> Strings.overlayHiddenNoRecoveryHint
            },
        )
    }

    fun hide() {
        stopAwaitingWindowScene()
        dismissDismissTarget()
        dismissQrScanner()
        dismissRoomCodeEntry()
        dismissAskAi()
        dismissIssues()
        dismissSheet()
        dismissShakeChooser()
        dismissToast()
        connectionJob?.cancel()
        connectionJob = null
        stopRecordingTimer()
        screenRecorder?.release()
        screenRecorder = null
        isRecording = false
        overlayWindow?.setHidden(true)
        overlayWindow?.rootViewController = null
        // Unregister the bubble LAST. Every dismiss*() above ends with
        // `overlayWindow?.setHidden(false)`, i.e. shows the bubble again right when
        // the Snapbug screen has just stopped being key. If unregistration happens
        // earlier, the bubble manages to look like a "host window" to
        // UiKitTapCapture for that window. The path is reachable: updateConfig(enabled = false) calls hide(), but,
        // unlike stop(), does NOT call UiKitTapCapture.stop() before that.
        overlayWindow?.let(SnapbugOwnedWindows::unregister)
        overlayWindow = null
    }

    /**
     * Opens the report programmatically, as if the user tapped the bubble: screenshot → sheet.
     * Backs shake and the iOS home-screen quick action.
     * No-op while a report or a recording is already under way.
     *
     * Cold start: the app was launched by the quick action, so the overlay window may
     * not have been created yet (no connected UIWindowScene at start() time). By the
     * time this runs a scene exists, so re-attempt show(); it self-guards if already shown.
     */
    fun openMenu() {
        if (overlayWindow == null) show()
        if (sheetWindow != null || isRecording) return
        takeScreenshot()
    }

    /**
     * Shake: the screenshot first (so the chooser is not in it), then Screenshot / Video / Issues.
     * The bubble, [openMenu] and the quick action keep going straight to the report sheet.
     */
    fun openShakeChooser() {
        if (overlayWindow == null) show()
        if (sheetWindow != null || chooserWindow != null || isRecording) return
        if (captureInFlight) return
        captureInFlight = true
        val config = configProvider()
        val taskId = generateTaskId()
        platform.darwin.dispatch_async(platform.darwin.dispatch_get_main_queue()) {
            captureInFlight = false
            val screenshotPath = ScreenshotCapture.capture(taskId, overlayWindow)
            if (screenshotPath != null) {
                showShakeChooser(taskId, screenshotPath, config)
            } else {
                applyBubbleVisibility()
                logWarning("OverlayWindow", "Screenshot capture failed")
            }
        }
    }

    /** A system action sheet in its own window, at the report sheet's level, tinted with its theme. */
    private fun showShakeChooser(taskId: String, screenshotPath: String, config: DebugFeedbackConfig) {
        val windowScene = findWindowScene() ?: run {
            NSFileManager.defaultManager.removeItemAtPath(screenshotPath, null)
            applyBubbleVisibility()
            return
        }
        val window = UIWindow(windowScene = windowScene)
        SnapbugOwnedWindows.register(window)
        val root = UIViewController(nibName = null, bundle = null).apply {
            view.backgroundColor = UIColor.clearColor
        }
        window.apply {
            setFrame(UIScreen.mainScreen.bounds)
            windowLevel = UIWindowLevelAlert + 190
            backgroundColor = UIColor.clearColor
            rootViewController = root
        }
        window.makeKeyAndVisible()
        chooserWindow = window
        applyBubbleVisibility()

        var handled = false
        fun choose(choice: ShakeChoice?) {
            if (handled) return
            handled = true
            if (!keepsShakeScreenshot(choice)) NSFileManager.defaultManager.removeItemAtPath(screenshotPath, null)
            closeShakeChooserWindow()
            when (choice) {
                ShakeChoice.SCREENSHOT -> showReportSheet(taskId, screenshotPath, config)
                ShakeChoice.VIDEO -> startRecording()
                ShakeChoice.ISSUES -> showIssues()
                // The same screen as the report sheet's Connect link. Closing it (connected, scanned
                // or cancelled) brings the chooser back with its screenshot, like Android.
                ShakeChoice.CONNECT -> showRoomCodeEntry(onClosed = { showShakeChooser(taskId, screenshotPath, config) })
                // The same chat as the report sheet's Ask AI link.
                ShakeChoice.ASK_AI -> showAskAi(screenshotPath = null)
                null -> Unit
            }
        }

        cancelShakeChooser = { choose(null) }
        // Same live state as the report sheet's link row: Connect while not connected, Ask AI once connected.
        val sdk = runCatching { Snapbug.instance }.getOrNull()
        val connected = sdk?.connectionState?.value is SnapbugConnectionState.Connected
        val lobby = sdk?.lobbyPresence?.value
        val manualPairing = sdk?.hasManualPairing == true
        // A system action sheet has no room for a custom view: the green or red dot rides in its subtitle.
        val chooser = UIAlertController.alertControllerWithTitle(
            Strings.chooserTitle,
            message = if (connected) "\uD83D\uDFE2 ${Strings.connected}" else "\uD83D\uDD34 ${Strings.notConnected}",
            preferredStyle = UIAlertControllerStyleActionSheet,
        )
        shakeChoices(connected).forEach { choice ->
            val title = choice.label(lobby, manualPairing)
            chooser.addAction(UIAlertAction.actionWithTitle(title, style = UIAlertActionStyleDefault) { _ -> choose(choice) })
        }
        // Cancel also fires for a tap outside the sheet: either way the screenshot is dropped.
        chooser.addAction(UIAlertAction.actionWithTitle(Strings.cancel, style = UIAlertActionStyleCancel) { _ -> choose(null) })
        val theme = SnapbugDebugFeedbackIos.resolvedSheetTheme()
        val dark = when (theme.mode) {
            ReportSheetMode.DARK -> true
            ReportSheetMode.LIGHT -> false
            ReportSheetMode.SYSTEM -> root.traitCollection.userInterfaceStyle == UIUserInterfaceStyle.UIUserInterfaceStyleDark
        }
        chooser.overrideUserInterfaceStyle =
            if (dark) UIUserInterfaceStyle.UIUserInterfaceStyleDark else UIUserInterfaceStyle.UIUserInterfaceStyleLight
        chooser.view.tintColor = argbToUIColor(theme.colors(dark).accentText.toInt())
        // iPad shows action sheets as popovers: anchor it at the bottom centre, no arrow.
        chooser.popoverPresentationController?.apply {
            sourceView = root.view
            sourceRect = root.view.bounds.useContents { CGRectMake(origin.x + size.width / 2, origin.y + size.height, 0.0, 0.0) }
            permittedArrowDirections = 0u
        }
        root.presentViewController(chooser, animated = true, completion = null)
    }

    private fun closeShakeChooserWindow() {
        cancelShakeChooser = null
        chooserWindow?.let(SnapbugOwnedWindows::unregister)
        chooserWindow?.setHidden(true)
        chooserWindow?.rootViewController = null
        chooserWindow = null
        applyBubbleVisibility()
    }

    /** From outside (overlay hidden): drop the chooser as if cancelled — the screenshot goes too. */
    private fun dismissShakeChooser() {
        chooserWindow?.rootViewController?.presentedViewController?.dismissViewControllerAnimated(false, completion = null)
        cancelShakeChooser?.invoke()
        if (chooserWindow != null) closeShakeChooserWindow()
    }

    // ── Screenshot ──────────────────────────────────────────────────────

    /** Programmatic entry for test automation: same path as a bubble tap. */
    internal fun triggerScreenshot() {
        takeScreenshot()
    }

    private fun takeScreenshot() {
        if (sheetWindow != null || captureInFlight) return
        captureInFlight = true
        val config = configProvider()
        val taskId = generateTaskId()

        platform.darwin.dispatch_async(platform.darwin.dispatch_get_main_queue()) {
            captureInFlight = false
            val screenshotPath = ScreenshotCapture.capture(taskId, overlayWindow)
            if (screenshotPath != null) {
                showReportSheet(taskId, screenshotPath, config)
            } else {
                // capture() hides the bubble during the snapshot; with no snapshot there's no sheet, so restore it as it was.
                applyBubbleVisibility()
                logWarning("OverlayWindow", "Screenshot capture failed")
            }
        }
    }

    private val sheetLinks = SheetLinkActions(
        onIssues = { showIssues() },
        onAskAi = { showAskAi(screenshotPath = null) },
        onConnect = { showRoomCodeEntry() },
    )

    /** Report sheet with a screenshot: the shared `:annotation` sheet + full-SDK slots. */
    private fun showReportSheet(taskId: String, screenshotPath: String, config: DebugFeedbackConfig) {
        // A second report (public triggerScreenshotFlow()) must not orphan the first one's window.
        dismissSheet()
        val image = UIImage.imageWithContentsOfFile(screenshotPath) ?: run {
            applyBubbleVisibility()
            return
        }
        val sheet = ScreenshotReportSheet(
            taskId = taskId,
            screenshotPath = screenshotPath,
            image = image,
            config = config,
            links = sheetLinks,
            // Ask AI right from the editor: the (already marked up) screenshot is the vision input, as on Android.
            onAskAiWithScreenshot = { path -> showAskAi(path) },
            onRecordVideo = { startRecording() },
            onClosed = { closeSheetWindow() },
            onResult = { message -> showToast(message) },
        )
        screenshotSheet = sheet
        presentSheet(sheet.controller)
    }

    /** Sheet with the first frame of the recorded video: description and Send, the video goes whole. */
    private fun showVideoSheet(videoFilePath: String) {
        dismissSheet()
        val sheet = VideoReportSheet(
            videoPath = videoFilePath,
            links = sheetLinks,
            onClosed = { closeSheetWindow() },
            onResult = { message -> showToast(message) },
        )
        videoSheet = sheet
        presentSheet(sheet.controller)
    }

    /**
     * The sheet is a system page sheet presented from the transparent root of its own window. The window is below
     * the link screens (Tasks, Ask AI, Connect: `+200`): they open on top of the sheet,
     * and after closing them the person sees it with the same text.
     */
    private fun presentSheet(controller: UIViewController) {
        val windowScene = findWindowScene() ?: return
        val window = UIWindow(windowScene = windowScene)
        // Register before configuring the window: see the comment in attach().
        SnapbugOwnedWindows.register(window)
        val root = UIViewController(nibName = null, bundle = null).apply {
            view.backgroundColor = UIColor.clearColor
        }
        window.apply {
            setFrame(UIScreen.mainScreen.bounds)
            windowLevel = UIWindowLevelAlert + 190
            backgroundColor = UIColor.clearColor
            rootViewController = root
        }
        window.makeKeyAndVisible()
        sheetWindow = window
        applyBubbleVisibility()
        root.presentViewController(controller, animated = true, completion = null)
    }

    /** The sheet closed by itself (send, ✕, swipe, "Record video"): remove its window. */
    private fun closeSheetWindow() {
        screenshotSheet = null
        videoSheet = null
        sheetWindow?.let(SnapbugOwnedWindows::unregister)
        sheetWindow?.setHidden(true)
        sheetWindow?.rootViewController = null
        sheetWindow = null
        applyBubbleVisibility()
    }

    /** From outside (overlay hidden, new report): close the sheet without animation, dropping the draft. */
    private fun dismissSheet() {
        screenshotSheet?.dispose()
        videoSheet?.dispose()
        // dispose() closes the window via onClosed; this is for the case when the sheet never showed.
        if (sheetWindow != null) closeSheetWindow()
    }

    private fun startRecording() {
        if (isRecording) return
        val dir = NSTemporaryDirectory() + "snapbug-debug-feedback/"
        NSFileManager.defaultManager.createDirectoryAtPath(
            dir, withIntermediateDirectories = true, attributes = null, error = null,
        )
        val outputPath = "${dir}snapbug_video_${currentTimeMillis()}.mp4"
        videoOutputPath = outputPath

        val recorder = ScreenRecorderIos(
            outputPath = outputPath,
            onMaxDurationReached = { stopRecording() },
            onError = { msg ->
                logError("OverlayWindow", "Recording error: $msg")
                onRecordingStopped()
            },
        )
        screenRecorder = recorder

        recorder.start { success ->
            if (success) {
                isRecording = true
                recordingSeconds = 0
                // Recording bubble: by default it appears only now.
                applyBubbleVisibility()
                updateFabRecordingState(true, 0)
                startRecordingTimer()
            } else {
                logWarning("OverlayWindow", "Failed to start recording")
            }
        }
    }

    private fun stopRecording() {
        stopRecordingTimer()
        val recorder = screenRecorder ?: return
        val outputPath = videoOutputPath ?: return
        logWarning("OverlayWindow", "Stopping recording, outputPath=$outputPath")

        // ScreenRecorderIos guarantees main-thread callback;
        // AVAssetWriter ensures the file exists after finishWriting.
        recorder.stop { success ->
            onRecordingStopped()
            logWarning("OverlayWindow", "stopRecording callback success=$success")
            if (success) {
                // First the sheet with a video frame, as on Android.
                showVideoSheet(outputPath)
            } else {
                logWarning("OverlayWindow", "Recording failed, no video file produced")
            }
        }
    }

    private fun onRecordingStopped() {
        isRecording = false
        recordingSeconds = 0
        screenRecorder = null
        updateFabRecordingState(false, 0)
        // Recording ended: by default the bubble goes away.
        applyBubbleVisibility()
    }

    private fun startRecordingTimer() {
        stopRecordingTimer()
        recordingTimer = NSTimer.scheduledTimerWithTimeInterval(1.0, repeats = true) { _ ->
            recordingSeconds++
            updateFabRecordingState(true, recordingSeconds)
        }
    }

    private fun stopRecordingTimer() {
        recordingTimer?.invalidate()
        recordingTimer = null
    }

    private fun updateFabRecordingState(recording: Boolean, seconds: Int) {
        val fabVC = overlayWindow?.rootViewController as? FabViewController ?: return
        fabVC.setRecordingState(recording, seconds)
    }

    /** The bubble comes back when the Snapbug screen is closed, but not on top of an open sheet. */
    private fun restoreBubble() {
        applyBubbleVisibility()
    }

    private fun showQrScanner(onClosed: (() -> Unit)? = null) {
        val windowScene = findWindowScene() ?: run { onClosed?.invoke(); return }

        val scannerVC = QrScannerViewController(
            onResult = { qrString ->
                dismissQrScanner()
                val info = parseConnectionUrl(qrString)
                if (info != null) {
                    try {
                        val snapbug = Snapbug.instance
                        if (snapbug != null) {
                            if (info.relayHost != null && info.roomCode != null) {
                                snapbug.updateRelay(
                                    relayHost = info.relayHost,
                                    roomCode = info.roomCode,
                                    serverHost = info.host,
                                )
                            } else if (info.host != null) {
                                snapbug.updateServerHost(info.host)
                            }
                        } else if (info.host != null) {
                            SnapbugApp.instance?.updateServerHost(info.host)
                        }
                    } catch (_: Exception) {
                    }
                }
                onClosed?.invoke()
            },
            onDismiss = {
                dismissQrScanner()
                onClosed?.invoke()
            },
        )

        val window = UIWindow(windowScene = windowScene)
        // Register before configuring the window: see the comment in attach().
        SnapbugOwnedWindows.register(window)
        window.apply {
            setFrame(UIScreen.mainScreen.bounds)
            windowLevel = UIWindowLevelAlert + 200
            backgroundColor = UIColor.blackColor
            rootViewController = scannerVC
            setHidden(false)
        }
        window.makeKeyAndVisible()
        qrScannerWindow = window
        applyBubbleVisibility()
    }

    private fun dismissQrScanner() {
        qrScannerWindow?.let(SnapbugOwnedWindows::unregister)
        qrScannerWindow?.setHidden(true)
        qrScannerWindow?.rootViewController = null
        qrScannerWindow = null
        restoreBubble()
    }

    /**
     * Manual room-code entry, the iOS counterpart of Android's RoomCodeActivity: same
     * 1-2-3 setup instructions, same six digit cells, the same "scan QR" shortcut and the
     * same automatic connect once the sixth digit lands.
     */
    private fun showRoomCodeEntry(onClosed: (() -> Unit)? = null) {
        val windowScene = findWindowScene() ?: run { onClosed?.invoke(); return }
        val sdk = runCatching { Snapbug.instance }.getOrNull()
        val manualPairing = sdk?.hasManualPairing == true
        fun close() {
            dismissRoomCodeEntry()
            onClosed?.invoke()
        }
        val vc = RoomCodeViewController(
            onScanQr = {
                dismissRoomCodeEntry()
                showQrScanner(onClosed)
            },
            onConnect = { code ->
                // No relay host: a hand-typed code does not say which relay minted it, so the
                // SDK tries the known ones for it instead of making the user pick.
                runCatching {
                    Snapbug.instance?.updateRelay(relayHost = null, roomCode = code)
                }
                close()
            },
            onCancel = { close() },
            lobbyStatus = sdk?.lobbyPresence?.value?.let { lobby ->
                lobbyStatusText(lobby, sdk.connectionState.value is SnapbugConnectionState.Connected, manualPairing)
            },
            onForgetManual = if (manualPairing) {
                {
                    runCatching { Snapbug.instance?.updateRelay(relayHost = null, roomCode = null) }
                    close()
                }
            } else null,
        )
        val window = UIWindow(windowScene = windowScene)
        // Register before configuring the window: see the comment in attach().
        SnapbugOwnedWindows.register(window)
        window.apply {
            setFrame(UIScreen.mainScreen.bounds)
            windowLevel = UIWindowLevelAlert + 200
            backgroundColor = UIColor.clearColor
            rootViewController = vc
        }
        window.makeKeyAndVisible()
        roomCodeWindow = window
        applyBubbleVisibility()
    }

    private fun dismissRoomCodeEntry() {
        roomCodeWindow?.let(SnapbugOwnedWindows::unregister)
        roomCodeWindow?.setHidden(true)
        roomCodeWindow?.rootViewController = null
        roomCodeWindow = null
        applyBubbleVisibility()
    }

    /**
     * Chat with the inspector's AI about this app, the counterpart of Android's
     * `AskAiActivity`. [screenshotPath], when present, is sent as the vision input —
     * that is the "Ask AI" button on the annotation screen.
     */
    internal fun showAskAi(screenshotPath: String?) {
        val windowScene = findWindowScene() ?: return
        dismissAskAi()
        val vc = AskAiViewController(
            screenNameProvider = { configProvider().screenNameProvider?.invoke() },
            screenshotPath = screenshotPath,
            onBack = { dismissAskAi() },
        )
        val window = UIWindow(windowScene = windowScene)
        // Register before configuring the window: see the comment in attach().
        SnapbugOwnedWindows.register(window)
        window.apply {
            setFrame(UIScreen.mainScreen.bounds)
            windowLevel = UIWindowLevelAlert + 200
            backgroundColor = UIColor.systemBackgroundColor
            rootViewController = vc
        }
        window.makeKeyAndVisible()
        askAiWindow = window
        applyBubbleVisibility()
    }

    private fun dismissAskAi() {
        (askAiWindow?.rootViewController as? AskAiViewController)?.dispose()
        askAiWindow?.let(SnapbugOwnedWindows::unregister)
        askAiWindow?.setHidden(true)
        askAiWindow?.rootViewController = null
        askAiWindow = null
        applyBubbleVisibility()
    }

    /** Locally saved reports, the counterpart of Android's `IssuesActivity`. */
    private fun showIssues() {
        val windowScene = findWindowScene() ?: return
        dismissIssues()
        val vc = IssuesViewController(onBack = { dismissIssues() })
        val window = UIWindow(windowScene = windowScene)
        // Register before configuring the window: see the comment in attach().
        SnapbugOwnedWindows.register(window)
        window.apply {
            setFrame(UIScreen.mainScreen.bounds)
            windowLevel = UIWindowLevelAlert + 200
            backgroundColor = UIColor.systemBackgroundColor
            rootViewController = vc
        }
        window.makeKeyAndVisible()
        issuesWindow = window
        applyBubbleVisibility()
    }

    private fun dismissIssues() {
        (issuesWindow?.rootViewController as? IssuesViewController)?.dispose()
        issuesWindow?.let(SnapbugOwnedWindows::unregister)
        issuesWindow?.setHidden(true)
        issuesWindow?.rootViewController = null
        issuesWindow = null
        applyBubbleVisibility()
    }

    /**
     * Brief self-dismissing banner, iOS's stand-in for Android's Toast. Lives in its own
     * window so it shows over the host app's UI the way the bubble does, and never steals
     * touches — it is purely informational.
     */
    private fun showToast(text: String) {
        val windowScene = findWindowScene() ?: return
        dismissToast()

        val screenW = UIScreen.mainScreen.bounds.useContents { size.width }
        val screenH = UIScreen.mainScreen.bounds.useContents { size.height }
        val width = minOf(screenW - 48.0, 340.0)

        val label = UILabel().apply {
            this.text = text
            font = UIFont.systemFontOfSize(14.0)
            textColor = UIColor.whiteColor
            textAlignment = NSTextAlignmentCenter
            numberOfLines = 3
            backgroundColor = UIColor.blackColor.colorWithAlphaComponent(0.85)
            layer.cornerRadius = 12.0
            clipsToBounds = true
        }
        val height = 64.0
        val window = UIWindow(windowScene = windowScene).apply {
            setFrame(CGRectMake((screenW - width) / 2, screenH - height - 80.0, width, height))
            windowLevel = UIWindowLevelAlert + 300
            backgroundColor = UIColor.clearColor
            userInteractionEnabled = false
            rootViewController = UIViewController(nibName = null, bundle = null).apply {
                view.backgroundColor = UIColor.clearColor
                view.addSubview(label)
                label.setFrame(CGRectMake(0.0, 0.0, width, height))
            }
            setHidden(false)
        }
        toastWindow = window

        NSTimer.scheduledTimerWithTimeInterval(
            interval = 4.0,
            repeats = false,
        ) { _ -> dismissToast() }
    }

    private fun dismissToast() {
        toastWindow?.setHidden(true)
        toastWindow?.rootViewController = null
        toastWindow = null
    }

    private fun findWindowScene(): UIWindowScene? {
        val scenes = UIApplication.sharedApplication.connectedScenes as? Set<*> ?: return null
        for (scene in scenes) {
            if (scene is UIWindowScene) return scene
        }
        return null
    }
}

/**
 * UIViewController that hosts the draggable bubble: idle (brand fill + bug glyph) and recording
 * (red + elapsed timer). It only reports the gestures; what they do is [bubbleActionFor].
 */
internal class FabViewController(
    private val onTap: () -> Unit,
    /** The drag passed the threshold: show the dismiss target cross. */
    private val onDragStart: () -> Unit = {},
    private val onDrag: (dx: Double, dy: Double) -> Unit = { _, _ -> },
    /** Drag finished; `cancelled` means the system took over the gesture. */
    private val onDragEnded: (cancelled: Boolean) -> Unit = {},
    /** Holding the bubble and releasing before 2 s takes a screenshot, as on Android. */
    private val onLongPress: () -> Unit = {},
    /** Holding without movement for 2 s starts screen recording, as on Android. */
    private val onHoldRecord: () -> Unit = {},
    /** `false`: a hold stays a regular tap (recording in progress). */
    private val canLongPress: () -> Boolean = { true },
) : UIViewController(nibName = null, bundle = null), UIGestureRecognizerDelegateProtocol {

    private lateinit var fabButton: UIButton
    /** Circular gradient fill; a plain background image would not be clipped to the circle. */
    private lateinit var fabBackground: UIImageView
    private lateinit var glyphLayer: CAShapeLayer
    private lateinit var dotLayer: CAShapeLayer
    private var timerLabel: UILabel? = null

    /**
     * Android ignores sub-threshold drags so a sloppy tap still opens the report, and snaps
     * the bubble to the nearest edge on release (`BaseBubbleService.DRAG_THRESHOLD_SQ`).
     * Mirror both so the bubble cannot be stranded mid-screen or off it.
     *
     * The threshold is on the *total* displacement, like Android's `rawX - initialTouchX`.
     * Summing each increment's square instead let a slow drag stay under it however far the
     * bubble travelled — no snap fired and the bubble was left wherever the finger dropped it,
     * possibly half off the screen.
     */
    private var dragTotalX = 0.0
    private var dragTotalY = 0.0
    private var dragStarted = false

    override fun viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = UIColor.clearColor

        fabButton = UIButton.buttonWithType(UIButtonTypeCustom) as UIButton
        fabButton.apply {
            layer.cornerRadius = BUBBLE_SIZE / 2
            layer.shadowColor = UIColor.blackColor.CGColor
            layer.shadowOpacity = 0.3f
            layer.shadowOffset = CGSizeMake(0.0, 2.0)
            layer.shadowRadius = 4.0
            setUserInteractionEnabled(true)
            addTarget(
                target = this@FabViewController,
                action = NSSelectorFromString("fabTapped"),
                forControlEvents = UIControlEventTouchUpInside,
            )
        }

        // Brand gradient, same spring-green ramp as Android's BubbleView. Drawn into an
        // image rather than a CAGradientLayer: passing CGColor pointers through the
        // layer's `colors` list does not survive the Kotlin/Native bridge and the bubble
        // rendered fully transparent.
        fabBackground = UIImageView().apply {
            layer.cornerRadius = BUBBLE_SIZE / 2
            clipsToBounds = true
            setUserInteractionEnabled(false)
        }
        fabButton.addSubview(fabBackground)
        applyIdleBackground()

        glyphLayer = CAShapeLayer().apply { fillColor = UIColor.whiteColor.CGColor }
        fabButton.layer.addSublayer(glyphLayer)

        dotLayer = CAShapeLayer().apply {
            strokeColor = UIColor.whiteColor.CGColor
            lineWidth = 2.0
            fillColor = dotColor(ConnectionDot.OFFLINE).CGColor
        }
        fabButton.layer.addSublayer(dotLayer)

        view.addSubview(fabButton)

        fabButton.addGestureRecognizer(
            UIPanGestureRecognizer(target = this, action = NSSelectorFromString("handlePan:")),
        )
        // Tap, drag and hold share one touch without extra logic: recognizers
        // of one view are mutually exclusive. Pan starts after ~10pt, so the hold fails then
        // (and itself doesn't tolerate movement beyond allowableMovement); once the hold fires, the pan won't
        // start, and the button gets touchesCancelled, so there's no tap.
        longPress = UILongPressGestureRecognizer(
            target = this,
            action = NSSelectorFromString("handleLongPress:"),
        ).apply {
            minimumPressDuration = LONG_PRESS_SECONDS
            delegate = this@FabViewController
        }
        fabButton.addGestureRecognizer(longPress)
    }

    private lateinit var longPress: UILongPressGestureRecognizer
    /** What to do with a hold: the rule is shared with Android ([BubbleHold]); here only the timer and UIKit events. */
    private val hold = BubbleHold(DRAG_THRESHOLD_SQ.toFloat())
    private var holdRecordTimer: NSTimer? = null

    override fun gestureRecognizerShouldBegin(gestureRecognizer: UIGestureRecognizer): Boolean =
        gestureRecognizer != longPress || canLongPress()

    @ObjCAction
    fun handleLongPress(gesture: UILongPressGestureRecognizer) {
        // The bubble window doesn't move during a hold (pan won't start), so coordinates in it are comparable.
        val (x, y) = gesture.locationInView(null).useContents { x.toFloat() to y.toFloat() }
        when (gesture.state) {
            UIGestureRecognizerStateBegan -> {
                UIImpactFeedbackGenerator(style = UIImpactFeedbackStyle.UIImpactFeedbackStyleMedium).impactOccurred()
                hold.begin(x, y)
                holdRecordTimer?.invalidate()
                holdRecordTimer = NSTimer.scheduledTimerWithTimeInterval(
                    (BUBBLE_HOLD_RECORD_MS - BUBBLE_HOLD_SCREENSHOT_MS) / 1000.0,
                    repeats = false,
                ) { _ ->
                    holdRecordTimer = null
                    if (hold.recordTimeout()) {
                        UIImpactFeedbackGenerator(style = UIImpactFeedbackStyle.UIImpactFeedbackStyleHeavy).impactOccurred()
                        onHoldRecord()
                    }
                }
            }
            UIGestureRecognizerStateChanged -> hold.move(x, y)
            UIGestureRecognizerStateEnded -> {
                holdRecordTimer?.invalidate()
                holdRecordTimer = null
                if (hold.release() == BubbleHold.Release.SCREENSHOT) onLongPress()
            }
            UIGestureRecognizerStateCancelled, UIGestureRecognizerStateFailed -> {
                holdRecordTimer?.invalidate()
                holdRecordTimer = null
                hold.cancel()
            }
            else -> Unit
        }
    }

    override fun viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        val vw = view.bounds.useContents { size.width }
        val vh = view.bounds.useContents { size.height }
        fabButton.setFrame(CGRectMake(0.0, 0.0, vw, vh))
        fabBackground.setFrame(CGRectMake(0.0, 0.0, vw, vh))
        fabBackground.layer.cornerRadius = vw / 2

        val inset = (vw - GLYPH_SIZE) / 2
        glyphLayer.setFrame(CGRectMake(inset, inset, GLYPH_SIZE, GLYPH_SIZE))
        glyphLayer.path = bugGlyphPath(GLYPH_SIZE)

        dotLayer.setFrame(CGRectMake(vw - DOT_SIZE - 2.0, 2.0, DOT_SIZE, DOT_SIZE))
        dotLayer.path = UIBezierPath.bezierPathWithOvalInRect(
            CGRectMake(1.0, 1.0, DOT_SIZE - 2.0, DOT_SIZE - 2.0),
        ).CGPath
    }

    private fun applyIdleBackground() {
        val gradient = BUBBLE_GRADIENT
        if (gradient != null) {
            fabBackground.image = gradient
            fabBackground.backgroundColor = UIColor.clearColor
        } else {
            fabBackground.backgroundColor = SnapbugAccent
        }
        fabBackground.setHidden(false)
    }

    /** Live connection indicator, mirroring the 14dp dot Android draws on the bubble. */
    fun setConnectionDot(dot: ConnectionDot) {
        if (!::dotLayer.isInitialized) return
        dotLayer.fillColor = dotColor(dot).CGColor
    }

    private fun dotColor(dot: ConnectionDot): UIColor = when (dot) {
        ConnectionDot.CONNECTED -> SnapbugStatusConnected
        ConnectionDot.CONNECTING -> SnapbugStatusReconnecting
        ConnectionDot.OFFLINE -> SnapbugInk.colorWithAlphaComponent(0.35)
        ConnectionDot.ERROR -> SnapbugStatusDisconnected
    }

    /**
     * Switches the FAB between idle and recording: red fill, glyph replaced by the elapsed
     * timer, plus the same alpha pulse Android runs while recording.
     */
    fun setRecordingState(recording: Boolean, seconds: Int) {
        if (recording) {
            fabBackground.setHidden(true)
            glyphLayer.setHidden(true)
            fabButton.backgroundColor = RECORDING_RED
            startPulse()
            if (timerLabel == null) {
                val label = UILabel().apply {
                    textColor = UIColor.whiteColor
                    font = UIFont.monospacedDigitSystemFontOfSize(12.0, weight = UIFontWeightBold)
                    textAlignment = NSTextAlignmentCenter
                    backgroundColor = UIColor.clearColor
                }
                fabButton.addSubview(label)
                timerLabel = label
            }
            val mins = seconds / 60
            val secs = seconds % 60
            timerLabel?.text = "$mins:${secs.toString().padStart(2, '0')}"
            val vw = view.bounds.useContents { size.width }
            val vh = view.bounds.useContents { size.height }
            timerLabel?.setFrame(CGRectMake(0.0, 0.0, vw, vh))
            timerLabel?.setHidden(false)
        } else {
            stopPulse()
            glyphLayer.setHidden(false)
            fabButton.backgroundColor = UIColor.clearColor
            applyIdleBackground()
            timerLabel?.setHidden(true)
        }
    }

    private fun startPulse() {
        if (fabButton.layer.animationForKey(PULSE_KEY) != null) return
        val pulse = CABasicAnimation.animationWithKeyPath("opacity").apply {
            setFromValue(1.0)
            setToValue(0.7)
            duration = 0.6
            autoreverses = true
            repeatCount = Float.MAX_VALUE
        }
        fabButton.layer.addAnimation(pulse, forKey = PULSE_KEY)
    }

    private fun stopPulse() {
        fabButton.layer.removeAnimationForKey(PULSE_KEY)
        fabButton.layer.opacity = 1.0f
    }

    @ObjCAction
    fun fabTapped() {
        onTap()
    }

    @ObjCAction
    fun handlePan(gesture: UIPanGestureRecognizer) {
        val translation = gesture.translationInView(view)
        val tx = translation.useContents { x }
        val ty = translation.useContents { y }

        when (gesture.state) {
            UIGestureRecognizerStateBegan -> {
                dragTotalX = 0.0
                dragTotalY = 0.0
                dragStarted = false
            }
            UIGestureRecognizerStateChanged -> {
                dragTotalX += tx
                dragTotalY += ty
                if (!dragStarted && dragTotalX * dragTotalX + dragTotalY * dragTotalY >= DRAG_THRESHOLD_SQ) {
                    dragStarted = true
                    onDragStart()
                }
                onDrag(tx, ty)
            }
            UIGestureRecognizerStateEnded, UIGestureRecognizerStateCancelled -> {
                if (dragStarted) onDragEnded(gesture.state == UIGestureRecognizerStateCancelled)
                dragTotalX = 0.0
                dragTotalY = 0.0
                dragStarted = false
            }
            else -> Unit
        }
        gesture.setTranslation(CGPointMake(0.0, 0.0), inView = view)
    }

}

/** Up to 30 s of waiting for `Snapbug.instance`; it normally lands in milliseconds. */
private const val SDK_WAIT_ATTEMPTS = 150
private const val SDK_WAIT_INTERVAL_MS = 200L

private const val BUBBLE_SIZE = 56.0
private const val GLYPH_SIZE = 30.0
private const val DOT_SIZE = 14.0
private const val DRAG_THRESHOLD_SQ = 625.0 // 25pt, same as Android
/** [BUBBLE_HOLD_SCREENSHOT_MS]: same as Android and the system default of UILongPressGestureRecognizer. */
private const val LONG_PRESS_SECONDS = BUBBLE_HOLD_SCREENSHOT_MS / 1000.0
private const val PULSE_KEY = "snapbug-fab-pulse"

/** Constant image, rendered once rather than per recording stop. */
private val BUBBLE_GRADIENT: UIImage? by lazy { makeCtaGradientImage(BUBBLE_SIZE, BUBBLE_SIZE) }

// Kotlin/Native forbids fields in a companion of an ObjC subclass, so these live at file level.
private val RECORDING_RED = SnapbugError

/**
 * Simplified Material `bug_report` silhouette scaled into a [size]×[size] box, so the iOS
 * bubble carries the same white vector glyph as Android instead of a 🐞 emoji.
 */
private fun bugGlyphPath(size: Double): CGPathRef? {
    val s = size / 24.0
    val path = UIBezierPath()
    path.appendPath(
        UIBezierPath.bezierPathWithRoundedRect(
            CGRectMake(7.0 * s, 8.0 * s, 10.0 * s, 12.0 * s),
            cornerRadius = 5.0 * s,
        ),
    )
    path.appendPath(UIBezierPath.bezierPathWithOvalInRect(CGRectMake(9.0 * s, 3.5 * s, 6.0 * s, 6.0 * s)))
    listOf(9.5, 13.0, 16.5).forEach { y ->
        path.appendPath(UIBezierPath.bezierPathWithRect(CGRectMake(2.5 * s, y * s, 5.0 * s, 1.6 * s)))
        path.appendPath(UIBezierPath.bezierPathWithRect(CGRectMake(16.5 * s, y * s, 5.0 * s, 1.6 * s)))
    }
    return path.CGPath
}

/**
 * Dismiss target cross at the bottom of the screen while the bubble is dragged:
 * the twin of Android `DismissTargetView`: a calm circle while the bubble is far; red and bigger
 * when releasing would hide it. Takes no touches (window `userInteractionEnabled = false`).
 */
private class DismissTargetViewController : UIViewController(nibName = null, bundle = null) {
    private val circle = CAShapeLayer()
    private val cross = CAShapeLayer()

    override fun viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = UIColor.clearColor
        view.layer.addSublayer(circle)
        view.layer.addSublayer(cross)
        setHighlighted(false)
    }

    override fun viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        val side = view.bounds.useContents { min(size.width, size.height) }
        // Headroom for the hover enlargement: the target window doesn't grow with it.
        val r = side / 2 / DISMISS_HIGHLIGHT_SCALE - 1.5
        val c = side / 2
        circle.frame = view.bounds
        circle.path = UIBezierPath.bezierPathWithOvalInRect(CGRectMake(c - r, c - r, r * 2, r * 2)).CGPath
        val arm = r * 0.36
        cross.frame = view.bounds
        cross.path = UIBezierPath().apply {
            moveToPoint(CGPointMake(c - arm, c - arm))
            addLineToPoint(CGPointMake(c + arm, c + arm))
            moveToPoint(CGPointMake(c + arm, c - arm))
            addLineToPoint(CGPointMake(c - arm, c + arm))
        }.CGPath
        cross.strokeColor = UIColor.whiteColor.CGColor
        cross.lineWidth = 2.5
        cross.lineCap = platform.QuartzCore.kCALineCapRound
    }

    fun setHighlighted(on: Boolean) {
        circle.fillColor = (if (on) SnapbugError else SnapbugInk.colorWithAlphaComponent(0.92)).CGColor
        circle.strokeColor = (if (on) UIColor.clearColor else UIColor.whiteColor.colorWithAlphaComponent(0.3)).CGColor
        circle.lineWidth = 1.5
        val scale = if (on) DISMISS_HIGHLIGHT_SCALE else 1.0
        UIView.animateWithDuration(0.12) {
            view.setTransform(platform.CoreGraphics.CGAffineTransformMakeScale(scale, scale))
        }
    }
}

private const val DISMISS_HIGHLIGHT_SCALE = 1.2

/**
 * Renders the vertical spring-green CTA gradient (Figma "Send to Inspector" pill:
 * #6EE7A0 → #22C55E → #16A34A → #006E2F) into a UIImage for a button background.
 * Built via CGGradientCreateWithColorComponents to avoid bridging CGColorRefs
 * into an NSArray (CAGradientLayer.colors) from Kotlin/Native.
 */
private fun makeCtaGradientImage(width: Double, height: Double): UIImage? {
    UIGraphicsBeginImageContextWithOptions(CGSizeMake(width, height), false, 0.0)
    val ctx = UIGraphicsGetCurrentContext()
    if (ctx == null) {
        UIGraphicsEndImageContext()
        return null
    }
    memScoped {
        val stops = listOf(
            doubleArrayOf(0x6E / 255.0, 0xE7 / 255.0, 0xA0 / 255.0),
            doubleArrayOf(0x22 / 255.0, 0xC5 / 255.0, 0x5E / 255.0),
            doubleArrayOf(0x16 / 255.0, 0xA3 / 255.0, 0x4A / 255.0),
            doubleArrayOf(0x00 / 255.0, 0x6E / 255.0, 0x2F / 255.0),
        )
        val components = allocArray<CGFloatVar>(stops.size * 4)
        stops.forEachIndexed { i, rgb ->
            components[i * 4] = rgb[0]
            components[i * 4 + 1] = rgb[1]
            components[i * 4 + 2] = rgb[2]
            components[i * 4 + 3] = 1.0
        }
        val locations = allocArray<CGFloatVar>(stops.size)
        locations[0] = 0.0
        locations[1] = 0.28
        locations[2] = 0.6
        locations[3] = 1.0
        val space = CGColorSpaceCreateDeviceRGB()
        val gradient = CGGradientCreateWithColorComponents(space, components, locations, stops.size.toULong())
        CGContextDrawLinearGradient(
            ctx, gradient,
            CGPointMake(0.0, 0.0), CGPointMake(0.0, height),
            0u,
        )
        CGGradientRelease(gradient)
        CGColorSpaceRelease(space)
    }
    val image = UIGraphicsGetImageFromCurrentImageContext()
    UIGraphicsEndImageContext()
    return image
}

