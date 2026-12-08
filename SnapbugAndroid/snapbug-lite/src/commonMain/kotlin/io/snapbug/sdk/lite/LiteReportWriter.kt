package io.snapbug.sdk.lite

import io.snapbug.reportpackage.AppInfo
import io.snapbug.reportpackage.ManifestAnnotation
import io.snapbug.reportpackage.PackageEntry
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.reportpackage.ReportManifest
import io.snapbug.reportpackage.ReportPackageWriter
import io.snapbug.reportpackage.ReportSource
import io.snapbug.reportpackage.WrittenPackage
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

/**
 * Device/app facts that go into `context/device.json` and the manifest's [AppInfo] — the
 * only metadata `snapbug-lite` collects (no timeline, no analytics, no files/db plugins).
 */
internal data class LiteMeta(
    val source: ReportSource,
    /** `platform` in `context/device.json`: `android` / `ios`. */
    val platform: String,
    val appPackage: String,
    val versionName: String?,
    /** Build number as the platform writes it — iOS `CFBundleVersion` is often dotted. */
    val versionCode: String?,
    val screen: String?,
    val manufacturer: String,
    val model: String,
    val osVersion: String,
    val sdkInt: Int,
    val locale: String,
    val orientation: String,
)

/**
 * Turns a screenshot, an optional annotated copy, free-text annotations and a description
 * into a single `<reportId>.snapbug` package — the only package shape `snapbug-lite` writes
 * (one screenshot, no video/audio/timeline/thumbnail; those belong to the full
 * `debug-feedback` module, not the release-only lite path).
 *
 * `source` is the platform's SDK ([LiteMeta.source]) — the daemon/License-Server inbox decides
 * "this came from a release build" itself (constraints.md), lite does not flag that in the
 * manifest.
 */
/** The screenshot and its annotated copy (`null` without marks), encoded for one write attempt. */
internal class EncodedScreenshots(val screenshot: ByteArray, val annotated: ByteArray?)

internal class LiteReportWriter(private val fs: FileSystem = SystemFileSystem) {

    /** Writes `<dir>/<reportId>.snapbug` and returns the [WrittenPackage]. */
    fun write(
        dir: Path,
        reportId: String,
        createdAtMs: Long,
        description: String,
        screenshotPng: ByteArray,
        annotatedPng: ByteArray?,
        annotations: List<ManifestAnnotation>,
        meta: LiteMeta,
    ): WrittenPackage {
        val entries = buildList {
            add(PackageEntry.FromBytes(PackagePaths.screenshot(0), screenshotPng))
            if (annotatedPng != null) {
                add(PackageEntry.FromBytes(PackagePaths.annotatedScreenshot(0), annotatedPng))
            }
            add(PackageEntry.FromBytes(PackagePaths.DEVICE_CONTEXT, deviceContextJson(meta)))
        }
        val manifest = ReportManifest(
            reportId = reportId,
            createdAtMs = createdAtMs,
            source = meta.source,
            app = AppInfo(
                packageName = meta.appPackage,
                versionName = meta.versionName,
                versionCode = meta.versionCode,
            ),
            screen = meta.screen,
            description = description,
            annotations = annotations,
            // snapbug-lite's only data category — matches the other SDKs' convention of
            // consentCategories = [SCREENSHOT] whenever a screenshot is attached
            // (SnapbugReports.kt's commonMain report builder), rather than leaving it empty.
            // `ReportDataCategory.SCREENSHOT.name` from :annotation — spelled out because the iOS
            // framework must not link :annotation (Compose) just for this one name.
            consentCategories = listOf("SCREENSHOT"),
        )
        val target = Path(dir, reportId + EXTENSION)
        return ReportPackageWriter(fs = fs).write(manifest, entries, target)
    }

    /**
     * Writes the package within the License Server inbox limit ([LiteRuntime.MAX_PACKAGE_BYTES],
     * a guaranteed 413 otherwise): first with [encode]`(false)` (lossless PNG), and if that is
     * too big once more with [encode]`(true)` (the platform's JPEG). Still too big — the file is
     * deleted and `null` comes back, so the caller tells the user instead of queueing a package
     * the server would only reject.
     */
    fun writeWithinLimit(
        dir: Path,
        reportId: String,
        createdAtMs: Long,
        description: String,
        annotations: List<ManifestAnnotation>,
        meta: LiteMeta,
        log: (String) -> Unit,
        encode: (asJpeg: Boolean) -> EncodedScreenshots,
    ): WrittenPackage? {
        fun attempt(asJpeg: Boolean): WrittenPackage {
            val shots = encode(asJpeg)
            return write(dir, reportId, createdAtMs, description, shots.screenshot, shots.annotated, annotations, meta)
        }
        var pkg = attempt(asJpeg = false)
        if (pkg.digest.size > LiteRuntime.MAX_PACKAGE_BYTES) {
            log("package ${pkg.digest.size}B exceeds the ${LiteRuntime.MAX_PACKAGE_BYTES}B limit; re-encoding screenshots as JPEG")
            pkg = attempt(asJpeg = true)
        }
        if (pkg.digest.size > LiteRuntime.MAX_PACKAGE_BYTES) {
            log("package still ${pkg.digest.size}B after re-encoding; dropping report")
            runCatching { fs.delete(pkg.path, mustExist = false) }
            return null
        }
        return pkg
    }

    /**
     * `context/device.json` keys match `:snapbug`'s
     * `PlatformUtils.android.kt#buildDeviceContext` (`platform`, `manufacturer`, `model`,
     * `os_version`, `sdk`) plus three lite-only additions: `locale`, `orientation` and
     * `channel` (always `"release"` — see [LiteMeta] kdoc; this is the ONLY place `channel`
     * is recorded, the manifest's `source` is unaffected). Built by hand rather than with
     * `kotlinx.serialization.json.JsonObject`: that type is only an `implementation`
     * dependency of `report` (not `api`), so it is not on
     * `snapbug-lite`'s compile classpath, and this module has no serialization plugin of
     * its own — not worth adding for seven fixed string/int fields.
     */
    private fun deviceContextJson(meta: LiteMeta): ByteArray = buildString {
        append('{')
        jsonStringField("platform", meta.platform)
        append(',')
        jsonStringField("manufacturer", meta.manufacturer)
        append(',')
        jsonStringField("model", meta.model)
        append(',')
        jsonStringField("os_version", meta.osVersion)
        append(',')
        append("\"sdk\":").append(meta.sdkInt)
        append(',')
        jsonStringField("locale", meta.locale)
        append(',')
        jsonStringField("orientation", meta.orientation)
        append(',')
        jsonStringField("channel", "release")
        append('}')
    }.encodeToByteArray()

    private fun StringBuilder.jsonStringField(key: String, value: String) {
        append('"').append(key).append("\":\"")
        appendJsonEscaped(value)
        append('"')
    }

    private fun StringBuilder.appendJsonEscaped(value: String) {
        for (c in value) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c.code < 0x20) {
                    append("\\u").append(c.code.toString(16).padStart(4, '0'))
                } else {
                    append(c)
                }
            }
        }
    }

    private companion object {
        const val EXTENSION = ".snapbug"
    }
}
