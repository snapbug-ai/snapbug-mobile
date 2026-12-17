package io.snapbug.sdk.debugfeedback.reports

import platform.Foundation.NSUserDefaults

internal actual fun createAutopilotPreference(): AutopilotPreference = IosAutopilotPreference

private object IosAutopilotPreference : AutopilotPreference {
    private val defaults = NSUserDefaults.standardUserDefaults
    private val KEY = "snapbug_$AUTOPILOT_PREFERENCE_KEY"

    // boolForKey for an unwritten key returns false, which is the default.
    override fun isEnabled(): Boolean = defaults.boolForKey(KEY)

    override fun setEnabled(value: Boolean) {
        defaults.setBool(value, forKey = KEY)
    }
}
