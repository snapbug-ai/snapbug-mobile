package io.snapbug.sdk.plugins.dashboard.builder

import io.snapbug.sdk.plugins.dashboard.model.config.SectionConfig

class SectionBuilder(val name: String) : ContainerBuilder() {

    override fun build(): SectionConfig {
        return SectionConfig(name, elements)
    }
}
