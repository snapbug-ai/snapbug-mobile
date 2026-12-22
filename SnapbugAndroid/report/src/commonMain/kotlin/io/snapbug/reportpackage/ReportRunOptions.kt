package io.snapbug.reportpackage

/** How the reporter wants the fix to run. `null` everywhere means the full run with a plan. */
enum class ReportRunMode(val wire: String) {
    QUICK("quick");

    companion object {
        /** Unknown values (a future SDK) read as the full run instead of failing the package. */
        fun fromWire(value: String?): ReportRunMode? =
            value?.trim()?.lowercase()?.let { v -> entries.firstOrNull { it.wire == v } }
    }
}

/** Whether the reporter wants on-device verification. `null` means the desktop decides. */
enum class ReportVerify(val wire: String) {
    NONE("none");

    companion object {
        /** Unknown values (a future SDK) read as "desktop decides" instead of failing the package. */
        fun fromWire(value: String?): ReportVerify? =
            value?.trim()?.lowercase()?.let { v -> entries.firstOrNull { it.wire == v } }
    }
}
