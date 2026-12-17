@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package io.snapbug.sdk.debugfeedback.recorder

import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.useContents
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSSelectorFromString
import platform.UIKit.UIApplication
import platform.UIKit.UIGestureRecognizer
import platform.UIKit.UIGestureRecognizerDelegateProtocol
import platform.UIKit.UIGestureRecognizerStateEnded
import platform.UIKit.UITapGestureRecognizer
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowDidBecomeKeyNotification
import platform.darwin.NSObject

/**
 * Taps in UIKit hosts. In Compose hosts `SnapbugTimelineRoot` catches the same taps; to avoid
 * recording an event twice the caller skips capture via the shared [shouldRecordPlatformTap].
 *
 * `cancelsTouchesInView = false` is mandatory: otherwise the recognizer eats touches and the app
 * stops reacting to buttons.
 *
 * **There may be no key window at [start] time.** The canonical integration calls
 * `Snapbug.start()` inside SwiftUI `App.init()`, before any `UIWindowScene` is connected. So we
 * subscribe to `UIWindowDidBecomeKeyNotification` for the whole [start]..[stop] span: it covers
 * the FIRST key window and ANY later change (the host swaps its `UIWindow`, a `UIAlertController`
 * shows on its own window, a second scene connects). Otherwise the recognizer would stay on a
 * stale window and taps would be silently lost for the rest of the process.
 *
 * **Snapbug's own windows are excluded.** The overlay makes some of its full-screen windows key
 * (`makeKeyAndVisible()`). Without the exclusion the annotation window would steal the recognizer,
 * and typing the description and tapping Send would land in the bug report as user taps. Worse,
 * no Snapbug screen restores `keyWindow` to the host on close, so the detach would be permanent.
 * [SnapbugOwnedWindows] and [shouldCaptureWindow] enforce one invariant: a registered window
 * neither gets the recognizer NOR triggers a detach — [attachToKeyWindow] returns before any side
 * effects.
 */
internal object UiKitTapCapture {

    private var recognizer: UITapGestureRecognizer? = null
    private var window: UIWindow? = null
    private var handler: Handler? = null
    private var windowObserver: Any? = null

    /** Idempotent: a repeated [start] before [stop] must not duplicate the subscription. */
    fun start() {
        if (windowObserver != null) return
        attachToKeyWindow(initialCandidateWindow())
        windowObserver = NSNotificationCenter.defaultCenter.addObserverForName(
            name = UIWindowDidBecomeKeyNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) { notification ->
            // The block may have been queued on `mainQueue` BEFORE stop() removed the
            // subscription: removeObserver stops future deliveries, not queued ones. Without this
            // check it would re-attach the recognizer after stop() and retain the host window.
            if (windowObserver == null) return@addObserverForName
            // `notification.object` is the window that became key right now; the deprecated
            // `UIApplication.sharedApplication.keyWindow` on iOS 13+ with several scenes (iPad,
            // split view) returns the first key window across all scenes, which may be another one.
            attachToKeyWindow(notification?.`object` as? UIWindow)
        }
    }

    fun stop() {
        windowObserver?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
        windowObserver = null
        detach()
    }

    /**
     * Candidate window for the first attempt in [start], before any
     * [UIWindowDidBecomeKeyNotification] has arrived.
     *
     * Usually the current key window. But if a Snapbug window is key at that moment (the host enables
     * `collectTimeline` at runtime while an overlay screen is open), [attachToKeyWindow] would drop
     * it, and since Snapbug never returns `keyWindow` to the host, no later notification would fix
     * it. The fallback is the first VISIBLE window of the SAME SCENE that Snapbug didn't create.
     *
     * The filters matter: `UIApplication.windows` returns windows of all connected scenes, hidden
     * ones included. A hidden window gets no touches, and another scene's window (iPad, split view,
     * external display) gets another screen's touches — capture would silently be dead.
     */
    private fun initialCandidateWindow(): UIWindow? {
        // Inside SwiftUI `App.init()` UIApplicationMain has not run yet, so there is no
        // UIApplication at all: `sharedApplication` is nil despite its non-null Kotlin type, and
        // `.windows` on it came back nil and crashed start() with SIGSEGV. No app — no window;
        // the UIWindowDidBecomeKeyNotification observer attaches once the first one appears.
        val application = UIApplication.sharedApplication as UIApplication? ?: return null
        val ownedWindows = SnapbugOwnedWindows.snapshot()
        val keyWindow = application.keyWindow
        if (keyWindow != null && shouldCaptureWindow(keyWindow, ownedWindows)) return keyWindow
        // Take the scene from the key window even if it belongs to Snapbug: Snapbug
        // windows live in the same scene as the host, so it's exactly the scene
        // the user is working with right now. No key window — nothing to scope
        // by, so we fall back to visibility only.
        val scene = keyWindow?.windowScene
        return (application.windows as List<*>?).orEmpty()
            .filterIsInstance<UIWindow>()
            .firstOrNull { candidate ->
                !candidate.hidden &&
                    (scene == null || candidate.windowScene === scene) &&
                    shouldCaptureWindow(candidate, ownedWindows)
            }
    }

    /**
     * Moves the recognizer to [keyWindow] if it's eligible and not already the attached one. Safe to
     * call any number of times, including with no window yet.
     *
     * A [SnapbugOwnedWindows] window is dropped BEFORE [detach]: we neither attach there nor detach
     * from the current host window when a Snapbug screen becomes key over running capture.
     */
    private fun attachToKeyWindow(keyWindow: UIWindow?) {
        if (keyWindow == null) return
        if (!shouldCaptureWindow(keyWindow, SnapbugOwnedWindows.snapshot())) return
        // `===` identity here relies on Kotlin/Native caching a single
        // Kotlin wrapper per Objective-C object: the same `UIWindow`
        // from different sources (notification, `keyWindow` property, `window` field)
        // compares correctly precisely because of that, not by coincidence.
        if (window === keyWindow && recognizer != null) return
        detach()
        val target = Handler()
        val gesture = UITapGestureRecognizer(target = target, action = NSSelectorFromString("handleTap:"))
        gesture.cancelsTouchesInView = false
        gesture.delaysTouchesBegan = false
        gesture.delaysTouchesEnded = false
        gesture.delegate = target
        keyWindow.addGestureRecognizer(gesture)
        recognizer = gesture
        window = keyWindow
        handler = target
    }

    private fun detach() {
        recognizer?.let { window?.removeGestureRecognizer(it) }
        recognizer = null
        window = null
        handler = null
    }

    private class Handler : NSObject(), UIGestureRecognizerDelegateProtocol {

        // The recognizer must pass touches through, otherwise it
        // competes with the app's buttons.
        override fun gestureRecognizer(
            gestureRecognizer: UIGestureRecognizer,
            shouldRecognizeSimultaneouslyWithGestureRecognizer: UIGestureRecognizer,
        ): Boolean = true

        @Suppress("unused", "UNUSED_PARAMETER")
        @ObjCAction
        fun handleTap(sender: UITapGestureRecognizer) {
            if (sender.state != UIGestureRecognizerStateEnded) return
            if (!TimelineStore.isActive()) return
            // In a Compose host the SnapbugTimelineRoot wrapper already recorded this tap —
            // the decision is now shared with Android, see shouldRecordPlatformTap.
            if (!shouldRecordPlatformTap(TapTargetRegistry.isComposeRootActive())) return
            val view = sender.view ?: return
            // Read every field inside useContents: the block puts the struct into
            // a memScoped arena that is freed on exit.
            val point = sender.locationInView(view)
            val x = point.useContents { this.x }
            val y = point.useContents { this.y }
            val hit = view.hitTest(point, withEvent = null)
            val label = try {
                UiKitTapLabelResolver.resolve(hit)
            } catch (_: Throwable) {
                null
            }
            TimelineStore.record { ts, screen ->
                TimelineEvent.Tap(
                    tsMs = ts,
                    screen = screen,
                    x = x.toInt(),
                    y = y.toInt(),
                    target = label,
                )
            }
        }
    }
}
