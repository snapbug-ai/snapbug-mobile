package io.snapbug.sdk.debugfeedback.consent

/**
 * Device-local persistence for the "report data consent" feature: the cached
 * central policy (fetched from the license server / config) and the user's
 * explicit local override. Platform actuals back this with SharedPreferences
 * (Android) or NSUserDefaults (iOS).
 */
internal interface ConsentStore {
    fun loadCentralPolicyJson(): String?
    fun saveCentralPolicyJson(json: String)
    fun loadOverrideJson(): String?
    fun saveOverrideJson(json: String)
}

internal expect fun createConsentStore(): ConsentStore
