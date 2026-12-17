package io.snapbug.sdk.debugfeedback.reports

/**
 * The "Autopilot" checkbox on the report send screen; the device user's choice, survives restarts.
 * On: the "Fix" run for the report accepts the plan by itself. Off: questions, plan and acceptance
 * come to the app (Issues). Applies only if the project has "Fix" auto-start enabled.
 *
 * Default when nothing is stored is `false`: decisions stay with the human until they choose otherwise.
 */
internal interface AutopilotPreference {
    fun isEnabled(): Boolean
    fun setEnabled(value: Boolean)
}

internal expect fun createAutopilotPreference(): AutopilotPreference

/** One per process: the send screen writes it, [ReportDraftFactory] reads it when building the report. */
internal val reportAutopilot: AutopilotPreference by lazy { createAutopilotPreference() }

/** Test seam: no platform storage. */
internal class InMemoryAutopilotPreference(initial: Boolean = false) : AutopilotPreference {
    private var value = initial
    override fun isEnabled(): Boolean = value
    override fun setEnabled(value: Boolean) {
        this.value = value
    }
}

internal const val AUTOPILOT_PREFERENCE_KEY = "report_autopilot_enabled"
