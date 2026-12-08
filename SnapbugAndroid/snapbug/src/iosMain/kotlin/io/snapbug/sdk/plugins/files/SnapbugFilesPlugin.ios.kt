@file:OptIn(io.snapbug.sdk.dsl.SnapbugMarker::class, kotlinx.cinterop.ExperimentalForeignApi::class)

package io.snapbug.sdk.plugins.files

import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugFile
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.plugins.files.model.fromdevice.FileDataModel
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSFileSize
import platform.Foundation.NSFileType
import platform.Foundation.NSFileTypeDirectory
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSNumber
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.Foundation.timeIntervalSince1970

internal actual fun fileDataSource(context: SnapbugContext): FileDataSource {
    return FileDataSourceIOs()
}

/**
 * Sandbox file browser for iOS. The inspector's root request uses the
 * constant path "files"; mapping it to the sandbox home (instead of just
 * Documents) lets the inspector navigate Documents, Library and tmp alike.
 */
internal class FileDataSourceIOs : FileDataSource {

    private val fileManager = NSFileManager.defaultManager

    private fun resolvePath(path: String, isConstantPath: Boolean): String {
        if (!isConstantPath) return path
        return when (path) {
            "files" -> NSHomeDirectory()
            "caches" ->
                NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true)
                    .firstOrNull() as? String ?: NSHomeDirectory()
            else -> path
        }
    }

    override fun getFile(
        path: String,
        isConstantPath: Boolean
    ): SnapbugFile? {
        return SnapbugFile(resolvePath(path, isConstantPath)).takeIf { it.exists() }
    }

    override fun getFolderContent(
        path: String,
        isConstantPath: Boolean,
        withFoldersSize: Boolean,
    ): List<FileDataModel> {
        val directoryPath = resolvePath(path, isConstantPath)
        val names = fileManager.contentsOfDirectoryAtPath(directoryPath, error = null)
        if (names == null) {
            SnapbugLogger.logError("file '$path' does not exists.", throwable = null)
            return emptyList()
        }

        return names.mapNotNull { it as? String }.map { name ->
            val childPath = "$directoryPath/$name"
            val attributes = fileManager.attributesOfItemAtPath(childPath, error = null)
            val isDirectory = attributes?.get(NSFileType) == NSFileTypeDirectory
            FileDataModel(
                name = name,
                isDirectory = isDirectory,
                path = childPath,
                size = if (isDirectory) {
                    folderSize(childPath, withFoldersSize)
                } else {
                    (attributes?.get(NSFileSize) as? NSNumber)?.longLongValue ?: 0L
                },
                lastModified = (attributes?.get(NSFileModificationDate) as? NSDate)
                    ?.timeIntervalSince1970?.times(1000)?.toLong() ?: 0L,
            )
        }
    }

    private fun folderSize(path: String, withFoldersSize: Boolean): Long {
        if (!withFoldersSize) return 0L
        val subpaths = fileManager.subpathsOfDirectoryAtPath(path, error = null) ?: return 0L
        return subpaths.mapNotNull { it as? String }.sumOf { subpath ->
            val attributes = fileManager.attributesOfItemAtPath("$path/$subpath", error = null)
            if (attributes?.get(NSFileType) == NSFileTypeDirectory) 0L
            else (attributes?.get(NSFileSize) as? NSNumber)?.longLongValue ?: 0L
        }
    }

    override fun deleteFile(path: String) {
        try {
            fileManager.removeItemAtPath(path, error = null)
        } catch (t: Throwable) {
            SnapbugLogger.logError("Failed to delete file: $path", t)
        }
    }

    override fun deleteFiles(path: List<String>) {
        path.forEach { deleteFile(it) }
    }

    override fun deleteFolderContent(folder: SnapbugFile) {
        val names = fileManager.contentsOfDirectoryAtPath(folder.path, error = null) ?: return
        names.mapNotNull { it as? String }.forEach { name ->
            deleteFile("${folder.path}/$name")
        }
    }
}
