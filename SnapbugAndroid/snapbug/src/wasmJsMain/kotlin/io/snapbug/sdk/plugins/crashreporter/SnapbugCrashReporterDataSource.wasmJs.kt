package io.snapbug.sdk.plugins.crashreporter

import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.plugins.crashreporter.model.CrashReportDataModel

internal actual fun buildSnapbugCrashReporterDataSource(context: SnapbugContext): SnapbugCrashReporterDataSource = object : SnapbugCrashReporterDataSource {
    override fun saveCrash(crash: CrashReportDataModel) {}
    override fun loadPendingCrashes(): List<CrashReportDataModel> = emptyList()
    override fun deleteCrash(crashId: String) {}
}

internal actual fun setupUncaughtExceptionHandler(
    context: SnapbugContext,
    onCrash: (CrashInfo) -> Unit,
) {
}

internal actual fun crashEnvironment(context: SnapbugContext): CrashEnvironment = CrashEnvironment()
