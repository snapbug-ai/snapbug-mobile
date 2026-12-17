package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.reportpackage.PackageEntry
import io.snapbug.reportpackage.ReportPackageReader
import io.snapbug.reportpackage.ReportPackageWriter
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlin.random.Random

/**
 * A report's project pick (`ReportManifest.projectId`) means something only to the desktop it was
 * made for ([io.snapbug.reportcore.ReportState.projectRoom]), and an older desktop rejects the
 * field outright. A package queued offline can still go out after the phone paired with another
 * desktop: then it is delivered as a copy without the project, and that desktop decides. The
 * stored package itself stays untouched (packages are immutable).
 *
 * [deliver] gets the package to send with its size and sha256. With nothing to strip it is the
 * stored package; otherwise a stripped copy in a temp directory under [tempRoot], deleted afterwards.
 */
internal suspend fun <T> deliverForPairing(
    pkg: Path,
    size: Long,
    sha256: String,
    projectRoom: String?,
    currentRoom: String?,
    fs: FileSystem,
    tempRoot: Path,
    deliver: suspend (pkg: Path, size: Long, sha256: String) -> T,
): T {
    if (projectRoom == null || projectRoom == currentRoom) return deliver(pkg, size, sha256)
    val dir = Path(tempRoot, "snapbug-unpicked-${Random.nextLong().toULong().toString(16)}")
    fs.createDirectories(dir, mustCreate = true)
    try {
        val flat = { path: String -> "e_" + path.replace('/', '_') }
        val manifest = ReportPackageReader(fs).extract(pkg, dir, flat)
        val entries = manifest.files.map { PackageEntry.FromFile(it.path, Path(dir, flat(it.path))) }
        val copy = ReportPackageWriter(fs).write(manifest.copy(projectId = null, files = emptyList()), entries, Path(dir, pkg.name))
        return deliver(copy.path, copy.digest.size, copy.digest.sha256)
    } finally {
        runCatching {
            fs.list(dir).forEach { fs.delete(it, mustExist = false) }
            fs.delete(dir, mustExist = false)
        }
    }
}
