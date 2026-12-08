package io.snapbug.sdk.sharedprefs.model

interface SnapbugPreference {
    val name: String

    suspend fun set(
        columnName: String,
        value: SnapbugPreferenceValue
    )

    suspend fun columns(): List<String>

    suspend fun get(
        columnName: String,
    ) : SnapbugPreferenceValue?
}

data class SnapbugPreferenceValue(
    val stringValue: String? = null,
    val intValue: Int? = null,
    val floatValue: Float? = null,
    val booleanValue: Boolean? = null,
    val longValue: Long? = null,
    val setStringValue: Set<String>? = null,
)
