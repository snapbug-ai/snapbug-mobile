package io.snapbug.sdk.lifecycle

import android.app.Activity
import android.app.Application
import android.os.Bundle
import io.snapbug.sdk.SnapbugContext

internal actual fun observeAppLifecycle(
    context: SnapbugContext,
    onForeground: () -> Unit,
    onBackground: () -> Unit,
) {
    val app = context.context.applicationContext as? Application ?: return
    app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
        // Started-activity counter: 0 -> 1 is app-foreground, 1 -> 0 is app-background.
        // A configuration change produces a spurious background+foreground pair within
        // milliseconds; the SDK tolerates that (short background is a no-op).
        private var startedCount = 0

        override fun onActivityStarted(activity: Activity) {
            if (startedCount == 0) onForeground()
            startedCount++
        }

        override fun onActivityStopped(activity: Activity) {
            startedCount--
            if (startedCount == 0) onBackground()
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    })
}
