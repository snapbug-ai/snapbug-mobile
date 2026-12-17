package io.snapbug.sdk.debugfeedback.issues

/**
 * The fix can be installed on the phone once the report's Flow run is done: its branch passed review
 * and acceptance. The desktop refuses to install an intermediate branch.
 */
internal fun fixInstallable(flowStatus: String?): Boolean = flowStage(flowStatus) == FlowStage.DONE

/**
 * The issue's project can be changed only while no run has started: no inbox item yet (`null`),
 * or Flow's `new` / `cancelled` / `dismissed` (its inbox has no `rejected`). Mirrors the desktop's own
 * check, which still decides.
 */
internal fun projectChangeable(flowStatus: String?): Boolean =
    flowStatus == null || flowStatus == "new" || flowStatus == "cancelled" || flowStatus == "dismissed"

/**
 * The issue's current project as the card shows it: the optimistic pick first, then the desktop's
 * attribution; a project without a name reads as its id ([ProjectRef.label]). `null` = not determined.
 */
internal fun currentProjectLabel(
    picked: io.snapbug.sdk.debugfeedback.flow.ProjectRef?,
    projectId: String?,
    projectName: String?,
): String? = picked?.label
    ?: projectName?.takeIf { it.isNotBlank() }
    ?: projectId?.takeIf { it.isNotBlank() }
