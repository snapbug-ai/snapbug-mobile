package io.snapbug.sdk.client

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@OptIn(ExperimentalSerializationApi::class)
@Serializable
internal sealed class WebRtcBinaryFrame {
    abstract val uploadId: String
    abstract val taskId: String

    @Serializable
    @ConsistentCopyVisibility
    data class FileHeader private constructor(
        @EncodeDefault
        @SerialName("_snapbug_dc_binary")
        val snapbugDcBinary: Boolean = true,
        @EncodeDefault
        val kind: String = "file",
        override val uploadId: String,
        override val taskId: String,
        val path: String,
        val mimeType: String,
        val size: Long,
        val source: String,
    ) : WebRtcBinaryFrame() {
        companion object {
            operator fun invoke(
                uploadId: String,
                taskId: String,
                path: String,
                mimeType: String,
                size: Long,
                source: String,
            ): FileHeader = FileHeader(
                snapbugDcBinary = true,
                kind = "file",
                uploadId = uploadId,
                taskId = taskId,
                path = path,
                mimeType = mimeType,
                size = size,
                source = source,
            )
        }
    }

    @Serializable
    @ConsistentCopyVisibility
    data class FileComplete private constructor(
        @EncodeDefault
        @SerialName("_snapbug_dc_binary")
        val snapbugDcBinary: Boolean = true,
        @EncodeDefault
        val kind: String = "fileComplete",
        override val uploadId: String,
        override val taskId: String,
    ) : WebRtcBinaryFrame() {
        companion object {
            operator fun invoke(
                uploadId: String,
                taskId: String,
            ): FileComplete = FileComplete(
                snapbugDcBinary = true,
                kind = "fileComplete",
                uploadId = uploadId,
                taskId = taskId,
            )
        }
    }

    /**
     * A chunk of a protocol message that doesn't fit into one DataChannel frame:
     * libwebrtc closes the channel on a message larger than ~256 KB. The receiver glues
     * [count] chunks with the same [uploadId] by [index] and handles the result as plain text.
     */
    @Serializable
    @ConsistentCopyVisibility
    data class MessageChunk private constructor(
        @EncodeDefault
        @SerialName("_snapbug_dc_binary")
        val snapbugDcBinary: Boolean = true,
        @EncodeDefault
        val kind: String = "msgChunk",
        override val uploadId: String,
        @EncodeDefault
        override val taskId: String = "",
        val index: Int,
        val count: Int,
        val data: String,
    ) : WebRtcBinaryFrame() {
        companion object {
            operator fun invoke(
                uploadId: String,
                index: Int,
                count: Int,
                data: String,
            ): MessageChunk = MessageChunk(
                snapbugDcBinary = true,
                kind = "msgChunk",
                uploadId = uploadId,
                taskId = "",
                index = index,
                count = count,
                data = data,
            )
        }
    }
}
