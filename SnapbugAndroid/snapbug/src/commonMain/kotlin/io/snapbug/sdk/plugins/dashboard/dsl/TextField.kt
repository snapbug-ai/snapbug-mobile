package io.snapbug.sdk.plugins.dashboard.dsl

import io.snapbug.sdk.plugins.dashboard.builder.ContainerBuilder
import io.snapbug.sdk.plugins.dashboard.model.config.TextFieldConfig

@DashboardDsl
fun ContainerBuilder.textField(
    id: String,
    label: String,
    placeHolder: String?,
    value: String,
    onSubmitted: (String) -> Unit = {},
) {
    add(
        TextFieldConfig(
            id = id,
            label = label,
            placeHolder = placeHolder,
            value = value,
            onSubmitted = onSubmitted,
        )
    )
}
