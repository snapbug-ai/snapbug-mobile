package io.snapbug.sdk.plugins.dashboard.model

import io.snapbug.sdk.plugins.dashboard.model.config.ContainerConfig

data class DashboardConfig(
    val id: String,
    val containers: List<ContainerConfig>
)
