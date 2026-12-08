package io.snapbug.sdk.database.core

import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.Protocol
import io.snapbug.sdk.core.SnapbugEncoder
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.database.core.datasource.SnapbugDatabaseProvider
import io.snapbug.sdk.database.core.model.SnapbugDatabaseModel
import io.snapbug.sdk.database.core.model.fromdevice.DatabaseExecuteSqlResponse
import io.snapbug.sdk.database.core.model.fromdevice.sql.DatabaseQueryLogModel
import io.snapbug.sdk.database.core.model.fromdevice.sql.DeviceDataBaseDataModel
import io.snapbug.sdk.database.core.model.fromdevice.sql.QueryResultDataModel
import io.snapbug.sdk.database.core.model.fromdevice.sql.listDeviceDataBaseDataModelToJson
import io.snapbug.sdk.database.core.model.todevice.DatabaseQueryMessage
import io.snapbug.sdk.dsl.SnapbugMarker
import io.snapbug.sdk.utils.currentTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString

internal class SnapbugDatabasePluginImpl(
    private var sender: SnapbugMessageSender,
    private val scope: CoroutineScope,
    @SnapbugMarker
    override val providers: List<SnapbugDatabaseProvider>
) : SnapbugPlugin, SnapbugDatabasePlugin {

    override val key: String = Protocol.FromDevice.Database.Plugin

    // Registered by the app (snapbugRegisterDatabase) and found by the providers' file scan are
    // kept apart: the scan is redone on every getDatabases, and merging it into the registry made
    // the list grow by a full copy per request. The inspector keys its list by id, so a duplicate
    // id took the whole screen down.
    private val registeredDatabases = MutableStateFlow<List<SnapbugDatabaseModel>>(emptyList())
    private val scannedDatabases = MutableStateFlow<List<SnapbugDatabaseModel>>(emptyList())

    override suspend fun onMessageReceived(
        method: String,
        body: String
    ) {
        println("Database: $method & $body")
        when (method) {
            Protocol.ToDevice.Database.Method.GetDatabases -> sendAllDatabases(sender)

            Protocol.ToDevice.Database.Method.Query -> {
                val queryMessage = DatabaseQueryMessage.fromJson(message = body) ?: return
                val databaseModel = allDatabases().find { it.id == queryMessage.database }

                val result = databaseModel?.executeQuery(query = queryMessage.query)
                    ?: DatabaseExecuteSqlResponse.Error(
                        message = "Database not found",
                        originalSql = queryMessage.query,
                    )

                try {
                    sender.send(
                        plugin = Protocol.FromDevice.Database.Plugin,
                        method = Protocol.FromDevice.Database.Method.Query,
                        body = QueryResultDataModel(
                            requestId = queryMessage.requestId,
                            result = SnapbugEncoder.json.encodeToString(result)
                        )
                            .toJson()
                    )
                } catch (t: Throwable) {
                    SnapbugLogger.logError("Database parsing error", t)
                }
            }
        }
    }

    override suspend fun onConnectedToServer() {
        sendAllDatabases(sender)
    }

    @OptIn(SnapbugMarker::class)
    private suspend fun sendAllDatabases(sender: SnapbugMessageSender) {
        scannedDatabases.value = providers.flatMap { it.getAllDataBases(emptyList()) }
        val all = allDatabases().map { DeviceDataBaseDataModel(id = it.id, name = it.displayName) }

        try {
            sender.send(
                plugin = Protocol.FromDevice.Database.Plugin,
                method = Protocol.FromDevice.Database.Method.GetDatabases,
                body = listDeviceDataBaseDataModelToJson(all),
            )
        } catch (t: Throwable) {
            SnapbugLogger.logError("Database parsing error", t)
        }
    }

    /** One entry per id, registered first. */
    private fun allDatabases(): List<SnapbugDatabaseModel> =
        (registeredDatabases.value + scannedDatabases.value).distinctBy { it.id }

    // Apps register from Activity.onCreate, which runs again on every recreation (rotation, theme
    // change). The newest instance replaces the old one under the same id: it is the open one.
    override fun register(snapbugDatabaseModel: SnapbugDatabaseModel) {
        registeredDatabases.update { list ->
            list.filterNot { it.id == snapbugDatabaseModel.id } + snapbugDatabaseModel
        }
    }

    override fun logQuery(dbName: String, sqlQuery: String, bindArgs: List<Any?>) {
        scope.launch {
            try {
                sender.send(
                    plugin = Protocol.FromDevice.Database.Plugin,
                    method = Protocol.FromDevice.Database.Method.LogQuery,
                    body = DatabaseQueryLogModel(
                        dbName = dbName,
                        sqlQuery = sqlQuery,
                        bindArgs = bindArgs.map { it.toString() },
                        timestamp = currentTimeMillis()
                    )
                        .toJson()
                )
            } catch (t: Throwable) {
                SnapbugLogger.logError("Database logging error", t)
            }
        }
    }

    companion object {
        var plugin: SnapbugDatabasePlugin? = null
    }
}