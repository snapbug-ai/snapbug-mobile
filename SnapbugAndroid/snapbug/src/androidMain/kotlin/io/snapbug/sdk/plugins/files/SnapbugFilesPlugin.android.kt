package io.snapbug.sdk.plugins.files

import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugFile
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.dsl.SnapbugMarker
import io.snapbug.sdk.plugins.files.model.fromdevice.FileDataModel
import java.io.File

@OptIn(SnapbugMarker::class)
internal class FileDataSourceAndroid(
    private val context: SnapbugContext,
) : FileDataSource {
    override fun getFile(
        path: String,
        isConstantPath: Boolean
    ): SnapbugFile? {
        val file = if (isConstantPath) {
            when (path) {
                "caches" -> context.context.cacheDir
                "files" -> context.context.filesDir
                else -> File(path)
            }
        } else {
            File(path)
        }
        return file.takeIf { it.exists() }?.let { SnapbugFile(it) }
    }

    override fun getFolderContent(
        path: String,
        isConstantPath: Boolean,
        withFoldersSize: Boolean,
    ): List<FileDataModel> {
        val directory = getFile(path = path, isConstantPath = isConstantPath)

        val directoryFile = directory?.file
        if (directoryFile == null || !directoryFile.exists() || !directoryFile.isDirectory) {
            SnapbugLogger.logError("file '$path' does not exists.", throwable = null)
            return emptyList()
        }

        val childrenFiles = directoryFile.listFiles() ?: return emptyList()

        return childrenFiles.map { file ->
            FileDataModel(
                name = file.name,
                isDirectory = file.isDirectory,
                path = file.absolutePath,
                size = if (file.isFile) file.length() else getFolderSize(file, withFoldersSize),
                lastModified = file.lastModified()
            )
        }
    }

    private fun getFolderSize(file: File, withFoldersSize: Boolean): Long {
        return if (withFoldersSize) {
            file.walk()
                .filter { it.isFile }
                .map { it.length() }
                .sum()
        } else 0L
    }


    override fun deleteFiles(path: List<String>) {
        path.forEach { deleteFile(it) }
    }

    override fun deleteFile(path: String) {
        try {
            File(path).delete()
        } catch (t: Throwable) {
            SnapbugLogger.logError("Failed to delete file: $path", t)
        }
    }

    override fun deleteFolderContent(folder: SnapbugFile) {
        deleteFolderContent(folder.file)
    }

    private fun deleteFolderContent(folder: File) {
        if (folder.isDirectory) {
            folder.listFiles()?.forEach { file ->
                if (file.isDirectory) {
                    deleteFolderContent(file)
                } else {
                    try {
                        file.delete()
                    } catch (t: Throwable) {
                        SnapbugLogger.logError("Failed to delete file: ${file.absolutePath}", t)
                    }
                }
            }
        }
    }
}

internal actual fun fileDataSource(context: SnapbugContext) : FileDataSource = FileDataSourceAndroid(context)