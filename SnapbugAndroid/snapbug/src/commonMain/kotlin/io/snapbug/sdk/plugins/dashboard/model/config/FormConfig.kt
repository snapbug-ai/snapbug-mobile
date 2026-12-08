package io.snapbug.sdk.plugins.dashboard.model.config

import io.snapbug.sdk.plugins.dashboard.model.ContainerType

data class FormConfig(
    override val name: String,
    override val elements: List<ElementConfig>,
    val id: String,
    val submitText: String,
    val onSubmitted: (Map<String, String>) -> Unit,
) : ContainerConfig {
    override val containerType: ContainerType = ContainerType.FORM
}
