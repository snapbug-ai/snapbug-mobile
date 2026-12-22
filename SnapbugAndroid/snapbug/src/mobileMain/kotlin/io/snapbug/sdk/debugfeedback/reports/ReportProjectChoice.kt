package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.sdk.debugfeedback.flow.ProjectRef
import kotlin.concurrent.Volatile

/**
 * The desktop project picked on a send screen, for that one report only. `null` is "not chosen":
 * the desktop attributes the report itself.
 *
 * Not persisted and consumed by the send, like [ReportTypeChoice]: a project picked for one report
 * must never ride along with a later one. Screens with the picker [reset] it when they open and
 * [take] it when they send.
 */
internal class ReportProjectChoice {
    @Volatile
    private var value: ProjectRef? = null

    fun get(): ProjectRef? = value

    fun set(project: ProjectRef?) {
        value = project
    }

    fun reset() {
        value = null
    }

    /** The choice for the report being sent now; the next one starts from "not chosen". */
    fun take(): ProjectRef? = value.also { value = null }
}

/** One per process, shared by the SDK screens and [io.snapbug.sdk.debugfeedback.SnapbugReports]. */
internal val reportProjectChoice = ReportProjectChoice()

/**
 * A send screen without its own type/project picker opens: both one-shot choices start from
 * "not chosen", so a value left by an earlier screen can't ride along with this report. Called
 * when the screen opens, never right before the send's `take()`.
 */
internal fun resetReportChoices() {
    reportTypeChoice.reset()
    reportProjectChoice.reset()
    reportRunChoice.reset()
}
