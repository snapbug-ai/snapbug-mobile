package io.snapbug.sdk.plugins.tables

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory
import io.snapbug.sdk.Protocol
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.dsl.SnapbugMarker
import io.snapbug.sdk.error.pluginNotInitialized
import io.snapbug.sdk.plugins.tables.model.TableBuilder
import io.snapbug.sdk.plugins.tables.model.TableItem
import io.snapbug.sdk.plugins.tables.model.tableItemListToJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SnapbugTableConfig : SnapbugPluginConfig

interface SnapbugTablePlugin : SnapbugPlugin {
    fun registerItems(tableItems: List<TableItem>)
}

object SnapbugTable : SnapbugPluginFactory<SnapbugTableConfig, SnapbugTablePlugin> {
    override val name: String = "Table"
    override val pluginId: String = Protocol.ToDevice.Table.Plugin
    override fun createConfig(context: SnapbugContext) = SnapbugTableConfig()
    override fun install(
        pluginConfig: SnapbugTableConfig,
        snapbugConfig: SnapbugConfig
    ): SnapbugTablePlugin {
        return SnapbugTablePluginImpl(
            sender = snapbugConfig.client as SnapbugMessageSender
        )
            .also { SnapbugTablePluginImpl.plugin = it }
    }
}

fun SnapbugTablePlugin.table(tableName: String): TableBuilder {
    return TableBuilder(
        tableName = tableName,
        tablePlugin = this
    )
}

@OptIn(SnapbugMarker::class)
val Snapbug.Companion.tablePlugin: SnapbugTablePlugin
    get() = SnapbugTablePluginImpl.plugin ?: pluginNotInitialized("table")

internal class SnapbugTablePluginImpl(
    private val sender: SnapbugMessageSender,
) : SnapbugPlugin, SnapbugTablePlugin {
    override val key: String = "TABLE"

    private val scope = CoroutineScope(Dispatchers.Default.limitedParallelism(1) + SupervisorJob())

    override suspend fun onMessageReceived(
        method: String,
        body: String,
    ) {
        // no op
    }

    override suspend fun onConnectedToServer() {
        // no op
    }

    override fun registerItems(tableItems: List<TableItem>) {
        sendTable(tableItems)
    }

    private fun sendTable(tableItems: List<TableItem>) {
        scope.launch {
            try {
                sender.send(
                    plugin = Protocol.FromDevice.Table.Plugin,
                    method = Protocol.FromDevice.Table.Method.AddItems,
                    body = tableItemListToJson(tableItems)
                )
            } catch (t: Throwable) {
                SnapbugLogger.logError("Table json mapping error", t)
            }
        }
    }

    companion object {
        var plugin: SnapbugTablePlugin? = null
    }
}
