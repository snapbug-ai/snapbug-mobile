package io.snapbug.sdk.plugins.dashboard.dsl

import io.snapbug.sdk.plugins.dashboard.builder.ContainerBuilder

@DashboardDsl
fun ContainerBuilder.text(label: String, value: String, color: Int? = null) = Unit

@DashboardDsl
fun ContainerBuilder.label(label: String, color: Int? = null) = Unit
