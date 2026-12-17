@file:OptIn(ExperimentalSerializationApi::class)

package io.snapbug.sdk.plugins.dashboard.mapper

import io.snapbug.sdk.plugins.dashboard.model.DashboardCallback
import io.snapbug.sdk.plugins.dashboard.model.DashboardCallback.ButtonCallback
import io.snapbug.sdk.plugins.dashboard.model.DashboardCallback.CheckBoxCallback
import io.snapbug.sdk.plugins.dashboard.model.DashboardCallback.FormCallback
import io.snapbug.sdk.plugins.dashboard.model.DashboardCallback.TextFieldCallback
import io.snapbug.sdk.plugins.dashboard.model.DashboardConfig
import io.snapbug.sdk.plugins.dashboard.model.config.ButtonConfig
import io.snapbug.sdk.plugins.dashboard.model.config.CheckBoxConfig
import io.snapbug.sdk.plugins.dashboard.model.config.ContainerConfig
import io.snapbug.sdk.plugins.dashboard.model.config.ElementConfig
import io.snapbug.sdk.plugins.dashboard.model.config.FormConfig
import io.snapbug.sdk.plugins.dashboard.model.config.HtmlConfig
import io.snapbug.sdk.plugins.dashboard.model.config.LabelConfig
import io.snapbug.sdk.plugins.dashboard.model.config.MarkdownConfig
import io.snapbug.sdk.plugins.dashboard.model.config.PlainTextConfig
import io.snapbug.sdk.plugins.dashboard.model.config.SectionConfig
import io.snapbug.sdk.plugins.dashboard.model.config.TextConfig
import io.snapbug.sdk.plugins.dashboard.model.config.TextFieldConfig
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

internal fun DashboardConfig.toJson(
    registerCallback: (DashboardCallback) -> Unit,
): JsonObject {
    return buildJsonObject {
        put("dashboardId", id)
        putJsonArray("containers") {
            addAll(containers.map { container ->
                container.toJson(
                    dashboardId = id,
                    registerCallback = registerCallback,
                )
            })
        }
    }
}

internal fun ContainerConfig.toJson(
    registerCallback: (DashboardCallback) -> Unit,
    dashboardId: String,
): JsonObject = buildJsonObject {
    put("name", name)
    putJsonArray("elements") {
        addAll(elements.map { element ->
            parseElementConfig(
                element = element,
                registerCallback = registerCallback,
                dashboardId = dashboardId
            )
        })
    }

    put(
        "containerConfig",
        when (this@toJson) {
            is FormConfig -> this@toJson.toJson(dashboardId, registerCallback)
            is SectionConfig -> this@toJson.toJson()
        }
    )
}

private fun parseElementConfig(
    element: ElementConfig,
    registerCallback: (DashboardCallback) -> Unit,
    dashboardId: String,
): JsonObject = when (element) {
    is ButtonConfig -> {
        val actionId = createActionId(dashboardId, element.id)
        registerCallback(
            ButtonCallback(
                id = actionId,
                action = element.onClick,
            )
        )
        element.toJson(
            actionId = actionId,
        )
    }

    is LabelConfig -> element.toJson()
    is TextConfig -> element.toJson()
    is PlainTextConfig -> element.toJson()
    is MarkdownConfig -> element.toJson()
    is HtmlConfig -> element.toJson()
    is TextFieldConfig -> {
        val actionId = createActionId(dashboardId, element.id)

        registerCallback(
            TextFieldCallback(
                id = actionId,
                action = element.onSubmitted,
            )
        )
        element.toJson(
            actionId = actionId
        )
    }

    is CheckBoxConfig -> {
        val actionId = createActionId(dashboardId, element.id)
        registerCallback(
            CheckBoxCallback(
                id = actionId,
                action = element.onUpdated,
            )
        )
        element.toJson(
            actionId = actionId,
        )
    }
}

private fun createActionId(dashboardId: String, elementId: String) = dashboardId + "_" + elementId

private fun FormConfig.toJson(
    dashboardId: String,
    registerCallback: (DashboardCallback) -> Unit,
): JsonObject {
    val actionId = createActionId(dashboardId, id)

    registerCallback(
        FormCallback(
            id = actionId,
            actions = onSubmitted
        )
    )

    return buildJsonObject {
        put("formId", actionId)
        put("submitText", submitText)
        put("containerType", containerType.name)
    }
}

private fun SectionConfig.toJson(): JsonObject = buildJsonObject {
    put("containerType", containerType.name)
}

internal fun ButtonConfig.toJson(actionId: String): JsonObject = buildJsonObject {
    putJsonObject("button") {
        put("text", text)
        put("id", actionId)
    }
}

internal fun LabelConfig.toJson(): JsonObject = buildJsonObject {
    putJsonObject("label") {
        put("label", label)
        color?.let { put("color", it) }
    }
}

internal fun TextConfig.toJson(): JsonObject = buildJsonObject {
    putJsonObject("text") {
        put("label", label)
        put("value", value)
        color?.let { put("color", it) }
    }
}

internal fun TextFieldConfig.toJson(actionId: String): JsonObject = buildJsonObject {
    putJsonObject("textField") {
        put("id", actionId)
        put("label", label)
        put("placeHolder", placeHolder)
        put("value", value)
    }
}

internal fun CheckBoxConfig.toJson(actionId: String) = buildJsonObject {
    putJsonObject("checkBox") {
        put("id", actionId)
        put("label", label)
        put("value", value)
    }
}

internal fun PlainTextConfig.toJson() = buildJsonObject {
    putJsonObject("plainText") {
        put("label", label)
        put("value", value)
        put("type", type)
    }
}

internal fun MarkdownConfig.toJson() = buildJsonObject {
    putJsonObject("markdown") {
        put("label", label)
        put("value", value)
    }
}

internal fun HtmlConfig.toJson() = buildJsonObject {
    putJsonObject("html") {
        put("label", label)
        put("value", value)
    }
}
