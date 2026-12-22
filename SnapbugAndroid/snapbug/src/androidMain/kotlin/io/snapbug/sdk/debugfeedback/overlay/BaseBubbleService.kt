package io.snapbug.sdk.debugfeedback.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.ui.graphics.toArgb
import io.snapbug.sdk.R
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConnectionError
import io.snapbug.sdk.SnapbugConnectionState
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk
import io.snapbug.sdk.debugfeedback.internal.BUBBLE_HOLD_RECORD_MS
import io.snapbug.sdk.debugfeedback.internal.BUBBLE_HOLD_SCREENSHOT_MS
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.tokens.SnapbugColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Base foreground [Service] that manages a floating bubble overlay via [WindowManager].
 *
 * The bubble is draggable and snaps to the nearest screen edge. With
 * [BubbleServiceConfig.tapOpensMenu] a tap opens the action menu ([buildMenuItems]); otherwise a
 * tap or a 0.5 s hold takes a screenshot ([onBubbleTap] → [onScreenshotCaptured]), a 2 s hold
 * starts screen recording, and a tap while recording stops it ([onBubbleTapWhileRecording]).
 * While the bubble is dragged a ✕ target shows at the bottom of the screen; dropping it there
 * hides the overlay ([closeOverlayByUser]). During recording the bubble turns red and shows an
 * elapsed-time counter.
 *
 * [alwaysShowBubble] controls when the bubble is on screen: `true` keeps it up the whole time
 * the service runs; `false` draws it only while recording. Either way it hides while one of
 * Snapbug's own screens is in front.
 *
 * Subclasses must override the factory methods to provide their own config,
 * screenshot/recording strategies, and result handling.
 */
abstract class BaseBubbleService : Service() {

    protected var windowManager: WindowManager? = null
    protected var bubbleView: BubbleView? = null
    /**
     * ✕ target at the bottom of the screen. The window is added before the bubble so the bubble
     * is drawn over it, and is only shown/hidden while dragging: the bubble can't be re-raised
     * mid-gesture, because detaching its window cancels the touch.
     */
    private var dismissTarget: DismissTargetView? = null

    private var menuView: BubbleMenuView? = null
    /** `eventTime` of the outside touch that closed the menu, so the same tap does not reopen it. */
    private var menuClosedByOutsideTouchAt = Long.MIN_VALUE
    /** Screen width the button is currently placed for: [keepBubbleOnScreen] uses it to tell its side. */
    private var bubbleScreenWidth = 0

    protected var isRecording = false
    protected var recordingSeconds = 0

    protected val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    protected val handler = Handler(Looper.getMainLooper())
    protected var timerRunnable: Runnable? = null

    private lateinit var config: BubbleServiceConfig
    private var screenshotStrategy: ScreenshotStrategy? = null
    private var recordingStrategy: RecordingStrategy? = null

    /** True while one of Snapbug's own full-screen Activities is in the foreground. */
    private var ownUiVisible = false

    /** Whether to show the bubble when nothing is recording; `false` — only while recording. */
    protected open val alwaysShowBubble: Boolean get() = true

    /** True while a screen capture is in flight (the bubble must stay out of the shot). */
    private var capturing = false

    /**
     * Keeps the bubble out of Snapbug's own UI. It is a system overlay, so without this it
     * floats above the report sheet / annotation editor / Issues / Ask AI and both covers
     * content and steals taps meant for the screen underneath.
     */
    private val ownUiTracker = object : android.app.Application.ActivityLifecycleCallbacks {
        /**
         * Our own resumed screens, tracked by identity rather than a counter: a counter drifts when
         * a screen resumes before the callbacks are registered or is replaced via `CLEAR_TASK`.
         */
        private val resumedOwn = java.util.Collections.newSetFromMap(java.util.WeakHashMap<android.app.Activity, Boolean>())

        override fun onActivityResumed(activity: android.app.Activity) {
            if (activity !is SnapbugOwnUi) return
            resumedOwn += activity
            ownUiVisible = true
            applyBubbleVisibility()
        }

        override fun onActivityPaused(activity: android.app.Activity) {
            if (activity !is SnapbugOwnUi) return
            resumedOwn -= activity
            ownUiVisible = resumedOwn.isNotEmpty()
            applyBubbleVisibility()
        }

        override fun onActivityCreated(activity: android.app.Activity, savedInstanceState: android.os.Bundle?) = Unit
        override fun onActivityStarted(activity: android.app.Activity) = Unit
        override fun onActivityStopped(activity: android.app.Activity) = Unit
        override fun onActivitySaveInstanceState(activity: android.app.Activity, outState: android.os.Bundle) = Unit
        override fun onActivityDestroyed(activity: android.app.Activity) {
            if (activity !is SnapbugOwnUi || activity !in resumedOwn) return
            resumedOwn -= activity
            ownUiVisible = resumedOwn.isNotEmpty()
            applyBubbleVisibility()
        }
    }

    /**
     * Single place that decides bubble visibility. In the recording-only mode the bubble window
     * is added on the first recording, and only with the overlay permission — without it the
     * recording runs with the notification's Stop.
     */
    protected fun applyBubbleVisibility() {
        val visible = bubbleVisible(
            alwaysShowBubble = alwaysShowBubble,
            isRecording = isRecording,
            snapbugScreenInFront = ownUiVisible,
            capturing = capturing,
        )
        if (visible && bubbleView == null) addBubbleWindow()
        bubbleView?.visibility = if (visible) View.VISIBLE else View.INVISIBLE
        if (!visible) {
            hideDismissTarget()
            hideMenu()
        }
    }

    /** Provides the service configuration. Called once in [onCreate]. */
    protected abstract fun createConfig(): BubbleServiceConfig

    /** Creates the screenshot strategy. Called once in [onCreate]. */
    protected abstract fun createScreenshotStrategy(): ScreenshotStrategy

    /** Creates the recording strategy. Called once in [onCreate]. */
    protected abstract fun createRecordingStrategy(): RecordingStrategy

    /** Called when a screenshot has been captured successfully. */
    protected abstract fun onScreenshotCaptured(result: ScreenshotResult)

    /** Called when a video recording has been completed. */
    protected abstract fun onRecordingCompleted(videoPath: String)

    /** Returns the action string used to start the service. */
    protected abstract fun actionStart(): String

    /** Returns the action string used to stop the service. */
    protected abstract fun actionStop(): String

    /**
     * Tap or 0.5 s hold on the bubble, as well as [ACTION_OPEN_MENU] (shake, app icon shortcut):
     * screenshot → [onScreenshotCaptured].
     */
    protected open fun onBubbleTap() {
        takeScreenshot()
    }

    /**
     * Bubble menu items ([BubbleServiceConfig.tapOpensMenu]). By default — what makes sense over
     * someone else's app: screenshot, screen recording, issues, close. Issues is where the
     * bubble's badge (reports awaiting a decision) leads, so it has to be reachable from here.
     */
    protected open fun buildMenuItems(): List<MenuItem> = listOf(
        MenuItem(
            iconRes = R.drawable.snapbug_ic_camera,
            label = Strings.menuScreenshot,
            onClick = {
                hideMenu()
                takeScreenshot()
            },
        ),
        MenuItem(
            iconRes = R.drawable.snapbug_ic_record,
            iconTint = MENU_ICON_TINT_RECORD,
            label = Strings.menuRecord,
            onClick = {
                hideMenu()
                startRecording()
            },
        ),
        MenuItem(
            iconRes = R.drawable.snapbug_ic_clipboard,
            label = Strings.menuIssues,
            onClick = {
                hideMenu()
                openIssues()
            },
        ),
        MenuItem(
            iconRes = R.drawable.snapbug_ic_close,
            label = Strings.menuClose,
            onClick = {
                hideMenu()
                closeOverlayByUser()
            },
        ),
    )

    /** Called when the bubble is tapped while recording: stops it (the SDK then shows the video sheet). */
    protected open fun onBubbleTapWhileRecording() {
        stopRecording()
    }

    /** The bubble was dropped on the ✕: show a hint on how to bring it back, then stop the service. */
    protected fun closeOverlayByUser() {
        // Both hint variants must be true right now, not merely "available in principle":
        // isArmed() accounts for the host being in the foreground, and the shortcut hint checks
        // that a shortcut is actually registered, not just that the host could have enabled it.
        Toast.makeText(this, overlayHiddenHint(), Toast.LENGTH_LONG).show()
        SnapbugDebugFeedbackSdk.onOverlayClosedByUser()
        stopSelfService()
    }

    /**
     * Hint shown after the bubble was dropped on the ✕: how to bring it back. By default — the SDK
     * paths (shake, app icon shortcut). Override if the app has its own way to bring it back.
     */
    protected open fun overlayHiddenHint(): String = when {
        SnapbugDebugFeedbackSdk.shakeController().isArmed() -> Strings.overlayHiddenShakeHint
        SnapbugDebugFeedbackSdk.hasRegisteredHomeScreenShortcut() -> Strings.overlayHiddenShortcutHint
        else -> Strings.overlayHiddenNoRecoveryHint
    }

    /**
     * Hook called during [onStartCommand] with [ACTION_START].
     * Override to perform setup (e.g. MediaProjection initialization).
     */
    protected open fun onServiceStartAction(intent: Intent) {}

    /**
     * Hook called during [onStartCommand] with [ACTION_STOP], before cleanup.
     * Override for additional teardown (e.g. releasing MediaProjection).
     */
    protected open fun onServiceStopAction() {}

    /**
     * Called when recording should be started.
     * Override to customize pre-start behavior (e.g. checking projection availability).
     * Default implementation starts recording via the strategy.
     */
    protected open fun startRecording() {
        if (isRecording) return
        hideMenu()
        promoteToRecordingForegroundType()
        recordingStrategy?.start(this)
        isRecording = true
        recordingSeconds = 0
        // Add the bubble before the state change: in recording-only mode there is no window yet.
        applyBubbleVisibility()
        bubbleView?.state = BubbleView.State.RECORDING
        bubbleView?.recordingSeconds = 0
        updateNotification()
        startTimer()
    }

    /**
     * Called when recording should be stopped.
     * Override to customize stop behavior.
     *
     * The base implementation delegates to the recording strategy. UI state reset happens
     * when the strategy fires [RecordingEvent.Stopped] (or [RecordingEvent.Completed] /
     * [RecordingEvent.Error]) via the event listener.
     */
    protected open fun stopRecording() {
        if (!isRecording) return
        stopTimer()
        recordingStrategy?.stop(this)
    }

    /**
     * Re-declares the service with [BubbleServiceConfig.recordingForegroundServiceTypes] so the
     * mic keeps producing sound once the recorded app takes the foreground. Android 14+ mutes
     * mic capture held by a foreground service that is not typed `microphone`; before 14 the
     * type is irrelevant, so this is a no-op there.
     *
     * The microphone bit is dropped when RECORD_AUDIO is missing — declaring a `microphone`
     * FGS without the runtime permission throws SecurityException on API 34+.
     */
    private fun promoteToRecordingForegroundType() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val types = config.recordingForegroundServiceTypes ?: return
        val micGranted = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        val effective = if (micGranted) {
            types
        } else {
            types and android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE.inv()
        }
        if (effective == 0) return
        try {
            startForeground(config.notificationId, buildNotification(), effective)
        } catch (t: Throwable) {
            Log.w(TAG, "Could not re-declare foreground service types for recording", t)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        keepBubbleOnScreen()
    }

    override fun onCreate() {
        super.onCreate()
        config = createConfig()
        screenshotStrategy = createScreenshotStrategy()
        recordingStrategy = createRecordingStrategy()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        (applicationContext as? android.app.Application)?.registerActivityLifecycleCallbacks(ownUiTracker)
        // The service may start while our own screen is already in front: its onResume ran
        // before the callbacks were registered, and the bubble would sit over the screen.
        ownUiVisible = SnapbugDebugFeedbackSdk.isOwnUiInFront()

        // Runs on our own reports awaiting a decision: a red badge on the bubble.
        io.snapbug.sdk.debugfeedback.flow.FlowDecisions.start()
        serviceScope.launch {
            io.snapbug.sdk.debugfeedback.flow.FlowDecisions.pending.collect { pending ->
                bubbleView?.badgeCount = pending.size
            }
        }

        serviceScope.launch {
            // The service is created while the SDK is still starting, so the instance can
            // still be null here. Reading it once left the overlay blind for its whole
            // life — a status dot frozen on its first value and no pairing errors at all.
            val sdk = io.snapbug.sdk.debugfeedback.internal.awaitValue(
                attempts = SDK_WAIT_ATTEMPTS,
                intervalMs = SDK_WAIT_INTERVAL_MS,
            ) { Snapbug.instance } ?: return@launch
            // Raised once per pairing attempt, and off the state flow on purpose: the retry
            // that follows a refusal sets Connecting in the same tick, so a collector of the
            // state would only ever see that. Without this a wrong code is indistinguishable
            // from a working one that simply hasn't connected yet — both are a grey dot.
            launch {
                sdk.connectionEvents.collect { event ->
                    if (event != SnapbugConnectionError.RoomNotFound) return@collect
                    handler.post {
                        Toast.makeText(
                            this@BaseBubbleService,
                            Strings.roomNotFound,
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
            }
            sdk.connectionState.collect { state ->
                bubbleView?.connectionDot = state.toConnectionDot()
                updateNotification()
            }
        }

        recordingStrategy?.setEventListener { event ->
            handler.post {
                when (event) {
                    RecordingEvent.Stopped -> onRecordingStopped()
                    RecordingEvent.MaxDurationReached -> stopRecording()
                    is RecordingEvent.Error -> {
                        onRecordingStopped()
                        Toast.makeText(
                            this,
                            Strings.recordingFailed(event.message),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    is RecordingEvent.Completed -> {
                        onRecordingStopped()
                        onRecordingCompleted(event.videoPath)
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent.action) {
            actionStart() -> {
                startForeground(config.notificationId, buildNotification())
                onServiceStartAction(intent)
                showBubble()
            }
            actionStop() -> {
                onServiceStopAction()
                removeBubble()
                stopSelf()
            }
            ACTION_NOTIFICATION_RECORD -> {
                if (isRecording) stopRecording() else startRecording()
            }
            ACTION_NOTIFICATION_SCREENSHOT -> {
                takeScreenshot()
            }
            ACTION_NOTIFICATION_BUG_REPORT -> {
                openIssues()
            }
            ACTION_NOTIFICATION_CONNECT -> {
                onConnectClicked()
            }
            ACTION_NOTIFICATION_EXIT -> {
                SnapbugDebugFeedbackSdk.onOverlayClosedByUser()
                stopSelfService()
            }
            ACTION_OPEN_MENU -> {
                // Not while recording: the sheet would cover the "Stop" bubble and end up in the video.
                if (!isRecording) onBubbleTap()
            }
            ACTION_START_RECORDING -> {
                // Start only — the notification toggle doesn't fit here.
                startRecording()
            }
            ACTION_RECORDING_CANCELLED -> {
                // Consent (or mic) was denied: reset the red bubble, otherwise it would keep
                // counting a nonexistent recording.
                if (isRecording) onRecordingStopped()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        (applicationContext as? android.app.Application)?.unregisterActivityLifecycleCallbacks(ownUiTracker)
        recordingStrategy?.setEventListener(null)
        recordingStrategy?.release()
        removeBubble()
        serviceScope.cancel()
        super.onDestroy()
    }

    protected fun showBubble() {
        applyBubbleVisibility()
    }

    private fun addBubbleWindow() {
        if (bubbleView != null) return
        val wm = windowManager ?: return
        // Without the overlay permission addView throws; the service works without it.
        if (!OverlayPermissionHelper.canDrawOverlays(this)) return

        val bubble = BubbleView(
            context = this,
            idleColor = config.bubbleIdleColor,
            idleEmoji = config.bubbleIdleEmoji,
        )
        if (isRecording) {
            bubble.state = BubbleView.State.RECORDING
            bubble.recordingSeconds = recordingSeconds
        }
        bubble.connectionDot = try {
            Snapbug.instance?.connectionState?.value.toConnectionDot()
        } catch (_: Throwable) {
            ConnectionDot.OFFLINE
        }
        val params = createOverlayParams(
            width = dpToPx(BubbleView.BUBBLE_SIZE_DP),
            height = dpToPx(BubbleView.BUBBLE_SIZE_DP),
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = screenWidth() - dpToPx(BubbleView.BUBBLE_SIZE_DP) - dpToPx(8)
            y = screenHeight() / 3
        }

        addDismissTarget(wm)
        setupBubbleTouchListener(bubble, params)
        wm.addView(bubble, params)
        bubbleView = bubble
        bubble.badgeCount = io.snapbug.sdk.debugfeedback.flow.FlowDecisions.pending.value.size
        bubbleScreenWidth = screenWidth()
    }

    protected fun removeBubble() {
        hideMenu()
        dismissTarget?.let { target -> runCatching { windowManager?.removeView(target) } }
        dismissTarget = null
        stopTimer()
        bubbleView?.let { windowManager?.removeView(it) }
        bubbleView = null
    }

    /**
     * Brings the button back within the screen after a size change: the system does not
     * recompute overlay window coordinates on rotation, so the button could end up off screen.
     */
    private fun keepBubbleOnScreen() {
        hideMenu()
        val bubble = bubbleView ?: return
        val params = bubble.layoutParams as? WindowManager.LayoutParams ?: return
        val newWidth = screenWidth()
        val placed = bubblePositionAfterResize(
            current = BubblePosition(params.x, params.y),
            bubbleSize = dpToPx(BubbleView.BUBBLE_SIZE_DP),
            oldWidth = bubbleScreenWidth.takeIf { it > 0 } ?: newWidth,
            newWidth = newWidth,
            newHeight = screenHeight(),
            margin = dpToPx(4),
        )
        bubbleScreenWidth = newWidth
        if (placed.x == params.x && placed.y == params.y) return
        params.x = placed.x
        params.y = placed.y
        runCatching { windowManager?.updateViewLayout(bubble, params) }
    }

    private fun setupBubbleTouchListener(
        bubble: BubbleView,
        params: WindowManager.LayoutParams,
    ) {
        var initialX = 0
        var initialY = 0
        val gesture = BubbleGesture(DRAG_THRESHOLD_SQ.toFloat())
        // 0.5 s hold — feedback and a screenshot on release; held still up to 2 s — screen recording.
        val holdRecord = Runnable {
            if (gesture.onRecordTimeout()) {
                bubble.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                startRecording()
            }
        }
        val longPress = Runnable {
            if (gesture.onLongPressTimeout()) {
                bubble.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                bubble.postDelayed(holdRecord, BUBBLE_HOLD_RECORD_MS - BUBBLE_HOLD_SCREENSHOT_MS)
            }
        }
        val cancelTimers = {
            bubble.removeCallbacks(longPress)
            bubble.removeCallbacks(holdRecord)
        }

        var downTime = 0L

        bubble.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downTime = event.downTime
                    initialX = params.x
                    initialY = params.y
                    val armed = gesture.onDown(event.rawX, event.rawY, longPressEnabled = bubbleHoldGesturesEnabled(isRecording))
                    if (armed) bubble.postDelayed(longPress, BUBBLE_HOLD_SCREENSHOT_MS)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val move = gesture.onMove(event.rawX, event.rawY)
                    if (move is BubbleGesture.Move.Drag) {
                        if (move.started) {
                            bubble.removeCallbacks(longPress)
                            hideMenu()
                            // No ✕ while recording: hiding the bubble would abandon the recording.
                            if (showsDismissTarget(isRecording)) showDismissTarget()
                        }
                        params.x = initialX + move.dx.toInt()
                        params.y = initialY + move.dy.toInt()
                        windowManager?.updateViewLayout(bubble, params)
                        updateDismissTargetHover(params, bubble)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    cancelTimers()
                    val overTarget = dismissTarget?.visibility == View.VISIBLE && isBubbleOverDismissTarget(params)
                    hideDismissTarget()
                    when (bubbleActionFor(gesture.onUp(), isRecording, overTarget, config.tapOpensMenu)) {
                        BubbleAction.OPEN_REPORT -> {
                            hideMenu()
                            onBubbleTap()
                        }
                        BubbleAction.TOGGLE_MENU ->
                            // This tap already closed the menu as an outside touch — don't reopen it.
                            if (menuClosedByOutsideTouchAt < downTime) toggleMenu()
                        BubbleAction.STOP_RECORDING -> onBubbleTapWhileRecording()
                        BubbleAction.SNAP_TO_EDGE -> snapToEdge(params, bubble)
                        BubbleAction.DISMISS -> closeOverlayByUser()
                        BubbleAction.NONE -> Unit
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    cancelTimers()
                    hideDismissTarget()
                    if (gesture.onCancel() == BubbleGesture.Up.DRAG_END) snapToEdge(params, bubble)
                    true
                }
                else -> false
            }
        }
    }

    private fun snapToEdge(
        params: WindowManager.LayoutParams,
        bubble: View,
    ) {
        val bubbleW = dpToPx(BubbleView.BUBBLE_SIZE_DP)
        val screenW = screenWidth()
        val midX = params.x + bubbleW / 2
        val targetX = if (midX < screenW / 2) dpToPx(4) else screenW - bubbleW - dpToPx(4)

        val startX = params.x
        val animator = android.animation.ValueAnimator.ofInt(startX, targetX).apply {
            duration = 200
            addUpdateListener { anim ->
                params.x = anim.animatedValue as Int
                runCatching { windowManager?.updateViewLayout(bubble, params) }
            }
        }
        animator.start()
    }

    private fun addDismissTarget(wm: WindowManager) {
        if (dismissTarget != null) return
        val size = dpToPx(DismissTargetView.SIZE_DP)
        val target = DismissTargetView(this).apply { visibility = View.INVISIBLE }
        val params = createOverlayParams(width = size, height = size).apply {
            gravity = Gravity.TOP or Gravity.START
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        if (runCatching { wm.addView(target, params) }.isSuccess) dismissTarget = target
    }

    private fun showDismissTarget() {
        val target = dismissTarget ?: return
        val params = target.layoutParams as? WindowManager.LayoutParams ?: return
        val size = dpToPx(DismissTargetView.SIZE_DP)
        params.x = dismissTargetCenterX() - size / 2
        params.y = dismissTargetCenterY() - size / 2
        runCatching { windowManager?.updateViewLayout(target, params) }
        target.highlighted = false
        target.visibility = View.VISIBLE
    }

    private fun hideDismissTarget() {
        dismissTarget?.visibility = View.INVISIBLE
    }

    private fun updateDismissTargetHover(params: WindowManager.LayoutParams, bubble: View) {
        val target = dismissTarget ?: return
        val over = isBubbleOverDismissTarget(params)
        if (over && !target.highlighted) bubble.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        target.highlighted = over
    }

    private fun isBubbleOverDismissTarget(params: WindowManager.LayoutParams): Boolean {
        val half = dpToPx(BubbleView.BUBBLE_SIZE_DP) / 2f
        return isOverDismissTarget(
            bubbleCenterX = params.x + half,
            bubbleCenterY = params.y + half,
            targetCenterX = dismissTargetCenterX().toFloat(),
            targetCenterY = dismissTargetCenterY().toFloat(),
            captureRadius = dpToPx(DismissTargetView.CAPTURE_RADIUS_DP).toFloat(),
        )
    }

    private fun dismissTargetCenterX(): Int = screenWidth() / 2

    private fun dismissTargetCenterY(): Int =
        screenHeight() - dpToPx(DismissTargetView.BOTTOM_MARGIN_DP) - dpToPx(DismissTargetView.SIZE_DP) / 2

    private fun toggleMenu() {
        if (menuView != null) hideMenu() else showMenu()
    }

    private fun showMenu() {
        if (menuView != null) return
        val wm = windowManager ?: return
        val bubble = bubbleView ?: return
        val menu = BubbleMenuView(this).apply { setItems(buildMenuItems()) }
        val params = createOverlayParams(
            width = dpToPx(MENU_WIDTH_DP),
            height = WindowManager.LayoutParams.WRAP_CONTENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            // A touch outside the menu closes it and still goes through to the app.
            flags = flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        }
        menu.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                menuClosedByOutsideTouchAt = event.eventTime
                hideMenu()
                true
            } else {
                false
            }
        }
        placeMenu(menu, params, bubble)
        wm.addView(menu, params)
        menuView = menu
    }

    private fun hideMenu() {
        val menu = menuView ?: return
        menuView = null
        runCatching { windowManager?.removeView(menu) }
    }

    /**
     * Menu under the bubble, aligned to its edge, or above it if it doesn't fit below. The height
     * is measured up front: the WRAP_CONTENT window is not laid out yet.
     */
    private fun placeMenu(menu: View, menuParams: WindowManager.LayoutParams, bubble: View) {
        val bubbleParams = bubble.layoutParams as? WindowManager.LayoutParams ?: return
        val bubbleSize = dpToPx(BubbleView.BUBBLE_SIZE_DP)
        val menuWidth = dpToPx(MENU_WIDTH_DP)
        val gap = dpToPx(8)
        menu.measure(
            View.MeasureSpec.makeMeasureSpec(menuWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val menuHeight = menu.measuredHeight
        val onLeft = bubbleParams.x + bubbleSize / 2 < screenWidth() / 2
        menuParams.x = (if (onLeft) bubbleParams.x else bubbleParams.x + bubbleSize - menuWidth)
            .coerceIn(0, (screenWidth() - menuWidth).coerceAtLeast(0))
        val below = bubbleParams.y + bubbleSize + gap
        menuParams.y = if (below + menuHeight <= screenHeight()) below else (bubbleParams.y - gap - menuHeight).coerceAtLeast(0)
    }

    protected fun toggleRecording() {
        if (isRecording) stopRecording() else startRecording()
    }

    protected fun onRecordingStopped() {
        stopTimer()
        isRecording = false
        recordingSeconds = 0
        bubbleView?.state = BubbleView.State.IDLE
        applyBubbleVisibility()
        updateNotification()
    }

    protected fun startTimer() {
        stopTimer()
        timerRunnable = object : Runnable {
            override fun run() {
                recordingSeconds++
                bubbleView?.recordingSeconds = recordingSeconds
                updateNotification()
                handler.postDelayed(this, 1_000)
            }
        }
        handler.postDelayed(timerRunnable!!, 1_000)
    }

    protected fun stopTimer() {
        timerRunnable?.let { handler.removeCallbacks(it) }
        timerRunnable = null
    }

    protected fun takeScreenshot() {
        captureScreen { result ->
            if (result != null) {
                onScreenshotCaptured(result)
            } else {
                Toast.makeText(
                    this@BaseBubbleService,
                    Strings.screenshotFailed,
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    /** Screenshot without the bubble in the frame; [onResult] runs on the main thread, `null` on failure. */
    protected fun captureScreen(onResult: (ScreenshotResult?) -> Unit) {
        hideMenu()
        capturing = true
        applyBubbleVisibility()
        serviceScope.launch(Dispatchers.IO) {
            val result = screenshotStrategy?.capture(this@BaseBubbleService)
            withContext(Dispatchers.Main) {
                capturing = false
                applyBubbleVisibility()
                onResult(result)
            }
        }
    }

    protected fun openIssues() {
        io.snapbug.sdk.debugfeedback.issues.IssuesActivity.launch(this)
    }

    protected fun openAskAi() {
        io.snapbug.sdk.debugfeedback.internal.askai.AskAiActivity.launch(this)
    }

    protected open fun onConnectClicked() {
        try {
            val snapbug = Snapbug.instance
            val state = snapbug?.connectionState?.value
            if (
                state is SnapbugConnectionState.Connected ||
                state is SnapbugConnectionState.Connecting
            ) {
                snapbug.disconnect()
            } else {
                RoomCodeActivity.launch(this)
            }
        } catch (_: Throwable) {
            RoomCodeActivity.launch(this)
        }
    }

    protected fun stopSelfService() {
        val intent = Intent(this, this::class.java).apply { action = actionStop() }
        startService(intent)
    }

    private fun ensureNotificationChannel() {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        config.legacyChannelId?.let(mgr::deleteNotificationChannel)
        if (mgr.getNotificationChannel(config.channelId) == null) {
            // LOW: the ongoing notification only keeps the service alive; it must not sound or pop up over the app.
            mgr.createNotificationChannel(
                NotificationChannel(
                    config.channelId,
                    config.notificationTitle,
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
    }

    private fun buildNotification(): Notification {
        ensureNotificationChannel()

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, config.channelId)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }

        builder
            .setSmallIcon(config.notificationIcon)
            .setContentTitle(getNotificationTitle())
            .setContentText(getNotificationText())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        notificationContentIntent()?.let { builder.setContentIntent(it) }

        val recordIcon = if (isRecording) {
            android.R.drawable.ic_media_pause
        } else {
            android.R.drawable.ic_media_play
        }
        val recordLabel = if (isRecording) Strings.menuStop else Strings.menuRecord
        builder.addAction(
            Notification.Action.Builder(
                Icon.createWithResource(this, recordIcon),
                recordLabel,
                notificationActionIntent(ACTION_NOTIFICATION_RECORD),
            ).build(),
        )

        builder.addAction(
            Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.ic_menu_camera),
                Strings.menuScreenshot,
                notificationActionIntent(ACTION_NOTIFICATION_SCREENSHOT),
            ).build(),
        )

        // Collapsed notifications show only the first three actions: Connect/Disconnect must be one of them.
        val connectionState = try {
            Snapbug.instance?.connectionState?.value
        } catch (_: Throwable) { null }
        val connectLabel =
            if (connectionState is SnapbugConnectionState.Connected || connectionState is SnapbugConnectionState.Connecting) {
                Strings.menuDisconnect
            } else {
                Strings.menuConnect
            }
        builder.addAction(
            Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.ic_menu_share),
                connectLabel,
                notificationActionIntent(ACTION_NOTIFICATION_CONNECT),
            ).build(),
        )

        builder.addAction(
            Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.ic_menu_report_image),
                Strings.menuIssues,
                notificationActionIntent(ACTION_NOTIFICATION_BUG_REPORT),
            ).build(),
        )

        builder.addAction(
            Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                Strings.menuClose,
                createActionPendingIntent(ACTION_NOTIFICATION_EXIT),
            ).build(),
        )

        return builder.build()
    }

    /**
     * What the notification button [action] (one of `ACTION_NOTIFICATION_*`) launches; by default
     * this service. Since Android 12 the system won't open a screen from a service started by a
     * notification ("notification trampoline") unless the app can draw over other apps, so
     * buttons that open a screen should be overridden.
     */
    protected open fun notificationActionIntent(action: String): PendingIntent = createActionPendingIntent(action)

    /** Tap on the notification itself; `null` — nothing. */
    protected open fun notificationContentIntent(): PendingIntent? = null

    protected fun createActionPendingIntent(action: String): PendingIntent {
        val intent = Intent(this, this::class.java).apply { this.action = action }
        return PendingIntent.getService(
            this,
            action.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun getNotificationTitle(): String {
        return if (isRecording) {
            val m = recordingSeconds / 60
            val s = recordingSeconds % 60
            "${Strings.recording} %02d:%02d".format(m, s)
        } else {
            config.notificationTitle
        }
    }

    private fun getNotificationText(): String {
        return try {
            when (val state = Snapbug.instance?.connectionState?.value) {
                is SnapbugConnectionState.Connected -> {
                    val transport = when {
                        state.viaWebRtc -> "WebRTC"
                        state.viaRelay -> "Relay"
                        else -> "Local"
                    }
                    "${Strings.connected} ($transport)"
                }
                is SnapbugConnectionState.Connecting -> Strings.connecting
                else -> config.notificationText
            }
        } catch (_: Throwable) {
            config.notificationText
        }
    }

    /** Rebuilds and posts the notification to reflect the current state. */
    protected fun updateNotification() {
        val notification = buildNotification()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(config.notificationId, notification)
    }

    protected fun createOverlayParams(
        width: Int,
        height: Int,
    ): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        return WindowManager.LayoutParams(
            width,
            height,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        )
    }

    protected fun screenWidth(): Int = resources.displayMetrics.widthPixels

    protected fun screenHeight(): Int = resources.displayMetrics.heightPixels

    protected fun dpToPx(dp: Int): Int =
        (dp * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        private const val TAG = "BaseBubbleService"

        /** Up to 30 s of waiting for [Snapbug.instance]; it normally lands in milliseconds. */
        private const val SDK_WAIT_ATTEMPTS = 150
        private const val SDK_WAIT_INTERVAL_MS = 200L

        private const val DRAG_THRESHOLD_SQ = 25 * 25

        private const val MENU_WIDTH_DP = 200

        private val MENU_ICON_TINT_RECORD = SnapbugColors.error.toArgb()

        const val ACTION_NOTIFICATION_RECORD = "io.snapbug.sdk.NOTIFICATION_RECORD"
        const val ACTION_NOTIFICATION_SCREENSHOT = "io.snapbug.sdk.NOTIFICATION_SCREENSHOT"
        const val ACTION_NOTIFICATION_BUG_REPORT = "io.snapbug.sdk.NOTIFICATION_BUG_REPORT"
        const val ACTION_NOTIFICATION_CONNECT = "io.snapbug.sdk.NOTIFICATION_CONNECT"
        const val ACTION_NOTIFICATION_EXIT = "io.snapbug.sdk.NOTIFICATION_EXIT"

        /**
         * Programmatic "open the report" command (home-screen shortcut, shake): screenshot, then
         * the report sheet. The name is historical.
         */
        const val ACTION_OPEN_MENU = "io.snapbug.sdk.OPEN_MENU"

        /** "Record video" in the report sheet: start screen recording (not a toggle). */
        const val ACTION_START_RECORDING = "io.snapbug.sdk.START_RECORDING"

        /** Recording never started: the user declined the screen recording consent. */
        const val ACTION_RECORDING_CANCELLED = "io.snapbug.sdk.RECORDING_CANCELLED"
    }
}
