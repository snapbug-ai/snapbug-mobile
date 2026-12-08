package io.snapbug.sdk.debugfeedback.consent

import io.snapbug.annotation.report.ReportDataCategory
import io.snapbug.annotation.report.ReportDataPolicy
import io.snapbug.annotation.report.isEnabled

/** Result of collapsing checkbox state back into a persistable override + a wire-level category list. */
internal data class ConsentResult(val override: ReportDataPolicy, val consentCategories: List<String>)

/**
 * Pure (UI-free, testable) mapper between a [ReportDataPolicy] seed and the
 * per-category checkbox state shown in the consent section of the annotation
 * screen.
 */
internal object ConsentSelectionMapper {
    /** Seed policy → checkbox state for all 6 categories (declaration order). */
    fun toChecks(seed: ReportDataPolicy): Map<ReportDataCategory, Boolean> =
        ReportDataCategory.entries.associateWith { seed.isEnabled(it) }

    /** Checkbox state → explicit override policy + enabled category names (declaration order). */
    fun fromChecks(checks: Map<ReportDataCategory, Boolean>): ConsentResult {
        val enabled = ReportDataCategory.entries.associateWith { checks[it] ?: false }
        val names = ReportDataCategory.entries.filter { enabled.getValue(it) }.map { it.name }
        return ConsentResult(override = ReportDataPolicy(enabled = enabled), consentCategories = names)
    }
}
