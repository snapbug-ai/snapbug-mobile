package io.snapbug.sdk.debugfeedback.reports

import android.content.Context
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk

internal actual fun createAutopilotPreference(): AutopilotPreference = AndroidAutopilotPreference()

/** Context is passed per call, like in `AndroidShakePreference`: it may not exist yet at construction. */
private class AndroidAutopilotPreference : AutopilotPreference {
    private val fallback = InMemoryAutopilotPreference()

    private fun prefs() = SnapbugDebugFeedbackSdk.currentAppContext()
        ?.getSharedPreferences("snapbug_report", Context.MODE_PRIVATE)

    override fun isEnabled(): Boolean = prefs()?.getBoolean(AUTOPILOT_PREFERENCE_KEY, false) ?: fallback.isEnabled()

    override fun setEnabled(value: Boolean) {
        val prefs = prefs() ?: return fallback.setEnabled(value)
        prefs.edit().putBoolean(AUTOPILOT_PREFERENCE_KEY, value).apply()
    }
}
