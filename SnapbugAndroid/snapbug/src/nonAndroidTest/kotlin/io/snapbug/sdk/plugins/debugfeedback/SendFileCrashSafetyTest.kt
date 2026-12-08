@file:OptIn(io.snapbug.sdk.dsl.SnapbugMarker::class)

package io.snapbug.sdk.plugins.debugfeedback

import io.snapbug.sdk.SnapbugFile
import io.snapbug.sdk.core.SnapbugFileSender
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.model.SnapbugFileInfo
import kotlinx.coroutines.test.runTest
import kotlin.test.Test

/**
 * SDK отладки никогда не должен ронять приложение-хост. Fire-and-forget
 * [SnapbugDebugFeedbackPlugin.sendFile] запускается в скоупе плагина; если отправка под ним
 * бросает (канал WebRTC оборвался посреди передачи, файла нет, SDK не спарен через relay —
 * `SnapbugClient.send(file)` тогда сразу отказывает), исключение должно гаситься здесь,
 * а не уходить в обработчик необработанных исключений хоста.
 *
 * Исходный случай: неспаренный SDK падал на мёртвый HTTP-фолбэк (`localhost`, порт 9024,
 * недостижим с устройства) → ConnectException → FATAL и зацикленный сервис пузыря. Фолбэка
 * больше нет, но `sendFile` остаётся для голосовых заметок, и гарантия нужна та же.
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
        // Before the fix this escapes the launch and fails runTest.
        plugin.sendFile(
            localFilePath = "/snapbug-test/does-not-exist.jpg",
            remotePath = "screenshot.jpg",
            taskId = "fb-crash-safety",
        )
    }
}
