package io.snapbug.sdk.plugins.analytics.mapper

import io.snapbug.sdk.core.SnapbugEncoder
import io.snapbug.sdk.plugins.analytics.model.AnalyticsItem
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

internal fun analyticsItemsToJson(item: AnalyticsItem): String {
    return SnapbugEncoder.json.encodeToString(
        listOf(
            item.toSerializable()
        )
    )
}

/** JSON array of [items]; `"[]"` when empty. Used by [io.snapbug.sdk.plugins.analytics.SnapbugAnalyticsPlugin.snapshot]. */
internal fun analyticsItemsListToJson(items: List<AnalyticsItem>): String {
    return SnapbugEncoder.json.encodeToString(items.map { it.toSerializable() })
}

@Serializable
internal class AnalyticsItemSerializable(
    val id: String,
    val analyticsTableId: String,
    val eventName: String,
    val createdAt: Long,
    val properties: List<AnalyticsPropertySerializable>,
)

@Serializable
internal class AnalyticsPropertySerializable(
    val name: String,
    val value: String,
)

internal fun AnalyticsItem.toSerializable(): AnalyticsItemSerializable {
    return AnalyticsItemSerializable(
        id = id,
        analyticsTableId = analyticsTableId,
        eventName = eventName,
        createdAt = createdAt,
        properties = properties.map {
            AnalyticsPropertySerializable(
                name = it.name,
                value = it.value
            )
        }
    )
}
