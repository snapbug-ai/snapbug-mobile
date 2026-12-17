package io.snapbug.sdk.debugfeedback.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File

private lateinit var appContext: Context

/** The context from [initFileSystem], or `null` if it hasn't been called yet. */
internal fun appContextOrNull(): Context? = if (::appContext.isInitialized) appContext else null

/** Call once from Application/Activity to initialise file-system helpers. */
fun initFileSystem(context: Context) {
    appContext = context.applicationContext
}

actual fun generateThumbnail(imageBytes: ByteArray, maxWidth: Int): ByteArray? {
    val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, boundsOpts)
    if (boundsOpts.outWidth <= maxWidth) return imageBytes

    val original = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size) ?: return null
    val scale = maxWidth.toFloat() / original.width
    val thumb = Bitmap.createScaledBitmap(
        original,
        maxWidth,
        (original.height * scale).toInt(),
        true,
    )
    val out = ByteArrayOutputStream()
    thumb.compress(Bitmap.CompressFormat.JPEG, 70, out)
    if (thumb !== original) thumb.recycle()
    original.recycle()
    return out.toByteArray()
}

actual fun readFileBytes(path: String): ByteArray? {
    val file = File(path)
    return if (file.exists()) file.readBytes() else null
}

actual fun writeFileBytes(path: String, bytes: ByteArray) {
    val file = File(path)
    file.parentFile?.mkdirs()
    file.writeBytes(bytes)
}

actual fun deleteFile(path: String) {
    File(path).delete()
}

actual fun fileExists(path: String): Boolean = File(path).exists()

actual fun copyFile(src: String, dst: String): Boolean {
    val srcFile = File(src)
    if (!srcFile.exists()) return false
    val dstFile = File(dst)
    dstFile.parentFile?.mkdirs()
    srcFile.copyTo(dstFile, overwrite = true)
    return true
}
