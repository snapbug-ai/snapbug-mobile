package io.snapbug.sdk.debugfeedback.platform

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.reports.SHARE_DIR_NAME
import io.snapbug.sdk.debugfeedback.reports.writeForShare
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import java.io.File

/**
 * System "Share" via the SDK provider ([SnapbugShareFileProvider]). The provider serves only
 * [shareDir] (`cacheDir/snapbug_share/`), so everything shared is put there first; the directory
 * keeps only the latest copy.
 */
actual class ShareManager(private val context: Context) {

    /** Bytes to the temp file [fileName] and the system "Share" sheet. Writes on the calling thread. */
    actual fun share(fileBytes: ByteArray, fileName: String, mimeType: String, text: String?) {
        shareFile(writeShareFile(fileBytes, fileName), mimeType, text)
    }

    /**
     * Writes [bytes] to `snapbug_share/[fileName]` via [writeForShare]: previous files are deleted,
     * and a half-written file never appears under the final name. Blocking — call off the UI thread
     * for large payloads.
     */
    fun writeShareFile(bytes: ByteArray, fileName: String): File {
        val written = writeForShare(SystemFileSystem, bytes, Path(shareDir(context).absolutePath), fileName)
        return File(written.toString())
    }

    /**
     * Opens the system "Share" for [file]. The file must live in [shareDir]: the SDK provider
     * serves nothing else ([FileProvider.getUriForFile] throws `IllegalArgumentException`).
     * [text] — a caption for the file (`EXTRA_TEXT`), messengers put it under the attachment.
     */
    fun shareFile(file: File, mimeType: String, text: String? = null) {
        val uri = FileProvider.getUriForFile(context, authority(context), file)

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            if (text != null) putExtra(Intent.EXTRA_TEXT, text)
            clipData = ClipData.newUri(context.contentResolver, file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val chooser = Intent.createChooser(intent, Strings.issuesShare).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    companion object {
        /** SDK provider authority — as in the `debug-feedback` manifest: `${applicationId}.snapbug.fileprovider`. */
        fun authority(context: Context): String = "${context.packageName}.snapbug.fileprovider"

        /** The only directory the SDK provider serves (`res/xml/snapbug_share_paths.xml`). */
        fun shareDir(context: Context): File = File(context.cacheDir, SHARE_DIR_NAME)
    }
}
