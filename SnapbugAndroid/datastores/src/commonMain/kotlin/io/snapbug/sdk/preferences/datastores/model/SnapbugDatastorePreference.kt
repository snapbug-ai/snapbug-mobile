package io.snapbug.sdk.preferences.datastores.model

import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.sharedprefs.model.SnapbugPreference
import io.snapbug.sdk.sharedprefs.model.SnapbugPreferenceValue
import kotlinx.coroutines.flow.first

interface SnapbugDatastoreMapper {
    fun fromDatastore(datastoreValue: String) : String
    fun toDatastore(valueForDatastore: String) : String
}
