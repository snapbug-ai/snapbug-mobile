package io.snapbug.sdk.debugfeedback.consent

import android.content.Context
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk

internal actual fun createConsentStore(): ConsentStore {
    val ctx: Context? = SnapbugDebugFeedbackSdk.currentAppContext()
    return if (ctx == null) NoopConsentStore else AndroidConsentStore(ctx)
}

private class AndroidConsentStore(context: Context) : ConsentStore {
    private val prefs = context.getSharedPreferences("snapbug_consent", Context.MODE_PRIVATE)
    override fun loadCentralPolicyJson() = prefs.getString(KEY_CENTRAL, null)
    override fun saveCentralPolicyJson(json: String) { prefs.edit().putString(KEY_CENTRAL, json).apply() }
    override fun loadOverrideJson() = prefs.getString(KEY_OVERRIDE, null)
    override fun saveOverrideJson(json: String) { prefs.edit().putString(KEY_OVERRIDE, json).apply() }
    private companion object { const val KEY_CENTRAL = "central_policy"; const val KEY_OVERRIDE = "local_override" }
}

private object NoopConsentStore : ConsentStore {
    override fun loadCentralPolicyJson(): String? = null
    override fun saveCentralPolicyJson(json: String) {}
    override fun loadOverrideJson(): String? = null
    override fun saveOverrideJson(json: String) {}
}
