package io.snapbug.sdk.preferences.datastores.model

//import androidx.datastore.core.DataStore
//import androidx.datastore.preferences.core.Preferences
//import androidx.datastore.preferences.core.booleanPreferencesKey
//import androidx.datastore.preferences.core.doublePreferencesKey
//import androidx.datastore.preferences.core.edit
//import androidx.datastore.preferences.core.floatPreferencesKey
//import androidx.datastore.preferences.core.intPreferencesKey
//import androidx.datastore.preferences.core.longPreferencesKey
//import androidx.datastore.preferences.core.stringPreferencesKey
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.sharedprefs.model.SnapbugPreference
import io.snapbug.sdk.sharedprefs.model.SnapbugPreferenceValue
import kotlinx.coroutines.flow.first

interface SnapbugDatastoreMapper {
    fun fromDatastore(datastoreValue: String) : String
    fun toDatastore(valueForDatastore: String) : String
}

//class SnapbugDatastorePreference(
//    override val name: String,
//    private val dataStore: DataStore<Preferences>,
//    private val mapper: SnapbugDatastoreMapper? = null // if we encrypted the datastore
//) : SnapbugPreference {
//
//    override suspend fun set(
//        columnName: String,
//        SnapbugPreferenceValue
//    ) {
//        try {
//            val data = dataStore.data.first().asMap()
//            val key = data.keys.find { it.name == columnName } ?: return
//
//            dataStore.edit {
//                try {
//                    when (it[key]) {
//                        is String -> it[stringPreferencesKey(columnName)] = mapper?.let {
//                            it.toDatastore(value.stringValue!!)
//                        } ?: value.stringValue!!
//                        is Int -> it[intPreferencesKey(columnName)] = value.intValue!!
//                        is Boolean -> it[booleanPreferencesKey(columnName)] = value.booleanValue!!
//                        is Float -> it[floatPreferencesKey(columnName)] = value.floatValue!!
//                        is Long -> it[longPreferencesKey(columnName)] = value.longValue!!
//                        is Double -> it[doublePreferencesKey(columnName)] =
//                            value.floatValue!!.toDouble()
//                    }
//                } catch (t: Throwable) {
//                    SnapbugLogger.logError("cannot update datastore preference", t)
//                }
//            }
//        } catch (t: Throwable) {
//            SnapbugLogger.logError(t.message ?: "cannot edit datastore preference columns", t)
//        }
//    }
//
//    override suspend fun columns(): List<String> {
//        return try {
//            dataStore.data.first().asMap().map { it.key.name }
//        } catch (t: Throwable) {
//            SnapbugLogger.logError(t.message ?: "cannot get datastore preference columns", t)
//            emptyList()
//        }
//    }
//
//    override suspend fun get(columnName: String): io.snapbug.sdk.sharedprefs.model.SnapbugPreferenceValue? {
//        return try {
//            val data = dataStore.data.first().asMap()
//            val key = data.keys.find { it.name == columnName } ?: return null
//            val value = data[key] ?: return null
//
//            return when (value) {
//                is String -> SnapbugPreferenceValue(
//                    stringValue = mapper?.fromDatastore(value) ?: value
//                )
//                is Int -> SnapbugPreferenceValue(intValue = value)
//                is Float -> SnapbugPreferenceValue(floatValue = value)
//                is Double -> SnapbugPreferenceValue(floatValue = value.toFloat())
//                is Boolean -> SnapbugPreferenceValue(booleanValue = value)
//                is Long -> SnapbugPreferenceValue(longValue = value)
//                else -> null
//            }
//        } catch (t: Throwable) {
//            SnapbugLogger.logError(t.message ?: "cannot get datastore preference value", t)
//            null
//        }
//    }
//
//}