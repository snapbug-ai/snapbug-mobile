@file:OptIn(ExperimentalUuidApi::class)

package io.snapbug.sdk.plugins.tables.model

import io.snapbug.sdk.plugins.tables.SnapbugTablePlugin
import io.snapbug.sdk.utils.currentTimeMillis
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

class TableBuilder(
    val tableName: String,
    private val tablePlugin: SnapbugTablePlugin?,
) {
    fun log(vararg columns: TableColumnConfig) {
        val dashboardConfig = TableItem(
            id = Uuid.random().toString(),
            name = tableName,
            columns = columns.toList(),
            createdAt = currentTimeMillis(),
        )

        tablePlugin?.registerItems(listOf(dashboardConfig))
    }
}