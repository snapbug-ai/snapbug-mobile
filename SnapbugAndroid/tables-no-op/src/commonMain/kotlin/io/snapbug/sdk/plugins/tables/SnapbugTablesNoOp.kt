package io.snapbug.sdk.plugins.tables

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory
import io.snapbug.sdk.Protocol
import io.snapbug.sdk.dsl.SnapbugMarker
import io.snapbug.sdk.error.pluginNotInitialized
import io.snapbug.sdk.plugins.tables.model.TableBuilder
import io.snapbug.sdk.plugins.tables.model.TableItem

interface SnapbugTablePlugin : SnapbugPlugin {
    fun registerItems(tableItems: List<TableItem>)
}

class SnapbugTableConfig internal constructor() : SnapbugPluginConfig

object SnapbugTable : SnapbugPluginFactory<SnapbugTableConfig, SnapbugTablePlugin> {
    override val name: String = "Table"
    override val pluginId: String = Protocol.ToDevice.Table.Plugin
    override fun createConfig(context: SnapbugContext) = SnapbugTableConfig()
    override fun install(
        pluginConfig: SnapbugTableConfig,
        snapbugConfig: SnapbugConfig
    ): SnapbugTablePlugin {
        return SnapbugTablePluginNoOp.also { SnapbugTablePluginNoOp.plugin = it }
    }
}

fun SnapbugTablePlugin.table(tableName: String): TableBuilder =
    TableBuilder(tableName = tableName, tablePlugin = this)

@OptIn(SnapbugMarker::class)
val Snapbug.Companion.tablePlugin: SnapbugTablePlugin
    get() = SnapbugTablePluginNoOp.plugin ?: pluginNotInitialized("table")

private object SnapbugTablePluginNoOp : SnapbugTablePlugin {
    var plugin: SnapbugTablePlugin? = null

    override val key: String = "TABLE"

    override suspend fun onMessageReceived(method: String, body: String) {
        // no-op
    }

    override suspend fun onConnectedToServer() {
        // no-op
    }

    override fun registerItems(tableItems: List<TableItem>) {
        // no-op
    }
}
