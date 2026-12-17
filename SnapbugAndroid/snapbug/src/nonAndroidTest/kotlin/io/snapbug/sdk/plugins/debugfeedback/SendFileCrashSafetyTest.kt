@file:OptIn(io.snapbug.sdk.dsl.SnapbugMarker::class)

package io.snapbug.sdk.plugins.debugfeedback

import io.snapbug.sdk.SnapbugFile
import io.snapbug.sdk.core.SnapbugFileSender
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.model.SnapbugFileInfo
import kotlinx.coroutines.test.runTest
import kotlin.test.Test

/**
 * The debug SDK must never crash the host app. Fire-and-forget [SnapbugDebugFeedbackPlugin.sendFile]
 * runs in the plugin's scope; if the send underneath throws (the WebRTC channel dropped mid-transfer,
 * the file is missing, the SDK isn't paired via relay — `SnapbugClient.send(file)` then refuses at
 * once), the exception must be swallowed here, not reach the host's uncaught exception handler.
 * `sendFile` is used for voice notes.
 */
class SendFileCrashSafetyTest {

    private class FakeMessageSender : SnapbugMessageSender {
        override suspend fun send(plugin: String, method: String, body: String) = Unit
        override suspend fun sendPendingMessages() = Unit
    }

    /** Mirrors the real failure: the transport is unreachable. */
    private class ThrowingFileSender : SnapbugFileSender {
        override suspend fun send(file: SnapbugFile, infos: SnapbugFileInfo): Unit =
            throw IllegalStateException("WebRTC DataChannel file header send failed")
    }

    @Test
    fun `sendFile does not propagate exceptions to the host`() = runTest {
        val plugin = SnapbugDebugFeedbackPluginImpl(
            sender = FakeMessageSender(),
            fileSender = ThrowingFileSender(),
            binarySender = RefusingBinarySender,
            coroutineScope = this,
        )

        // A non-existent path makes buildDebugFeedbackFileFromPath() return null,
        // so sendFileAwait throws synchronously inside the launched coroutine.
        plugin.sendFile(
            localFilePath = "/snapbug-test/does-not-exist.jpg",
            remotePath = "screenshot.jpg",
            taskId = "fb-crash-safety",
        )
    }
}
