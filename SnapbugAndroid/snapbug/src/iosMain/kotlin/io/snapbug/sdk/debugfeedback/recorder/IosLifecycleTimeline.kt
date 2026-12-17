package io.snapbug.sdk.debugfeedback.recorder

import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification

/**
 * iOS lifecycle events into the timeline. On Android they come from
 * `Application.ActivityLifecycleCallbacks`; iOS has no Activity, so the
 * `activity` field is filled with the app process name.
 *
 * The observer token is stored as `Any?`, not as a concrete protocol
 * type: both `addObserverForName` and `removeObserver` in this source tree
 * (`OverlayWindow.kt`, `AppLifecycle.ios.kt`) already use exactly this type
 * for the same API — it's safe regardless of the exact type
 * cinterop generates for `id<NSObjectProtocol>`, because
 * `removeObserver` takes `Any`.
 */
internal object IosLifecycleTimeline {

    private const val APP_NODE = "UIApplication"

    private var foregroundObserver: Any? = null
    private var backgroundObserver: Any? = null

    /**
     * Idempotent. The guard checks BOTH observers: checking only [foregroundObserver] would let a
     * repeated [start] through if one of them was somehow left unset, duplicating [backgroundObserver].
     */
    fun start() {
        if (foregroundObserver != null || backgroundObserver != null) return
        val center = NSNotificationCenter.defaultCenter
        foregroundObserver = center.addObserverForName(
            name = UIApplicationDidBecomeActiveNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) { _ -> recordForeground() }
        backgroundObserver = center.addObserverForName(
            name = UIApplicationDidEnterBackgroundNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) { _ -> recordBackground() }
    }

    fun stop() {
        val center = NSNotificationCenter.defaultCenter
        foregroundObserver?.let { center.removeObserver(it) }
        backgroundObserver?.let { center.removeObserver(it) }
        foregroundObserver = null
        backgroundObserver = null
    }

    fun recordForeground() = record(LifecycleEventNames.FOREGROUND)

    fun recordBackground() = record(LifecycleEventNames.BACKGROUND)

    private fun record(event: String) {
        TimelineStore.record { ts, screen ->
            TimelineEvent.Lifecycle(tsMs = ts, screen = screen, event = event, activity = APP_NODE)
        }
    }
}
