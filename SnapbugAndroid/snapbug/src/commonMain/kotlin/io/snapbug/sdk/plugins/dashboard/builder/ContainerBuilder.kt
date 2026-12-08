package io.snapbug.sdk.plugins.dashboard.builder

import io.snapbug.sdk.plugins.dashboard.model.config.ContainerConfig
import io.snapbug.sdk.plugins.dashboard.model.config.ElementConfig

abstract class ContainerBuilder {
    open val elements = mutableListOf<ElementConfig>()

    open fun add(element: ElementConfig) {
        elements.add(element)
    }

    abstract fun build(): ContainerConfig
}
