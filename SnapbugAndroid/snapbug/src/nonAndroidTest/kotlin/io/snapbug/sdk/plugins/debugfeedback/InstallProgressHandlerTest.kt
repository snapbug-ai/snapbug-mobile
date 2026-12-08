@file:OptIn(io.snapbug.sdk.dsl.SnapbugMarker::class)

package io.snapbug.sdk.plugins.debugfeedback

import io.snapbug.sdk.SnapbugFile
import io.snapbug.sdk.core.SnapbugFileSender
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.model.SnapbugFileInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class InstallProgressHandlerTest {
    private class FakeMessageSender : SnapbugMessageSender {
        val sent = mutableListOf<Pair<String, String>>()
        override suspend fun send(plugin: String, method: String, body: String) { sent += method to body }
        override suspend fun sendPendingMessages() = Unit
    }
    private class FakeFileSender : SnapbugFileSender {
        override suspend fun send(file: SnapbugFile, infos: SnapbugFileInfo) = Unit
    }
    private fun CoroutineScope.newPlugin(
        sender: FakeMessageSender = FakeMessageSender(),
        device: InstallDevice? = null,
    ) = SnapbugDebugFeedbackPluginImpl(
        sender = sender,
        fileSender = FakeFileSender(),
        binarySender = RefusingBinarySender,
        coroutineScope = this,
        deviceInfo = { device },
    )

    @Test fun `installProgress updates installRun flow`() = runTest {
        val p = newPlugin()
        p.onMessageReceived("installProgress",
            """{"runId":"install-1","status":"RUNNING","steps":[],"log":"","error":null}""")
        assertEquals("RUNNING", p.installRun.value?.status)
        p.onMessageReceived("installProgress",
            """{"runId":"install-1","status":"COMPLETED","steps":[],"log":"done","error":null}""")
        assertEquals("COMPLETED", p.installRun.value?.status)
    }

    @Test fun `installTask sends the phone description`() = runTest {
        val sender = FakeMessageSender()
        val p = newPlugin(sender, InstallDevice("Pixel 8", "Google", "google/shiba/shiba:15/AP"))
        p.installTask("task-1")
        testScheduler.advanceUntilIdle()
        assertEquals(
            "installTask" to """{"taskId":"task-1","device":{"model":"Pixel 8","manufacturer":"Google","fingerprint":"google/shiba/shiba:15/AP"}}""",
            sender.sent.single(),
        )
    }

    @Test fun `installTask without device info sends only taskId`() = runTest {
        val sender = FakeMessageSender()
        newPlugin(sender).installTask("task-1")
        testScheduler.advanceUntilIdle()
        assertEquals("installTask" to """{"taskId":"task-1"}""", sender.sent.single())
    }

    @Test fun `requestFixApkChunk sends fixApkRead`() = runTest {
        val sender = FakeMessageSender()
        newPlugin(sender).requestFixApkChunk("install-1", 524288, 1000)
        assertEquals("fixApkRead" to """{"runId":"install-1","offset":524288,"length":1000}""", sender.sent.single())
    }

    @Test fun `fixApkData is decoded into chunks`() = runTest {
        val p = newPlugin()
        val got = mutableListOf<FixApkChunk>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) { p.fixApkChunks.collect { got += it } }
        p.onMessageReceived("fixApkData", """{"runId":"r","offset":0,"data":"AQID"}""")
        p.onMessageReceived("fixApkData", """{"runId":"r","offset":3,"error":"run not found"}""")
        p.onMessageReceived("fixApkData", """{"runId":"r","offset":6,"data":"!!not base64"}""")
        testScheduler.advanceUntilIdle()
        job.cancel()
        assertEquals(listOf(1, 2, 3), got[0].data?.map { it.toInt() })
        assertEquals("run not found", got[1].error)
        assertEquals(null, got[1].data)
        assertNotNull(got[2].error)
        assertEquals(null, got[2].data)
    }
}
