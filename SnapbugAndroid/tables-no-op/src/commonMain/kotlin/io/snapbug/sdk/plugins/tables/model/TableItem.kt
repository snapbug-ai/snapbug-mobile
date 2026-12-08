package io.snapbug.sdk.plugins.tables.model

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

class TableBuilder(
    val tableName: String,
    private val tablePlugin: io.snapbug.sdk.plugins.tables.SnapbugTablePlugin?,
) {
    fun log(vararg columns: TableColumnConfig) = Unit
}
