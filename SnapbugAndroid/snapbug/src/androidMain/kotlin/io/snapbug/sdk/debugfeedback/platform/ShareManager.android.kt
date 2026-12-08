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
 * Системное «Поделиться» через провайдер SDK ([SnapbugShareFileProvider], authority
 * [authority]). Провайдер отдаёт только каталог [shareDir] (`cacheDir/snapbug_share/`), поэтому
 * всё, чем делятся, сначала кладётся туда; каталог держит только последнюю копию — прежние
 * удаляются при каждой новой.
 */
actual class ShareManager(private val context: Context) {

    /** Байты во временный файл [fileName] и системное окно «Поделиться». Пишет на вызывающем потоке. */
    actual fun share(fileBytes: ByteArray, fileName: String, mimeType: String, text: String?) {
        shareFile(writeShareFile(fileBytes, fileName), mimeType, text)
    }

    /**
     * [bytes] в `snapbug_share/[fileName]` через общий [writeForShare]: прежние файлы каталога
     * удаляются, недописанный файл под итоговым именем не появляется. Блокирующая запись — вне
     * UI-потока, если байтов много.
     */
    fun writeShareFile(bytes: ByteArray, fileName: String): File {
        val written = writeForShare(SystemFileSystem, bytes, Path(shareDir(context).absolutePath), fileName)
        return File(written.toString())
    }

    /**
     * Открывает системное «Поделиться» для [file]. Файл обязан лежать в [shareDir]: провайдер
     * SDK ничего другого не отдаёт ([FileProvider.getUriForFile] бросит `IllegalArgumentException`).
     * [text] — подпись к файлу (`EXTRA_TEXT`), мессенджеры кладут её под вложение.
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
        /** Authority провайдера SDK — как в манифесте `debug-feedback`: `${applicationId}.snapbug.fileprovider`. */
        fun authority(context: Context): String = "${context.packageName}.snapbug.fileprovider"

        /** Единственный каталог, который отдаёт провайдер SDK (`res/xml/snapbug_share_paths.xml`). */
        fun shareDir(context: Context): File = File(context.cacheDir, SHARE_DIR_NAME)
    }
}
