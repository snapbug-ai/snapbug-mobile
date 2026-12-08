package io.snapbug.sdk.plugins.debugfeedback

import io.snapbug.sdk.core.SnapbugBinarySender

/** Отправитель бинарных кадров для тестов плагина, которым пакетный канал не нужен: кадры не принимает. */
internal object RefusingBinarySender : SnapbugBinarySender {
    override suspend fun sendBinaryFrame(bytes: ByteArray): Boolean = false
    override fun transportEpoch(): Long = 0L
}
