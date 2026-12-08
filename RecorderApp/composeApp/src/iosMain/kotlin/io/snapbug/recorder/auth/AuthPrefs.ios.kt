package io.snapbug.recorder.auth

import platform.Foundation.NSUserDefaults

actual fun createAuthPrefs(): AuthPrefs = IosAuthPrefs(NSUserDefaults.standardUserDefaults)

private class IosAuthPrefs(private val defaults: NSUserDefaults) : AuthPrefs {
    override fun clearLegacySession() {
        defaults.removeObjectForKey(LEGACY_SESSION_KEY)
        defaults.removeObjectForKey(LEGACY_MACHINE_ID_KEY)
    }

    private companion object {
        const val LEGACY_SESSION_KEY = "snapbug_auth_license_session"
        const val LEGACY_MACHINE_ID_KEY = "snapbug_auth_machine_id"
    }
}
