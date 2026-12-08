package io.snapbug.sdk.debugfeedback.reports

import platform.Foundation.NSUserDefaults

internal actual fun createAutopilotPreference(): AutopilotPreference = IosAutopilotPreference

private object IosAutopilotPreference : AutopilotPreference {
    private val defaults = NSUserDefaults.standardUserDefaults
    private val KEY = "snapbug_$AUTOPILOT_PREFERENCE_KEY"

    // boolForKey для незаписанного ключа — false, это и есть дефолт.
    override fun isEnabled(): Boolean = defaults.boolForKey(KEY)

    override fun setEnabled(value: Boolean) {
        defaults.setBool(value, forKey = KEY)
    }
}
