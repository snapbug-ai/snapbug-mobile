package io.snapbug.sdk.client

import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class WebRtcBinaryFrameTest {

    @Test
    fun `file header frame serializes to exact json`() {
        val json = SnapbugEncoder.json.encodeToString(
            WebRtcBinaryFrame.FileHeader(
                uploadId = "upload-123",
                taskId = "task-456",
                path = "logs/output.txt",
                mimeType = "text/plain",
                size = 42L,
                source = "debugFeedback",
            )
        )

        assertEquals(
            """{"_snapbug_dc_binary":true,"kind":"file","uploadId":"upload-123","taskId":"task-456","path":"logs/output.txt","mimeType":"text/plain","size":42,"source":"debugFeedback"}""",
            json
        )
    }

    @Test
    fun `file complete frame serializes to exact json`() {
        val json = SnapbugEncoder.json.encodeToString(
            WebRtcBinaryFrame.FileComplete(
                uploadId = "upload-123",
                taskId = "task-456",
            )
        )

        assertEquals(
            """{"_snapbug_dc_binary":true,"kind":"fileComplete","uploadId":"upload-123","taskId":"task-456"}""",
            json
        )
    }

    @Test
    fun `file header frame round trips through serializer`() {
        val json =
            """{"_snapbug_dc_binary":true,"kind":"file","uploadId":"upload-123","taskId":"task-456","path":"logs/output.txt","mimeType":"text/plain","size":42,"source":"debugFeedback"}"""

        val decoded = SnapbugEncoder.json.decodeFromString<WebRtcBinaryFrame.FileHeader>(json)

        assertEquals("upload-123", decoded.uploadId)
        assertEquals("task-456", decoded.taskId)
        assertEquals("logs/output.txt", decoded.path)
        assertEquals("text/plain", decoded.mimeType)
        assertEquals(42L, decoded.size)
        assertEquals("debugFeedback", decoded.source)
        assertEquals(
            json,
            SnapbugEncoder.json.encodeToString(decoded)
        )
    }

    @Test
    fun `file complete frame round trips through serializer`() {
        val json =
            """{"_snapbug_dc_binary":true,"kind":"fileComplete","uploadId":"upload-123","taskId":"task-456"}"""

        val decoded = SnapbugEncoder.json.decodeFromString<WebRtcBinaryFrame.FileComplete>(json)

        assertEquals("upload-123", decoded.uploadId)
        assertEquals("task-456", decoded.taskId)
        assertEquals(
            json,
            SnapbugEncoder.json.encodeToString(decoded)
        )
    }

    @Test
    fun `frame abstraction remains serializable`() {
        val frame: WebRtcBinaryFrame = WebRtcBinaryFrame.FileComplete(
            uploadId = "upload-123",
            taskId = "task-456",
        )

        assertIs<WebRtcBinaryFrame.FileComplete>(frame)
    }

    @Test
    fun `message chunk frame serializes to exact json`() {
        val json = SnapbugEncoder.json.encodeToString(
            WebRtcBinaryFrame.MessageChunk(
                uploadId = "msg-1",
                index = 0,
                count = 2,
                data = "{\"plugin\":",
            )
        )

        assertEquals(
            """{"_snapbug_dc_binary":true,"kind":"msgChunk","uploadId":"msg-1","taskId":"","index":0,"count":2,"data":"{\"plugin\":"}""",
            json
        )
    }
}
