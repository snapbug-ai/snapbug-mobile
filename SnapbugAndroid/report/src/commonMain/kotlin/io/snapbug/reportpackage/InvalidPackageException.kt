package io.snapbug.reportpackage

/** Why a package was rejected. The receiver shows it to the user and sends it back to the sender. */
enum class InvalidPackageReason {
    /** One of the [PackageLimits] is exceeded. The reader rejects a finished package; the
     *  writer fails before anything reaches the disk. */
    TOO_LARGE,
    /** Broken zip structure: truncation, unknown signature, central directory mismatch, trailing data. */
    CORRUPT_STRUCTURE,
    /** Compression, flags, extra fields, attributes: anything our writer never produces. */
    UNSUPPORTED_ENTRY,
    /** Path outside the allowlist, or a duplicate name. */
    BAD_PATH,
    /** `manifest.json` is not the first entry, or `thumb.jpg` is not the second. */
    BAD_ORDER,
    /** The manifest doesn't parse or breaks the rules. */
    BAD_MANIFEST,
    /** `formatVersion` is not one the reader knows. */
    UNSUPPORTED_VERSION,
    /** Archive entries and the manifest `files` list differ (extra or missing file, different size). */
    MANIFEST_MISMATCH,
    /** Content CRC32 or sha256 mismatch. */
    CHECKSUM_MISMATCH,
}

class InvalidPackageException(
    val reason: InvalidPackageReason,
    message: String,
) : Exception("$reason: $message")

/** Reader limits. */
data class PackageLimits(
    val maxPackageBytes: Long = 1L shl 30,
    val maxManifestBytes: Int = 1 shl 20,
    val maxThumbnailBytes: Int = 1 shl 20,
    val maxEntries: Int = 256,
)

internal fun invalid(reason: InvalidPackageReason, message: String): Nothing =
    throw InvalidPackageException(reason, message)
