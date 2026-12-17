package io.snapbug.sdk.plugins.files

import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugFile
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory
import io.snapbug.sdk.Protocol
import io.snapbug.sdk.core.SnapbugFileSender
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.model.SnapbugFileInfo
import io.snapbug.sdk.dsl.SnapbugMarker
import io.snapbug.sdk.plugins.files.model.fromdevice.FileDataModel
import io.snapbug.sdk.plugins.files.model.fromdevice.FilesResultDataModel
import io.snapbug.sdk.plugins.files.model.todevice.ToDeviceDeleteFileMessage
import io.snapbug.sdk.plugins.files.model.todevice.ToDeviceDeleteFilesMessage
import io.snapbug.sdk.plugins.files.model.todevice.ToDeviceDeleteFolderContentMessage
import io.snapbug.sdk.plugins.files.model.todevice.ToDeviceGetFileMessage
import io.snapbug.sdk.plugins.files.model.todevice.ToDeviceGetFilesMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.update

class SnapbugFilesConfig : SnapbugPluginConfig {
    val roots = mutableListOf<String>()
}

interface SnapbugFilesPlugin : SnapbugPlugin

object SnapbugFiles : SnapbugPluginFactory<SnapbugFilesConfig, SnapbugFilesPlugin> {
    override val name: String = "Files"
    override val pluginId: String = Protocol.ToDevice.Files.Plugin
    override fun createConfig(context: SnapbugContext) = SnapbugFilesConfig()
    override fun install(
        pluginConfig: SnapbugFilesConfig,
        snapbugConfig: SnapbugConfig
    ): SnapbugFilesPlugin {
        val client = snapbugConfig.client
        return SnapbugFilesPluginImpl(
            context = snapbugConfig.context,
            snapbugFileSender = client as SnapbugFileSender,
            sender = client as SnapbugMessageSender
        )
    }
}

internal interface FileDataSource {

    @SnapbugMarker
    fun getFile(path: String, isConstantPath: Boolean): SnapbugFile?

    fun getFolderContent(
        path: String,
        isConstantPath: Boolean,
        withFoldersSize: Boolean
    ): List<FileDataModel>

    fun deleteFile(path: String)
    fun deleteFiles(path: List<String>)

    @SnapbugMarker
    fun deleteFolderContent(folder: SnapbugFile)
}

internal expect fun fileDataSource(context: SnapbugContext): FileDataSource

internal class SnapbugFilesPluginImpl(
    private val context: SnapbugContext,
    private val snapbugFileSender: SnapbugFileSender,
    private val sender: SnapbugMessageSender,
) : SnapbugPlugin, SnapbugFilesPlugin {

    // IMPORTANT: the incoming dispatcher (Snapbug.onMessageReceived) routes by `key == message.plugin`,
    // and the wire plugin for files is "files" (Protocol.*.Files.Plugin). It used to be "FILES" here,
    // which is why listFiles NEVER found the plugin and the Files inspector stayed empty.
    override val key: String = Protocol.ToDevice.Files.Plugin
    private val fileDataSource = fileDataSource(context)
    private val withFoldersSize = MutableStateFlow(false)

    @SnapbugMarker
    override suspend fun onMessageReceived(
        method: String,
        body: String,
    ) {
        when (method) {
            Protocol.ToDevice.Files.Method.ListFiles -> {
                val listFilesMessage = ToDeviceGetFilesMessage.fromJson(message = body) ?: return

                withFoldersSize.update { listFilesMessage.withFoldersSize }

                executeGetFile(
                    path = listFilesMessage.path,
                    isConstantPath = listFilesMessage.isConstantPath,
                    requestId = listFilesMessage.requestId,
                )
            }

            Protocol.ToDevice.Files.Method.GetFile -> {
                val getFileMessage = ToDeviceGetFileMessage.fromJson(message = body) ?: return

                val file = fileDataSource.getFile(path = getFileMessage.path, isConstantPath = false)
                    ?: return
                try {
                    snapbugFileSender.send(
                        file = file,
                        infos = SnapbugFileInfo(
                            requestId = getFileMessage.requestId,
                            path = getFileMessage.path,
                        )
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    // e.g. unreadable file or the WebRTC channel dropping mid-transfer — the
                    // inspector times the request out; the plugin keeps handling messages.
                    SnapbugLogger.logError("Files: cannot send ${getFileMessage.path}", t)
                }
            }

            Protocol.ToDevice.Files.Method.DeleteFile -> {
                val deleteFilesMessage =
                    ToDeviceDeleteFileMessage.fromJson(message = body) ?: return

                fileDataSource.deleteFile(
                    path = deleteFilesMessage.filePath,
                )

                executeGetFile(
                    path = deleteFilesMessage.parentPath,
                    isConstantPath = deleteFilesMessage.isConstantParentPath,
                    requestId = deleteFilesMessage.requestId,
                )
            }

            Protocol.ToDevice.Files.Method.DeleteFiles -> {
                val deleteFilesMessage =
                    ToDeviceDeleteFilesMessage.fromJson(message = body) ?: return

                fileDataSource.deleteFiles(
                    path = deleteFilesMessage.filePaths,
                )

                executeGetFile(
                    path = deleteFilesMessage.parentPath,
                    isConstantPath = deleteFilesMessage.isConstantParentPath,
                    requestId = deleteFilesMessage.requestId,
                )
            }

            Protocol.ToDevice.Files.Method.DeleteFolderContent -> {
                val deleteFolderContentMessage =
                    ToDeviceDeleteFolderContentMessage.fromJson(message = body)
                        ?: return

                fileDataSource.getFile(
                    path = deleteFolderContentMessage.path,
                    isConstantPath = deleteFolderContentMessage.isConstantPath
                )?.let { folder ->
                    fileDataSource.deleteFolderContent(
                        folder
                    )
                }

                executeGetFile(
                    path = deleteFolderContentMessage.path,
                    isConstantPath = deleteFolderContentMessage.isConstantPath,
                    requestId = deleteFolderContentMessage.requestId,
                )
            }
        }
    }

    private suspend fun executeGetFile(
        path: String,
        isConstantPath: Boolean,
        requestId: String,
    ) {
        val files = fileDataSource.getFolderContent(
            path = path,
            isConstantPath = isConstantPath,
            withFoldersSize = withFoldersSize.value,
        )

        try {
            sender.send(
                plugin = Protocol.FromDevice.Files.Plugin,
                method = Protocol.FromDevice.Files.Method.ListFiles,
                body = FilesResultDataModel(
                    requestId = requestId,
                    files = files,
                ).toJson(),
            )
        } catch (t: Throwable) {
            SnapbugLogger.logError("File parsing error", t)
        }
    }

    override suspend fun onConnectedToServer() {
        // no op
    }
}