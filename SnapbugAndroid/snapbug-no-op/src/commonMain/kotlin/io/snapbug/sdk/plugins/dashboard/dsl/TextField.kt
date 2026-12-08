package io.snapbug.sdk.plugins.dashboard.dsl

import io.snapbug.sdk.plugins.dashboard.builder.ContainerBuilder

@DashboardDsl
fun ContainerBuilder.textField(
    id: String,
    label: String,
    placeHolder: String?,
    value: String,
    onSubmitted: (String) -> Unit = {},
) = Unit
