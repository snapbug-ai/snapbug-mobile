package io.snapbug.sdk.plugins.dashboard.builder

import io.snapbug.sdk.plugins.dashboard.dsl.DashboardDsl
import io.snapbug.sdk.plugins.dashboard.model.DashboardConfig
import io.snapbug.sdk.plugins.dashboard.model.config.ContainerConfig

@DashboardDsl
class DashboardBuilder(private val id: String) {
    private val containers = mutableListOf<ContainerConfig>()

    fun add(container: ContainerConfig) {
        containers.add(container)
    }

    fun build(): DashboardConfig {
        return DashboardConfig(
            id = id,
            containers = containers
        )
    }
}
