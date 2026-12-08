package io.snapbug.sdk.plugins.tables.model

import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

data class TableItem(
    val id: String,
    val name: String,
    val createdAt: Long,
    val columns: List<TableColumnConfig>,
)

data class TableColumnConfig(
    val columnName: String,
    val value: String,
)

infix fun String.toParam(value: String) = TableColumnConfig(
    columnName = this,
    value = value,
)

// --- JSON Serialization ---

internal fun tableItemListToJson(items: Collection<TableItem>): String {
    return SnapbugEncoder.json.encodeToString(items.map { it.toRemote() })
}

@Serializable
internal class TableItemRemote(
    val id: String,
    val name: String,
    val createdAt: Long,
    val columns: List<TableColumnRemote>,
)

@Serializable
internal class TableColumnRemote(
    val column: String,
    val value: String,
)

// --- Mapping ---

internal fun TableItem.toRemote(): TableItemRemote = TableItemRemote(
    id = id,
    name = name,
    createdAt = createdAt,
    columns = columns.map { it.toRemote() }
)

internal fun TableColumnConfig.toRemote(): TableColumnRemote = TableColumnRemote(
    column = columnName,
    value = value
)
