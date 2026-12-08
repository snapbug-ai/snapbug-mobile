package io.snapbug.sdk.plugins.files

import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugFile
import io.snapbug.sdk.dsl.SnapbugMarker
import io.snapbug.sdk.plugins.files.model.fromdevice.FileDataModel

internal actual fun fileDataSource(context: SnapbugContext): FileDataSource = SnapbugFilesDataSourceWasmJs()

private class SnapbugFilesDataSourceWasmJs : FileDataSource {
    @SnapbugMarker
    override fun getFolderContent(path: String, isConstantPath: Boolean, withFoldersSize: Boolean): List<FileDataModel> = emptyList()

    @SnapbugMarker
    override fun getFile(path: String, isConstantPath: Boolean): SnapbugFile? = null

    override fun deleteFile(path: String) {}
    override fun deleteFiles(path: List<String>) {}

    @SnapbugMarker
    override fun deleteFolderContent(folder: SnapbugFile) {}
}
