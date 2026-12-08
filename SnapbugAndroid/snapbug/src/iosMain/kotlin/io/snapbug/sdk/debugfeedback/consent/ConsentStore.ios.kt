package io.snapbug.sdk.debugfeedback.consent

import platform.Foundation.NSUserDefaults

internal actual fun createConsentStore(): ConsentStore = IosConsentStore

private object IosConsentStore : ConsentStore {
    private val defaults = NSUserDefaults.standardUserDefaults
    override fun loadCentralPolicyJson() = defaults.stringForKey("snapbug_consent_central")
    override fun saveCentralPolicyJson(json: String) { defaults.setObject(json, forKey = "snapbug_consent_central") }
    override fun loadOverrideJson() = defaults.stringForKey("snapbug_consent_override")
    override fun saveOverrideJson(json: String) { defaults.setObject(json, forKey = "snapbug_consent_override") }
}
