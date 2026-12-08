package io.snapbug.sdk.plugins.deeplinks

import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.plugins.deeplinks.model.DeeplinkModel

abstract class SnapbugDeeplinksConfig : SnapbugPluginConfig {
    abstract fun deeplink(
        link: String,
        label: String? = null,
        description: String? = null,
        block: DeeplinkBuilder.() -> Unit = {},
    )

    internal abstract fun deeplinks(): List<DeeplinkModel>
}

class DeeplinkBuilder(private val link: String) {
    var label: String? = null
    var description: String? = null
    private val parameters = mutableListOf<DeeplinkModel.Parameter>()

    fun param(name: String, autoComplete: List<String> = emptyList()) {
        parameters.add(DeeplinkModel.Parameter(paramName = name, autoComplete = autoComplete))
    }

    internal fun build() = DeeplinkModel(
        link = link,
        label = label,
        description = description,
        parameters = parameters.toList(),
    )
}

class SnapbugDeeplinksConfigImpl : SnapbugDeeplinksConfig() {

    private val deeplinks = mutableListOf<DeeplinkModel>()

    override fun deeplink(
        link: String,
        label: String?,
        description: String?,
        block: DeeplinkBuilder.() -> Unit,
    ) {
        val builder = DeeplinkBuilder(link).apply {
            this.label = label
            this.description = description
        }.apply(block)
        deeplinks.add(builder.build())
    }

    override fun deeplinks(): List<DeeplinkModel> = deeplinks.toList()
}
