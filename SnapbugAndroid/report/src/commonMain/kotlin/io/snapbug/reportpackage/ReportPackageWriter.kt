package io.snapbug.reportpackage

import kotlinx.io.buffered
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

/** An entry to put in the package. `path` is a package path from [PackagePaths]. */
sealed interface PackageEntry {
    val path: String

    class FromFile(override val path: String, val file: Path) : PackageEntry
    class FromBytes(override val path: String, val bytes: ByteArray) : PackageEntry
}

data class WrittenPackage(val path: Path, val digest: PackageDigest, val manifest: ReportManifest)

/**
 * Builds a package in one go. Files are read twice: the first pass measures size, CRC and
 * sha256 (the manifest needs them and comes first), the second copies. Writes to a temporary
 * file next to [target] and renames it, so a partial package never exists under the real name.
 *
 * [limits] are the same limits [ReportPackageReader] enforces: the writer must not produce a
 * package the reader would reject.
 */
class ReportPackageWriter(private val fs: FileSystem = SystemFileSystem, private val limits: PackageLimits = PackageLimits()) {

    private class Measured(val entry: PackageEntry, val size: Long, val crc: Long, val sha256: String)

    /** An existing [target] is replaced (`atomicMove` overwrites it); any policy about existing
     *  packages is up to the calling store. */
    fun write(manifest: ReportManifest, entries: List<PackageEntry>, target: Path): WrittenPackage {
        require(manifest.formatVersion == ReportManifest.FORMAT_VERSION) { "formatVersion ${manifest.formatVersion}" }
        require(PackagePaths.isValidReportId(manifest.reportId)) { "unsafe reportId ${manifest.reportId}" }
        val paths = entries.map { it.path }
        require(paths.toSet().size == paths.size) { "duplicate paths in $paths" }
        paths.forEach { require(it != PackagePaths.MANIFEST && PackagePaths.isAllowed(it)) { "path $it is not allowed" } }
        val totalEntries = entries.size + 1 // + manifest.json
        if (totalEntries > limits.maxEntries) {
            invalid(InvalidPackageReason.TOO_LARGE, "$totalEntries entries exceed limits.maxEntries ${limits.maxEntries}")
        }

        val ordered = entries.sortedBy { if (it.path == PackagePaths.THUMBNAIL) 0 else 1 }
        val measured = ordered.map { measure(it) }
        measured.firstOrNull { it.entry.path == PackagePaths.THUMBNAIL }?.let { thumb ->
            if (thumb.size > limits.maxThumbnailBytes) {
                invalid(InvalidPackageReason.TOO_LARGE, "thumbnail ${thumb.size} bytes exceeds limits.maxThumbnailBytes ${limits.maxThumbnailBytes}")
            }
        }
        val full = manifest.copy(files = measured.map { ManifestFile(it.entry.path, it.size, it.sha256) })
        val manifestBytes = ManifestJson.encode(full).also { ManifestJson.decode(it) }
        if (manifestBytes.size > limits.maxManifestBytes) {
            invalid(InvalidPackageReason.TOO_LARGE, "manifest ${manifestBytes.size} bytes exceeds limits.maxManifestBytes ${limits.maxManifestBytes}")
        }
        val projected = projectedSize(manifestBytes.size.toLong(), measured)
        if (projected > limits.maxPackageBytes) {
            invalid(InvalidPackageReason.TOO_LARGE, "projected package size $projected bytes exceeds limits.maxPackageBytes ${limits.maxPackageBytes}")
        }

        val parent = requireNotNull(target.parent) { "target $target has no parent directory" }
        val temp = Path(parent, target.name + ".tmp")
        try {
            val digest = fs.sink(temp).buffered().use { out ->
                val zip = StoreZipWriter(out)
                zip.addEntry(PackagePaths.MANIFEST, manifestBytes.size.toLong(), Crc32.of(manifestBytes)) {
                    it.write(manifestBytes)
                }
                for (m in measured) {
                    zip.addEntry(m.entry.path, m.size, m.crc) { output -> copy(m.entry, output::write) }
                }
                zip.finish()
            }
            fs.atomicMove(temp, target)
            return WrittenPackage(target, digest, full)
        } catch (e: Throwable) {
            // Deleting the temp file is cleanup: if it fails too, the original error must propagate.
            runCatching { fs.delete(temp, mustExist = false) }
            throw e
        }
    }

    /**
     * Size of the finished zip without writing it: local entries (manifest + [measured]), the
     * central directory and the end record. Must match exactly what [StoreZipWriter] writes.
     */
    private fun projectedSize(manifestSize: Long, measured: List<Measured>): Long {
        val manifestName = PackagePaths.MANIFEST.encodeToByteArray().size.toLong()
        var local = ZipFormat.LOCAL_HEADER_SIZE + manifestName + manifestSize
        var central = ZipFormat.CENTRAL_HEADER_SIZE + manifestName
        for (m in measured) {
            val nameBytes = m.entry.path.encodeToByteArray().size.toLong()
            local += ZipFormat.LOCAL_HEADER_SIZE + nameBytes + m.size
            central += ZipFormat.CENTRAL_HEADER_SIZE + nameBytes
        }
        return local + central + ZipFormat.EOCD_SIZE
    }

    private fun measure(entry: PackageEntry): Measured {
        val crc = Crc32()
        val sha = Sha256Hasher()
        var size = 0L
        copy(entry) { bytes, offset, length ->
            crc.update(bytes, offset, length)
            sha.update(bytes, offset, length)
            size += length
        }
        return Measured(entry, size, crc.value, sha.hexDigest())
    }

    private fun copy(entry: PackageEntry, sink: (ByteArray, Int, Int) -> Unit) {
        when (entry) {
            is PackageEntry.FromBytes -> sink(entry.bytes, 0, entry.bytes.size)
            is PackageEntry.FromFile -> fs.source(entry.file).buffered().use { src ->
                val buffer = ByteArray(COPY_BUFFER)
                while (true) {
                    val n = src.readAtMostTo(buffer, 0, buffer.size)
                    if (n == -1) break
                    sink(buffer, 0, n)
                }
            }
        }
    }
}
