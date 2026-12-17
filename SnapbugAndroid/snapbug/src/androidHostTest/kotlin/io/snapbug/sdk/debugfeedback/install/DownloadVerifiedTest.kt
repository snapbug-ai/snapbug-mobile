package io.snapbug.sdk.debugfeedback.install

import io.snapbug.sdk.plugins.debugfeedback.FixApkChunk
import io.snapbug.sdk.plugins.debugfeedback.InstallApk
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.runTest
import java.io.File
import java.security.MessageDigest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith

class DownloadVerifiedTest {
    private val bytes = ByteArray(1_300_000) { (it % 241).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private val out = File.createTempFile("fix-", ".apk")

    @AfterTest fun cleanup() { out.delete() }

    /** A daemon that answers every request immediately. */
    private val daemon = object : FixApkChannel {
        override val chunks = MutableSharedFlow<FixApkChunk>(extraBufferCapacity = 64)
        override suspend fun request(runId: String, offset: Long, length: Int) {
            chunks.emit(FixApkChunk(runId, offset, bytes.copyOfRange(offset.toInt(), offset.toInt() + length), null))
        }
    }

    @Test
    fun `matching sha256 leaves the whole apk in the file`() = runTest {
        downloadVerified(daemon, "run-1", InstallApk(bytes.size.toLong(), sha.uppercase()), out)
        assertContentEquals(bytes, out.readBytes())
    }

    @Test
    fun `wrong sha256 fails`() = runTest {
        assertFailsWith<FixApkDownloadException> {
            downloadVerified(daemon, "run-1", InstallApk(bytes.size.toLong(), "00".repeat(32)), out)
        }
    }
}
