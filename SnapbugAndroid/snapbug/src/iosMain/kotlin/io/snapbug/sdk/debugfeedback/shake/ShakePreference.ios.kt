package io.snapbug.sdk.debugfeedback.shake

import platform.Foundation.NSUserDefaults

internal actual fun createShakePreference(): ShakePreference = IosShakePreference

private object IosShakePreference : ShakePreference {
    private val defaults = NSUserDefaults.standardUserDefaults
    private val KEY = "snapbug_$SHAKE_PREFERENCE_KEY"

    override fun isEnabled(): Boolean {
        // objectForKey distinguishes "not written" from a written false:
        // boolForKey would return false in both cases and break the default of true.
        if (defaults.objectForKey(KEY) == null) return true
        return defaults.boolForKey(KEY)
    }

    override fun setEnabled(value: Boolean) {
        defaults.setBool(value, forKey = KEY)
    }
}
