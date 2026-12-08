package io.snapbug.sdk.plugins.sharedprefs.model

data class SnapbugSharedPreferenceModel(
    val fileName: String,
    val entries: List<Entry> = emptyList(),
) {
    data class Entry(
        val key: String,
        val value: String,
    )
}
