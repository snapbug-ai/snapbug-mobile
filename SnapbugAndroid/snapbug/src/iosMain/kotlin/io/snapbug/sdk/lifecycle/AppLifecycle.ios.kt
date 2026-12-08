package io.snapbug.sdk.lifecycle

import io.snapbug.sdk.SnapbugContext
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification

internal actual fun observeAppLifecycle(
    context: SnapbugContext,
    onForeground: () -> Unit,
    onBackground: () -> Unit,
) {
    val center = NSNotificationCenter.defaultCenter
    center.addObserverForName(
        name = UIApplicationDidBecomeActiveNotification,
        `object` = null,
        queue = NSOperationQueue.mainQueue,
    ) { _ -> onForeground() }
    center.addObserverForName(
        name = UIApplicationDidEnterBackgroundNotification,
        `object` = null,
        queue = NSOperationQueue.mainQueue,
    ) { _ -> onBackground() }
}
