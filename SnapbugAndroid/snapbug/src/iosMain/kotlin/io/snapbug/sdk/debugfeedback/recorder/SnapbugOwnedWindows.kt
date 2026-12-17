package io.snapbug.sdk.debugfeedback.recorder

import platform.UIKit.UIWindow

/**
 * Windows Snapbug creates for its own UI (bubble, menu, annotation, video flow, QR scanner, room
 * code, Ask AI, Issues). Each is registered right after creation and unregistered on close, so
 * [UiKitTapCapture] (via [shouldCaptureWindow]) never captures taps on our own UI and never detaches
 * from the host window when one of these becomes key.
 *
 * Identity is by reference: `UIWindow` doesn't override `equals`/`hashCode`.
 *
 * **Main thread only.** No lock: every caller (window create/close sites and `UiKitTapCapture`,
 * whose observer runs on `NSOperationQueue.mainQueue`) is already on the main queue. [snapshot]
 * copies the set so the caller never reads a live reference, but mutating `owned` off the main
 * thread would still be a data race. Don't add a lock without a reason — `TimelineStore` has one
 * because it IS accessed off the main thread.
 */
internal object SnapbugOwnedWindows {

    private val owned = mutableSetOf<UIWindow>()

    /** Call only from the main thread — see class doc. */
    fun register(window: UIWindow) {
        owned += window
    }

    /** Call only from the main thread — see class doc. */
    fun unregister(window: UIWindow) {
        owned -= window
    }

    /** A copy at call time, so the caller never sees later mutations. Main thread only. */
    fun snapshot(): Set<UIWindow> = owned.toSet()
}
