package io.snapbug.reportpackage

import kotlinx.io.EOFException
import kotlinx.io.Sink
import kotlinx.io.Source
import kotlinx.io.buffered
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import kotlinx.io.readIntLe
import kotlinx.io.readShortLe

/**
 * Manifest and thumbnail read in one pass by [ReportPackageReader.readHead]. A plain class,
 * not a data class: a [ByteArray] in a data class gives a misleading `equals` (by reference).
 */
class PackageHead(val manifest: ReportManifest, val thumbnail: ByteArray?)

/**
 * Strict package reader. Walks the file once from start to end: local entries in a row, the
 * central directory, the end record, and then exactly end of file. Accepts only the layout that
 * [ReportPackageWriter] produces and rejects everything else. A package is untrusted input (it
 * comes from a device or as a file from anyone), so there is none of the leniency of
 * general-purpose unzippers.
 */
class ReportPackageReader(
    private val fs: FileSystem = SystemFileSystem,
    private val limits: PackageLimits = PackageLimits(),
) {

    private class LocalEntry(val name: String, val crc: Long, val size: Long, val offset: Long)

    private class Cursor(val src: Source) {
        var position = 0L

        fun u16(): Int { position += 2; return src.readShortLe().toInt() and 0xFFFF }
        fun u32(): Long { position += 4; return src.readIntLe().toLong() and 0xFFFFFFFFL }
        fun bytes(count: Int): ByteArray { position += count; return src.readByteArray(count) }
        fun skip(count: Long) { position += count; src.skip(count) }
    }

    /** Reads only the manifest. Other entries, the central directory and the end record are not checked. */
    fun readManifest(pkg: Path): ReportManifest = open(pkg) { cursor ->
        readManifestEntry(cursor)
    }

    /** Reads only the first two entries, manifest and thumbnail. The rest of the package is not checked. */
    fun readThumbnail(pkg: Path): ByteArray? = open(pkg) { cursor ->
        readThumbnailEntry(cursor, readManifestEntry(cursor))
    }

    /** Manifest and thumbnail in one pass, for report lists. The rest of the package is not checked. */
    fun readHead(pkg: Path): PackageHead = open(pkg) { cursor ->
        val manifest = readManifestEntry(cursor)
        PackageHead(manifest, readThumbnailEntry(cursor, manifest))
    }

    private fun readThumbnailEntry(cursor: Cursor, manifest: ReportManifest): ByteArray? {
        val listed = manifest.files.firstOrNull { it.path == PackagePaths.THUMBNAIL } ?: return null
        if (listed.size > limits.maxThumbnailBytes) invalid(InvalidPackageReason.TOO_LARGE, "thumbnail ${listed.size} bytes")
        if (cursor.u32() != ZipFormat.LOCAL_HEADER.toLong()) invalid(InvalidPackageReason.BAD_ORDER, "thumb.jpg must be the second entry")
        val entry = readLocalHeader(cursor)
        if (entry.name != PackagePaths.THUMBNAIL) invalid(InvalidPackageReason.BAD_ORDER, "thumb.jpg must be the second entry")
        if (entry.size != listed.size) invalid(InvalidPackageReason.MANIFEST_MISMATCH, "thumb.jpg size")
        val bytes = cursor.bytes(entry.size.toInt())
        if (Crc32.of(bytes) != entry.crc) invalid(InvalidPackageReason.CHECKSUM_MISMATCH, "thumb.jpg crc")
        if (Sha256Hasher().apply { update(bytes) }.hexDigest() != listed.sha256) {
            invalid(InvalidPackageReason.CHECKSUM_MISMATCH, "thumb.jpg sha256")
        }
        return bytes
    }

    /** Verifies structure, manifest and contents. Does not match `manifest.reportId` against
     *  the package file name or the transfer offer (`packageOffer`); the caller must check that
     *  `reportId` matches both `<reportId>.snapbug` and the offer's reportId. */
    fun verify(pkg: Path): ReportManifest = scan(pkg, sinkFor = null)

    /**
     * Verifies and extracts into [targetDir]. On rejection, partially written files remain, so
     * extract into a temporary directory and delete it on failure. [targetDir] must be a fresh,
     * empty temporary directory created by the caller: symlinks inside it are followed on write.
     * [targetName] is required: package paths (`screenshots/…`, `context/…`, `extra/…`) have no
     * safe flat default, and a silent `{ it }` would fail on any real package after some files
     * were already written. Like [verify], does not match `manifest.reportId` against the file
     * name or the transfer offer; that is the caller's job.
     */
    fun extract(pkg: Path, targetDir: Path, targetName: (String) -> String): ReportManifest {
        val used = HashSet<String>()
        return scan(pkg) { path ->
            val name = targetName(path)
            require(FLAT_NAME.matches(name) && name != "." && name != "..") { "mapped name '$name' for $path is not a flat file name" }
            // APFS and most iOS file systems are case-insensitive: 'a' and 'A' are the same file.
            require(used.add(name.lowercase())) { "two entries map to '$name'" }
            fs.sink(Path(targetDir, name)).buffered()
        }
    }

    private fun scan(pkg: Path, sinkFor: ((String) -> Sink)?): ReportManifest = open(pkg) { cursor ->
        val seen = mutableListOf<LocalEntry>()

        val manifest = readManifestEntry(cursor, seen, sinkFor)
        val expected = manifest.files.associateBy { it.path }

        var signature = cursor.u32()
        while (signature == ZipFormat.LOCAL_HEADER.toLong()) {
            if (seen.size >= limits.maxEntries) invalid(InvalidPackageReason.TOO_LARGE, "more than ${limits.maxEntries} entries")
            val entry = readLocalHeader(cursor)
            if (!PackagePaths.isAllowed(entry.name) || entry.name == PackagePaths.MANIFEST) invalid(InvalidPackageReason.BAD_PATH, entry.name)
            if (seen.any { it.name == entry.name }) invalid(InvalidPackageReason.BAD_PATH, "duplicate ${entry.name}")
            if (entry.name == PackagePaths.THUMBNAIL) {
                if (seen.size != 1) invalid(InvalidPackageReason.BAD_ORDER, "thumb.jpg must be the second entry")
                // Same limit as readThumbnail: a package that passed verify must not fail readThumbnail on size.
                if (entry.size > limits.maxThumbnailBytes) invalid(InvalidPackageReason.TOO_LARGE, "thumbnail ${entry.size} bytes")
            }
            val listed = expected[entry.name] ?: invalid(InvalidPackageReason.MANIFEST_MISMATCH, "${entry.name} is not in the manifest")
            if (listed.size != entry.size) invalid(InvalidPackageReason.MANIFEST_MISMATCH, "${entry.name} size")
            val sha = sinkFor?.invoke(entry.name).useOrNull { sink -> stream(cursor, entry, sink) }
            if (sha != listed.sha256) invalid(InvalidPackageReason.CHECKSUM_MISMATCH, "${entry.name} sha256")
            seen += entry
            signature = cursor.u32()
        }

        val missing = expected.keys - seen.map { it.name }.toSet()
        if (missing.isNotEmpty()) invalid(InvalidPackageReason.MANIFEST_MISMATCH, "missing $missing")

        readCentralDirectory(cursor, signature, seen)
        if (!cursor.src.exhausted()) invalid(InvalidPackageReason.CORRUPT_STRUCTURE, "bytes after the end of the archive")
        manifest
    }

    private fun readManifestEntry(
        cursor: Cursor,
        seen: MutableList<LocalEntry>? = null,
        sinkFor: ((String) -> Sink)? = null,
    ): ReportManifest {
        if (cursor.u32() != ZipFormat.LOCAL_HEADER.toLong()) invalid(InvalidPackageReason.CORRUPT_STRUCTURE, "not a zip")
        val entry = readLocalHeader(cursor)
        if (entry.name != PackagePaths.MANIFEST) {
            if (PackagePaths.isAllowed(entry.name)) invalid(InvalidPackageReason.BAD_ORDER, "manifest.json must be the first entry")
            invalid(InvalidPackageReason.BAD_PATH, entry.name)
        }
        if (entry.size > limits.maxManifestBytes) invalid(InvalidPackageReason.BAD_MANIFEST, "manifest ${entry.size} bytes")
        val bytes = cursor.bytes(entry.size.toInt())
        if (Crc32.of(bytes) != entry.crc) invalid(InvalidPackageReason.CHECKSUM_MISMATCH, "manifest crc")
        sinkFor?.invoke(PackagePaths.MANIFEST)?.use { it.write(bytes) }
        seen?.add(entry)
        return ManifestJson.decode(bytes)
    }

    /** Reads a local header after its signature. Anything our writer doesn't produce is rejected. */
    private fun readLocalHeader(cursor: Cursor): LocalEntry {
        val offset = cursor.position - 4
        val version = cursor.u16()
        val flags = cursor.u16()
        val method = cursor.u16()
        cursor.skip(4) // modification time and date are not checked
        val crc = cursor.u32()
        val compressed = cursor.u32()
        val size = cursor.u32()
        val nameLength = cursor.u16()
        val extraLength = cursor.u16()
        if (version != ZipFormat.VERSION || flags != 0 || method != ZipFormat.METHOD_STORE || extraLength != 0 || compressed != size) {
            invalid(InvalidPackageReason.UNSUPPORTED_ENTRY, "version=$version flags=$flags method=$method extra=$extraLength")
        }
        if (nameLength == 0 || nameLength > MAX_NAME) invalid(InvalidPackageReason.BAD_PATH, "name length $nameLength")
        val raw = cursor.bytes(nameLength)
        if (raw.any { it < 0x20 || it > 0x7E }) invalid(InvalidPackageReason.BAD_PATH, "non-ASCII name")
        return LocalEntry(raw.decodeToString(), crc, size, offset)
    }

    /** Entry data: CRC is checked against the header here; sha256 is returned for the manifest check. */
    private fun stream(cursor: Cursor, entry: LocalEntry, sink: Sink?): String {
        val crc = Crc32()
        val sha = Sha256Hasher()
        val buffer = ByteArray(COPY_BUFFER)
        var left = entry.size
        while (left > 0) {
            val n = cursor.src.readAtMostTo(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
            if (n == -1) throw EOFException("entry ${entry.name} is truncated")
            crc.update(buffer, 0, n)
            sha.update(buffer, 0, n)
            sink?.write(buffer, 0, n)
            left -= n
        }
        cursor.position += entry.size
        if (crc.value != entry.crc) invalid(InvalidPackageReason.CHECKSUM_MISMATCH, "${entry.name} crc")
        return sha.hexDigest()
    }

    /** The central directory must repeat the local headers exactly. */
    private fun readCentralDirectory(cursor: Cursor, firstSignature: Long, seen: List<LocalEntry>) {
        val start = cursor.position - 4
        var signature = firstSignature
        for (entry in seen) {
            if (signature != ZipFormat.CENTRAL_HEADER.toLong()) invalid(InvalidPackageReason.CORRUPT_STRUCTURE, "central directory is short")
            cursor.skip(2) // made by
            val version = cursor.u16()
            val flags = cursor.u16()
            val method = cursor.u16()
            cursor.skip(4)
            val crc = cursor.u32()
            val compressed = cursor.u32()
            val size = cursor.u32()
            val nameLength = cursor.u16()
            val extraLength = cursor.u16()
            val commentLength = cursor.u16()
            val disk = cursor.u16()
            val internal = cursor.u16()
            val external = cursor.u32()
            val offset = cursor.u32()
            if (version != ZipFormat.VERSION || flags != 0 || method != ZipFormat.METHOD_STORE ||
                extraLength != 0 || commentLength != 0 || disk != 0 || internal != 0 || external != 0L
            ) {
                invalid(InvalidPackageReason.UNSUPPORTED_ENTRY, "central entry attributes")
            }
            val name = cursor.bytes(nameLength).decodeToString()
            if (name != entry.name || crc != entry.crc || size != entry.size || compressed != entry.size || offset != entry.offset) {
                invalid(InvalidPackageReason.CORRUPT_STRUCTURE, "central entry for ${entry.name} disagrees with its local header")
            }
            signature = cursor.u32()
        }
        val centralSize = cursor.position - 4 - start
        if (signature != ZipFormat.END_OF_CENTRAL_DIRECTORY.toLong()) invalid(InvalidPackageReason.CORRUPT_STRUCTURE, "central directory has extra entries")
        val disk = cursor.u16()
        val centralDisk = cursor.u16()
        val onDisk = cursor.u16()
        val total = cursor.u16()
        val size = cursor.u32()
        val offset = cursor.u32()
        val comment = cursor.u16()
        if (disk != 0 || centralDisk != 0 || onDisk != seen.size || total != seen.size ||
            size != centralSize || offset != start || comment != 0
        ) {
            invalid(InvalidPackageReason.CORRUPT_STRUCTURE, "end of central directory disagrees with the archive")
        }
    }

    private fun <T> open(pkg: Path, block: (Cursor) -> T): T {
        val metadata = fs.metadataOrNull(pkg) ?: invalid(InvalidPackageReason.CORRUPT_STRUCTURE, "no file $pkg")
        if (!metadata.isRegularFile) invalid(InvalidPackageReason.CORRUPT_STRUCTURE, "not a regular file $pkg")
        if (metadata.size > limits.maxPackageBytes) invalid(InvalidPackageReason.TOO_LARGE, "${metadata.size} bytes")
        return try {
            fs.source(pkg).buffered().use { block(Cursor(it)) }
        } catch (e: EOFException) {
            invalid(InvalidPackageReason.CORRUPT_STRUCTURE, "unexpected end of file")
        }
    }

    private inline fun <T> Sink?.useOrNull(block: (Sink?) -> T): T =
        if (this == null) block(null) else use { block(it) }

    private companion object {
        const val MAX_NAME = 255
        val FLAT_NAME = Regex("""[A-Za-z0-9._-]{1,255}""")
    }
}
