package io.snapbug.sdk.debugfeedback.platform

/**
 * Platform-specific share manager for sharing files via OS share sheet.
 */
expect class ShareManager {
    /**
     * Share a file via the system share sheet.
     * @param fileBytes File content as bytes
     * @param fileName Suggested file name (e.g., "screenshot.jpg")
     * @param mimeType MIME type (e.g., "image/jpeg")
     * @param text Optional caption sent along with the file (messengers show it under the attachment)
     */
    fun share(fileBytes: ByteArray, fileName: String, mimeType: String, text: String? = null)
}
