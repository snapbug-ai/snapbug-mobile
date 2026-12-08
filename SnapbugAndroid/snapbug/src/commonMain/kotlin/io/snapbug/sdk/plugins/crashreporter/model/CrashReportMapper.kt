package io.snapbug.sdk.plugins.crashreporter.model

import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.encodeToString

internal fun CrashReportDataModel.toJson(): String {
    return SnapbugEncoder.json.encodeToString(this)
}

internal fun crashReportFromJson(jsonString: String): CrashReportDataModel? {
    return try {
        SnapbugEncoder.json.decodeFromString<CrashReportDataModel>(jsonString)
    } catch (t: Throwable) {
        SnapbugLogger.logError("Crash report parsing error", t)
        null
    }
}

internal fun crashReportsListToJson(crashes: List<CrashReportDataModel>): String {
    return SnapbugEncoder.json.encodeToString(crashes)
}
