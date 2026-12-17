package io.snapbug.reportpackage

/** What the reporter says the report is. `null` everywhere means "Auto": the desktop decides. */
enum class ReportType(val wire: String) {
    BUG("bug"),
    IDEA("idea");

    companion object {
        /** Unknown values (a future SDK) read as "Auto" instead of failing the package. */
        fun fromWire(value: String?): ReportType? =
            value?.trim()?.lowercase()?.let { v -> entries.firstOrNull { it.wire == v } }
    }
}
