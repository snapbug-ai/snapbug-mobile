package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.reportpackage.ReportType
import kotlin.concurrent.Volatile

/**
 * "Auto · Bug · Idea" picked on a send screen, for that one report only. `null` is "Auto": the
 * desktop decides from the text and voice.
 *
 * Not persisted and consumed by the send: an explicit type outranks the desktop's detection, so a
 * choice left over from an earlier report must never ride along with a later one (a voice note
 * about a crash going out as "idea"). Screens with the switch [reset] it when they open and
 * [take] it when they send; flows without the switch never read it.
 */
internal class ReportTypeChoice {
    @Volatile
    private var value: ReportType? = null

    fun get(): ReportType? = value

    fun set(type: ReportType?) {
        value = type
    }

    fun reset() {
        value = null
    }

    /** The choice for the report being sent now; the next one starts from "Auto". */
    fun take(): ReportType? = value.also { value = null }
}

/** One per process, shared by the SDK screens and [io.snapbug.sdk.debugfeedback.SnapbugReports]. */
internal val reportTypeChoice = ReportTypeChoice()
