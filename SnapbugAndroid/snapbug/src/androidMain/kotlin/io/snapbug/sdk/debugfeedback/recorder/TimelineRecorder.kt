package io.snapbug.sdk.debugfeedback.recorder

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.view.MotionEvent
import android.view.Window

/**
 * Android-специфичные источники событий таймлайна: тапы через обёртку
 * [Window.Callback] и жизненный цикл Activity. Буфер, поллер навигации и
 * снапшот живут в [TimelineStore] — общем для Android и iOS.
 */
internal class TimelineRecorder {

    private var attachedActivity: Activity? = null
    private var originalCallback: Window.Callback? = null
    private var lifecycleCallbacks: Application.ActivityLifecycleCallbacks? = null

    fun attach(activity: Activity) {
        if (attachedActivity === activity) return
        detach()

        attachedActivity = activity

        // Tap interception via Window.Callback wrapper
        val window = activity.window
        val original = window.callback ?: return
        originalCallback = original
        window.callback = TouchInterceptingCallback(
            delegate = original,
            onTap = { x, y ->
                if (shouldRecordPlatformTap(TapTargetRegistry.isComposeRootActive())) {
                    val root = window.decorView
                    val label = runCatching { TapLabelResolver.resolve(root, x, y) }.getOrNull()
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
            },
        )

        // Lifecycle
        val app = activity.application
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: Activity, s: Bundle?) = record(a, "onCreate")
            override fun onActivityStarted(a: Activity) = record(a, "onStart")
            override fun onActivityResumed(a: Activity) = record(a, LifecycleEventNames.FOREGROUND)
            override fun onActivityPaused(a: Activity) = record(a, LifecycleEventNames.BACKGROUND)
            override fun onActivityStopped(a: Activity) = record(a, "onStop")
            override fun onActivitySaveInstanceState(a: Activity, s: Bundle) = Unit
            override fun onActivityDestroyed(a: Activity) = record(a, "onDestroy")

            private fun record(a: Activity, evt: String) {
                TimelineStore.record { ts, screen ->
                    TimelineEvent.Lifecycle(
                        tsMs = ts,
                        screen = screen,
                        event = evt,
                        activity = a::class.java.simpleName,
                    )
                }
            }
        }
        lifecycleCallbacks = callbacks
        app.registerActivityLifecycleCallbacks(callbacks)
    }

    fun detach() {
        val activity = attachedActivity ?: return
        attachedActivity = null

        runCatching {
            val window = activity.window
            val current = window.callback
            if (current is TouchInterceptingCallback) {
                window.callback = originalCallback
            }
        }
        originalCallback = null

        lifecycleCallbacks?.let { cbs ->
            runCatching { activity.application.unregisterActivityLifecycleCallbacks(cbs) }
        }
        lifecycleCallbacks = null
    }
}

/**
 * A [Window.Callback] wrapper that uses Kotlin delegation to forward all
 * methods to [delegate], only overriding [dispatchTouchEvent] to sample
 * `ACTION_DOWN` events for the timeline recorder.
 */
internal class TouchInterceptingCallback(
    private val delegate: Window.Callback,
    private val onTap: (Float, Float) -> Unit,
) : Window.Callback by delegate {

    override fun dispatchTouchEvent(event: MotionEvent?): Boolean {
        if (event != null && event.actionMasked == MotionEvent.ACTION_DOWN) {
            runCatching { onTap(event.rawX, event.rawY) }
        }
        return delegate.dispatchTouchEvent(event)
    }
}
