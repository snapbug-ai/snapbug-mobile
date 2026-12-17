package io.snapbug.sdk.debugfeedback.flow

/** No-op twin of the live `ProjectRef`: same shape. */
@kotlinx.serialization.Serializable
data class ProjectRef(val id: String, val name: String) {
    /** [name], or [id] when the project has no name. */
    val label: String get() = name.ifBlank { id }
}
