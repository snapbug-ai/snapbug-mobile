package io.snapbug.sdk.plugins.dashboard.dsl

import io.snapbug.sdk.plugins.dashboard.builder.DashboardBuilder
import io.snapbug.sdk.plugins.dashboard.builder.FormBuilder

@DashboardDsl
fun DashboardBuilder.form(
    name: String,
    submitText: String,
    onSubmitted: (Map<String, String>) -> Unit,
    block: FormBuilder.() -> Unit
) {
    val builder = FormBuilder(
        name = name,
        submitText = submitText,
        onSubmitted = onSubmitted
    ).apply {
        block()
    }

    add(builder.build())
}
