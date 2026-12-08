package io.snapbug.sdk.preferences.datastores.model

import io.snapbug.sdk.sharedprefs.model.SnapbugPreference
import io.snapbug.sdk.sharedprefs.model.SnapbugPreferenceValue

interface SnapbugDatastoreMapper {
    fun fromDatastore(datastoreValue: String) : String
    fun toDatastore(valueForDatastore: String) : String
}

class SnapbugDatastorePreference(
    override val name: String,
    @Suppress("UNUSED_PARAMETER") dataStore: Any? = null,
) : io.snapbug.sdk.sharedprefs.model.SnapbugPreference {

    override suspend fun set(
        columnName: String,
        value: io.snapbug.sdk.sharedprefs.model.SnapbugPreferenceValue
    ) {
        // no op
    }

    override suspend fun columns(): List<String> {
        return emptyList() // no op
    }

    override suspend fun get(columnName: String): io.snapbug.sdk.sharedprefs.model.SnapbugPreferenceValue? {
        return null // no op
    }

}