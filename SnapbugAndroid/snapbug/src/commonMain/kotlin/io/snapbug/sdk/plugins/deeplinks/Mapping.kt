package io.snapbug.sdk.plugins.deeplinks

import io.snapbug.sdk.core.SnapbugEncoder
import io.snapbug.sdk.plugins.deeplinks.model.DeeplinkModel
import io.snapbug.sdk.plugins.deeplinks.model.DeeplinkParameterRemote
import io.snapbug.sdk.plugins.deeplinks.model.DeeplinkRemote
import io.snapbug.sdk.plugins.deeplinks.model.DeeplinksRemote
import kotlinx.serialization.encodeToString

internal fun toDeeplinksJson(deeplinks: List<DeeplinkModel>): String {
    val dto = DeeplinksRemote(deeplinks.map { it.toRemote() })
    return SnapbugEncoder.json.encodeToString(dto)
}

internal fun DeeplinkModel.toRemote(): DeeplinkRemote = DeeplinkRemote(
    label = label,
    link = link,
    description = description,
    parameters = parameters.map { it.toRemote() }
)

internal fun DeeplinkModel.Parameter.toRemote(): DeeplinkParameterRemote = DeeplinkParameterRemote(
    paramName = paramName,
    autoComplete = autoComplete
)
