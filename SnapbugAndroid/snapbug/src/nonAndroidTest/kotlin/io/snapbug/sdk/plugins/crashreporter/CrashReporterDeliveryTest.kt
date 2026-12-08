package io.snapbug.sdk.plugins.crashreporter

import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.plugins.crashreporter.model.CrashReportDataModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CrashReporterDeliveryTest {

    private class FakeDataSource(crashes: List<CrashReportDataModel>) : SnapbugCrashReporterDataSource {
        val stored = crashes.toMutableList()
        override fun saveCrash(crash: CrashReportDataModel) {
            stored += crash
        }
        override fun loadPendingCrashes() = stored.toList()
        override fun deleteCrash(crashId: String) {
            stored.removeAll { it.crashId == crashId }
        }
    }

    private class FakeSender(private val fail: Boolean) : SnapbugMessageSender {
        val sent = mutableListOf<String>()
        val queued = mutableListOf<String>()

        // The offline queue lives in memory, so a crash parked there dies with the process:
        // it must not count as delivered.
        override suspend fun send(plugin: String, method: String, body: String) {
            queued += body
        }
        override suspend fun sendImmediate(plugin: String, method: String, body: String) {
            if (fail) error("transport down")
            sent += body
        }
        override suspend fun sendPendingMessages() = Unit
    }

    private val crash = CrashReportDataModel(
        crashId = "c1",
        timestamp = 1L,
        exceptionType = "E",
        exceptionMessage = "m",
        stackTrace = "s",
    )

    private fun plugin(scope: TestScope, sender: FakeSender, dataSource: FakeDataSource) =
        SnapbugCrashReporterPluginImpl(
            context = SnapbugContext(),
            sender = sender,
            coroutineScope = TestScope(StandardTestDispatcher(scope.testScheduler)),
            dataSource = dataSource,
        )

    @Test
    fun crashIsDeletedOnlyAfterItWasSent() = runTest {
        val dataSource = FakeDataSource(listOf(crash))
        val sender = FakeSender(fail = false)

        plugin(this, sender, dataSource).onConnectedToServer()
        advanceUntilIdle()

        assertEquals(1, sender.sent.size)
        assertTrue(dataSource.stored.isEmpty())
    }

    @Test
    fun failedSendKeepsTheCrashForTheNextConnection() = runTest {
        val dataSource = FakeDataSource(listOf(crash))

        plugin(this, FakeSender(fail = true), dataSource).onConnectedToServer()
        advanceUntilIdle()

        assertEquals(listOf("c1"), dataSource.stored.map { it.crashId })
    }
}
