package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.reportpackage.ReportRunMode
import io.snapbug.reportpackage.ReportVerify
import kotlin.concurrent.Volatile

/** "How to fix" and "Verification" picked on a send screen; both `null` = defaults. */
internal data class ReportRunOptions(val runMode: ReportRunMode? = null, val verify: ReportVerify? = null)

/**
 * The run options for one report only, like [ReportTypeChoice]: an older desktop rejects a manifest
 * with these keys, so a sticky "Quick" would break every later report there. Screens with the block
 * [reset] it when they open and [take] it when they send.
 */
internal class ReportRunChoice {
    @Volatile
    private var value = ReportRunOptions()

    fun get(): ReportRunOptions = value

    fun set(options: ReportRunOptions) {
        value = options
    }

    fun reset() {
        value = ReportRunOptions()
    }

    fun take(): ReportRunOptions = value.also { value = ReportRunOptions() }
}

internal val reportRunChoice = ReportRunChoice()
