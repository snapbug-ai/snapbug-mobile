package io.snapbug.sdk.debugfeedback.shake

import android.content.Context
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk

internal actual fun createShakePreference(): ShakePreference = AndroidShakePreference()

/**
 * The context is queried ON EVERY call, not captured in the constructor.
 * Reason: `ShakeController` is created by a property initializer of the Kotlin `object`
 * `SnapbugDebugFeedbackSdk`, i.e. BEFORE the body of `init()` that sets
 * `applicationContext`. Capturing in the constructor means `currentAppContext() == null`
 * always, forever: the toggle falls back to in-memory and doesn't survive process death.
 *
 * [contextProvider] is a test seam: only through it can we check that the provider
 * is queried on every call, without Robolectric or a real Context.
 */
internal class AndroidShakePreference(
    private val contextProvider: () -> Context? = { SnapbugDebugFeedbackSdk.currentAppContext() },
) : ShakePreference {

    // One holder per instance, not a new one per call: while there is no context, the value
    // must stay consistent within the process.
    private val fallback = InMemoryShakePreference()

    private fun prefs() = contextProvider()
        ?.getSharedPreferences("snapbug_shake", Context.MODE_PRIVATE)

    override fun isEnabled(): Boolean =
        prefs()?.getBoolean(SHAKE_PREFERENCE_KEY, true) ?: fallback.isEnabled()

    override fun setEnabled(value: Boolean) {
        val prefs = prefs()
        if (prefs == null) {
            fallback.setEnabled(value)
            return
        }
        prefs.edit().putBoolean(SHAKE_PREFERENCE_KEY, value).apply()
    }
}
