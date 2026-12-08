package io.snapbug.sdk.debugfeedback.platform

/** Scale image bytes down to [maxWidth] px wide, return JPEG bytes (quality ~70). */
expect fun generateThumbnail(imageBytes: ByteArray, maxWidth: Int = 300): ByteArray?

/** Read all bytes from [path], or null if missing. */
expect fun readFileBytes(path: String): ByteArray?

/** Write [bytes] to [path], creating parent dirs as needed. */
expect fun writeFileBytes(path: String, bytes: ByteArray)

/** Delete file at [path] if it exists. */
expect fun deleteFile(path: String)

/** Check if file exists at [path]. */
expect fun fileExists(path: String): Boolean

/** Copy file from [src] to [dst]. Returns true on success. */
expect fun copyFile(src: String, dst: String): Boolean
