package io.snapbug.reportpackage

import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlinx.io.readByteArray
import kotlin.random.Random

internal fun newTempDir(): Path {
    val dir = Path(SystemTemporaryDirectory, "report-package-test-${Random.nextLong().toULong().toString(16)}")
    SystemFileSystem.createDirectories(dir)
    return dir
}

internal fun Path.writeBytes(bytes: ByteArray) {
    SystemFileSystem.sink(this).buffered().use { it.write(bytes) }
}

internal fun Path.readBytes(): ByteArray = SystemFileSystem.source(this).buffered().use { it.readByteArray() }

internal fun Path.deleteRecursively() {
    val meta = SystemFileSystem.metadataOrNull(this) ?: return
    if (meta.isDirectory) SystemFileSystem.list(this).forEach { it.deleteRecursively() }
    SystemFileSystem.delete(this)
}

internal fun sampleManifest(reportId: String = "fb-1-abc") = ReportManifest(
    reportId = reportId,
    createdAtMs = 1_727_400_000_000,
    source = ReportSource.ANDROID_SDK,
    app = AppInfo(packageName = "app.example", versionName = "1.2", versionCode = "12"),
    screen = "Checkout",
    description = "Кнопка не нажимается",
    consentCategories = listOf("SCREENSHOT"),
)

/** A package with a screenshot, a thumbnail and a "video" of the given size. */
internal fun writeSamplePackage(dir: Path, videoBytes: Int = 300_000): WrittenPackage {
    val video = Path(dir, "input-video.mp4").apply { writeBytes(ByteArray(videoBytes) { (it % 251).toByte() }) }
    return ReportPackageWriter().write(
        manifest = sampleManifest(),
        entries = listOf(
            PackageEntry.FromBytes(PackagePaths.screenshot(0), byteArrayOf(1, 2, 3, 4)),
            PackageEntry.FromFile(PackagePaths.VIDEO, video),
            PackageEntry.FromBytes(PackagePaths.THUMBNAIL, byteArrayOf(9, 9)),
        ),
        target = Path(dir, "fb-1-abc.snapbug"),
    )
}
