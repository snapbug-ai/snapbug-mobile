package io.snapbug.sdk.plugins.dashboard

import io.snapbug.sdk.plugins.dashboard.builder.FormBuilder
import io.snapbug.sdk.plugins.dashboard.builder.SectionBuilder
import io.snapbug.sdk.plugins.dashboard.model.DashboardScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow

// No-op implementation
fun CoroutineScope.snapbugDashboard(id: String, block: DashboardScope.() -> Unit): Job {
    NoOpDashboardScope.block()
    return Job().apply { complete() }
}

private object NoOpDashboardScope : DashboardScope {
    override fun <T> section(name: String, flow: Flow<T>, content: SectionBuilder.(T) -> Unit) = Unit
    override fun section(name: String, content: SectionBuilder.() -> Unit) = Unit

    override fun <T> form(
        name: String,
        submitText: String,
        onSubmitted: (Map<String, String>) -> Unit,
        flow: Flow<T>,
        content: FormBuilder.(T) -> Unit,
    ) = Unit

    override fun form(
        name: String,
        submitText: String,
        onSubmitted: (Map<String, String>) -> Unit,
        content: FormBuilder.() -> Unit,
    ) = Unit
}
