package io.snapbug.sdk.plugins.debugfeedback

import io.snapbug.sdk.core.SnapbugBinarySender

/** Binary frame sender for plugin tests that don't need the package channel: refuses every frame. */
internal object RefusingBinarySender : SnapbugBinarySender {
    override suspend fun sendBinaryFrame(bytes: ByteArray): Boolean = false
    override fun transportEpoch(): Long = 0L
}
