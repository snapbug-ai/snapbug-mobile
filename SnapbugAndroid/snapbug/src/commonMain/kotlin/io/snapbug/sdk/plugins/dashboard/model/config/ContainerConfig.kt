package io.snapbug.sdk.plugins.dashboard.model.config

import io.snapbug.sdk.plugins.dashboard.model.ContainerType

sealed interface ContainerConfig {
    val name: String
    val elements: List<ElementConfig>
    val containerType: ContainerType
}
