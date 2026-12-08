package io.snapbug.sdk.plugins.dashboard.dsl

import io.snapbug.sdk.plugins.dashboard.builder.ContainerBuilder

@DashboardDsl
fun ContainerBuilder.plainText(label: String, value: String) = Unit

@DashboardDsl
fun ContainerBuilder.json(label: String, value: String) = Unit
