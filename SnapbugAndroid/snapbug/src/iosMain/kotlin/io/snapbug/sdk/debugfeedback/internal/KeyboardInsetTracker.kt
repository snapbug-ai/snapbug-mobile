@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.experimental.ExperimentalNativeApi::class)

package io.snapbug.sdk.debugfeedback.internal

import kotlin.native.ref.WeakReference
import kotlinx.cinterop.useContents
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSValue
import platform.UIKit.CGRectValue
import platform.UIKit.UIKeyboardAnimationDurationUserInfoKey
import platform.UIKit.UIKeyboardFrameEndUserInfoKey
import platform.UIKit.UIKeyboardWillChangeFrameNotification
import platform.UIKit.UIView
import platform.darwin.NSObjectProtocol

/**
 * How far the on-screen keyboard overlaps [view], for screens laid out by hand in
 * `viewDidLayoutSubviews`. Call [start] from `viewWillAppear` and [stop] from `viewWillDisappear`;
 * every keyboard move re-lays [view] out inside the keyboard's own animation, then calls [onChange].
 *
 * The view is held weakly: overlay windows drop their root controller without `viewWillDisappear`,
 * and the notification centre must not keep that screen alive.
 */
internal class KeyboardInsetTracker(
    view: UIView,
    private val onChange: (inset: Double) -> Unit = {},
) {
    private val viewRef = WeakReference(view)

    var inset = 0.0
        private set

    private var observer: NSObjectProtocol? = null

    fun start() {
        if (observer != null) return
        observer = NSNotificationCenter.defaultCenter.addObserverForName(
            name = UIKeyboardWillChangeFrameNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) { note ->
            val view = viewRef.get() ?: return@addObserverForName stop()
            val frame = note?.userInfo?.get(UIKeyboardFrameEndUserInfoKey) as? NSValue ?: return@addObserverForName
            val keyboardTop = view.convertRect(frame.CGRectValue(), fromView = null).useContents { origin.y }
            val height = view.bounds.useContents { size.height }
            inset = (height - keyboardTop).coerceAtLeast(0.0)
            val duration = (note.userInfo?.get(UIKeyboardAnimationDurationUserInfoKey) as? NSNumber)?.doubleValue ?: 0.25
            UIView.animateWithDuration(duration) {
                view.setNeedsLayout()
                view.layoutIfNeeded()
            }
            onChange(inset)
        }
    }

    fun stop() {
        observer?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
        observer = null
    }
}
