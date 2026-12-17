package io.snapbug.sdk.debugfeedback.shake

import platform.Foundation.NSNotificationCenter
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationState

/**
 * Keeps [ShakeController] informed whether the host is in the foreground. On Android
 * `ActivityLifecycleCallbacks` do this, here it's `NSNotificationCenter`.
 *
 * Why at all: listening to the accelerometer in the background is pure battery drain,
 * and there's nowhere to show the overlay in the background anyway.
 *
 * The observer token is stored as `Any?`, not as a concrete protocol type:
 * see the comment in `recorder/IosLifecycleTimeline.kt` — `addObserverForName` and
 * `removeObserver` in this source tree already use exactly this type for
 * the same API.
 */
internal object IosShakeLifecycle {

    private var foregroundObserver: Any? = null
    private var backgroundObserver: Any? = null

    /**
     * Idempotent: the guard checks BOTH fields, not just one — see the same
     * comment in `IosLifecycleTimeline.kt`.
     */
    fun start(controller: ShakeController) {
        if (foregroundObserver != null || backgroundObserver != null) return
        val center = NSNotificationCenter.defaultCenter
        foregroundObserver = center.addObserverForName(
            name = UIApplicationDidBecomeActiveNotification,
            `object` = null,
            queue = null,
        ) { _ -> controller.onHostForeground() }
        backgroundObserver = center.addObserverForName(
            name = UIApplicationDidEnterBackgroundNotification,
            `object` = null,
            queue = null,
        ) { _ -> controller.onHostBackground() }
        // start() is usually called from an already active app, and then DidBecomeActive
        // won't arrive for it anymore — we seed the state FROM THE FACT rather than assume
        // it: the SDK can be initialized before the app became active
        // (e.g. before the first onboarding screen), and then the accelerometer must not
        // listen before the first real DidBecomeActive. The same way the state is read by
        // Android SDK ([io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk.init]).
        if (UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive) {
            controller.onHostForeground()
        }
    }

    fun stop() {
        val center = NSNotificationCenter.defaultCenter
        foregroundObserver?.let { center.removeObserver(it) }
        backgroundObserver?.let { center.removeObserver(it) }
        foregroundObserver = null
        backgroundObserver = null
    }
}
