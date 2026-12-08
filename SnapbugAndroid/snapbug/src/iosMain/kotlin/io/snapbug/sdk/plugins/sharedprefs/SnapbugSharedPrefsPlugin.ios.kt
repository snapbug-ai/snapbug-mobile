package io.snapbug.sdk.plugins.sharedprefs

import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.plugins.sharedprefs.model.SnapbugSharedPreferenceModel
import platform.Foundation.NSBundle
import platform.Foundation.NSUserDefaults

internal actual fun buildSnapbugSharedPreferenceDataSource(context: SnapbugContext): SnapbugSharedPreferenceDataSource {
    return SnapbugSharedPreferenceDataSourceIos()
}

/**
 * NSUserDefaults-backed preferences. Only the app's own persistent domain is
 * listed — dictionaryRepresentation() would drown it in hundreds of
 * Apple/locale defaults. Extra suites can be surfaced through the public
 * SnapbugPreferencesPlugin.register(...) API.
 */
private class SnapbugSharedPreferenceDataSourceIos : SnapbugSharedPreferenceDataSource {

    private val defaults: NSUserDefaults get() = NSUserDefaults.standardUserDefaults

    private fun domainName(): String = NSBundle.mainBundle.bundleIdentifier ?: "standard"

    override fun getSharedPreferences(): List<SnapbugSharedPreferenceModel> {
        val name = domainName()
        val domain: Map<Any?, *> = defaults.persistentDomainForName(name) ?: emptyMap<Any?, Any?>()
        val entries = domain.mapNotNull { (key, value) ->
            (key as? String)?.let {
                SnapbugSharedPreferenceModel.Entry(key = it, value = value?.toString() ?: "null")
            }
        }.sortedBy { it.key }
        return listOf(SnapbugSharedPreferenceModel(fileName = name, entries = entries))
    }

    override fun getSharedPreferenceValue(fileName: String, key: String): String? {
        return defaults.objectForKey(key)?.toString()
    }

    override fun setSharedPreferenceValue(fileName: String, key: String, value: String) {
        defaults.setObject(value, forKey = key)
    }
}
