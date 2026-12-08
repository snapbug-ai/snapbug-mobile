package io.snapbug.sdk.database.core

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.database.core.datasource.SnapbugDatabaseProvider
import io.snapbug.sdk.database.core.model.SnapbugDatabaseModel
import io.snapbug.sdk.database.core.model.SnapbugFileDatabaseModel
import io.snapbug.sdk.database.core.model.fromdevice.DatabaseExecuteResponse
import io.snapbug.sdk.database.core.model.fromdevice.sql.DeviceDataBaseDataModel
import io.snapbug.sdk.dsl.SnapbugMarker
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class SnapbugDatabasePluginImplTest {

    private class RecordingSender : SnapbugMessageSender {
        val bodies = mutableListOf<String>()
        override suspend fun send(plugin: String, method: String, body: String) {
            if (method == Protocol.FromDevice.Database.Method.GetDatabases) bodies += body
        }
        override suspend fun sendPendingMessages() = Unit
    }

    private class Room(override val id: String) : SnapbugDatabaseModel {
        override val displayName: String = id
        override suspend fun executeQuery(query: String): DatabaseExecuteResponse = error("unused")
    }

    private val scanned = object : SnapbugDatabaseProvider {
        @SnapbugMarker
        override fun getAllDataBases(registeredDatabases: List<SnapbugDatabaseModel>) =
            listOf(SnapbugFileDatabaseModel("/data/dogs.db", "dogs.db", "/data/dogs.db"))
    }

    private fun lastIds(sender: RecordingSender): List<String> =
        Json.decodeFromString<List<DeviceDataBaseDataModel>>(sender.bodies.last()).map { it.id }

    @Test
    fun repeatedRequestsDoNotDuplicateScannedDatabases() = runTest {
        val sender = RecordingSender()
        val plugin = SnapbugDatabasePluginImpl(sender, TestScope(), listOf(scanned))

        repeat(3) { plugin.onMessageReceived(Protocol.ToDevice.Database.Method.GetDatabases, "") }

        assertEquals(listOf("/data/dogs.db"), lastIds(sender))
    }

    @Test
    fun reRegisteringAnIdKeepsOneEntry() = runTest {
        val sender = RecordingSender()
        val plugin = SnapbugDatabasePluginImpl(sender, TestScope(), listOf(scanned))

        plugin.register(Room("dogs")) // Activity.onCreate
        plugin.register(Room("dogs")) // ...again after a rotation
        plugin.onMessageReceived(Protocol.ToDevice.Database.Method.GetDatabases, "")

        assertEquals(listOf("dogs", "/data/dogs.db"), lastIds(sender))
    }
}
