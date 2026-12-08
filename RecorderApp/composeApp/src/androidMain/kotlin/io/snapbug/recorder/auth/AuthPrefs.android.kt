package io.snapbug.recorder.auth

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences

@SuppressLint("StaticFieldLeak")
private var appContext: Context? = null

/** Вызвать один раз из RecorderApplication.onCreate(). */
fun initAuthPrefs(context: Context) {
    appContext = context.applicationContext
}

actual fun createAuthPrefs(): AuthPrefs = AndroidAuthPrefs(
    requireNotNull(appContext) { "initAuthPrefs(context) must be called from Application.onCreate()" }
        .getSharedPreferences("snapbug_auth", Context.MODE_PRIVATE)
)

private class AndroidAuthPrefs(private val prefs: SharedPreferences) : AuthPrefs {
    override fun clearLegacySession() {
        if (prefs.contains(LEGACY_SESSION_KEY) || prefs.contains(LEGACY_MACHINE_ID_KEY)) {
            prefs.edit().remove(LEGACY_SESSION_KEY).remove(LEGACY_MACHINE_ID_KEY).apply()
        }
    }

    private companion object {
        const val LEGACY_SESSION_KEY = "license_session"
        const val LEGACY_MACHINE_ID_KEY = "machine_id"
    }
}
