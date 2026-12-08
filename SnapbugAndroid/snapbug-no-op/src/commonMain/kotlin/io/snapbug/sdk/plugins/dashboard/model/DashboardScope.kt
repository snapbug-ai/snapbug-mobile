package io.snapbug.sdk.plugins.dashboard.model

import io.snapbug.sdk.plugins.dashboard.builder.FormBuilder
import io.snapbug.sdk.plugins.dashboard.builder.SectionBuilder
import kotlinx.coroutines.flow.Flow

interface DashboardScope {
    fun <T> section(name: String, flow: Flow<T>, content: SectionBuilder.(T) -> Unit)
    fun section(name: String, content: SectionBuilder.() -> Unit)

    fun <T> form(
        name: String,
        submitText: String = "Submit",
        onSubmitted: (Map<String, String>) -> Unit,
        flow: Flow<T>,
        content: FormBuilder.(T) -> Unit,
    )

    fun form(
        name: String,
        submitText: String = "Submit",
        onSubmitted: (Map<String, String>) -> Unit,
        content: FormBuilder.() -> Unit,
    )
}
