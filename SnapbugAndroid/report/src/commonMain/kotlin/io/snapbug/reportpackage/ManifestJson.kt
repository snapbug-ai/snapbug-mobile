package io.snapbug.reportpackage

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * Manifest encoding and validation. Strict: an unknown key is rejected. A new field can only
 * come with a new `formatVersion`, otherwise an older reader would silently drop it.
 */
object ManifestJson {

    private val json = Json {
        ignoreUnknownKeys = false
        encodeDefaults = true
        explicitNulls = false
    }

    private val SHA256_HEX = Regex("[0-9a-f]{64}")

    fun encode(manifest: ReportManifest): ByteArray =
        json.encodeToString(ReportManifest.serializer(), manifest).encodeToByteArray()

    fun decode(bytes: ByteArray): ReportManifest {
        val text = try {
            bytes.decodeToString(throwOnInvalidSequence = true)
        } catch (e: CharacterCodingException) {
            invalid(InvalidPackageReason.BAD_MANIFEST, "manifest is not UTF-8")
        }
        val element = try {
            json.parseToJsonElement(text)
        } catch (e: SerializationException) {
            invalid(InvalidPackageReason.BAD_MANIFEST, "manifest is not a JSON object")
        } catch (e: IllegalArgumentException) {
            invalid(InvalidPackageReason.BAD_MANIFEST, "manifest is not a JSON object")
        }
        val root = (element as? JsonObject)
            ?: invalid(InvalidPackageReason.BAD_MANIFEST, "manifest is not a JSON object")
        // Check the version before the schema: a newer manifest has a different schema, and
        // the user needs "update the desktop app", not "corrupt file".
        val versionElement = root["formatVersion"]
            ?: invalid(InvalidPackageReason.BAD_MANIFEST, "formatVersion is missing")
        val versionPrimitive = (versionElement as? JsonPrimitive)
            ?: invalid(InvalidPackageReason.BAD_MANIFEST, "formatVersion is not a number")
        val version = versionPrimitive.intOrNull
            ?: invalid(InvalidPackageReason.BAD_MANIFEST, "formatVersion is not a number")
        if (version != ReportManifest.FORMAT_VERSION) {
            invalid(InvalidPackageReason.UNSUPPORTED_VERSION, "formatVersion $version")
        }
        val manifest = try {
            json.decodeFromJsonElement(ReportManifest.serializer(), root)
        } catch (e: SerializationException) {
            invalid(InvalidPackageReason.BAD_MANIFEST, e.message ?: "schema mismatch")
        } catch (e: IllegalArgumentException) {
            invalid(InvalidPackageReason.BAD_MANIFEST, e.message ?: "schema mismatch")
        }
        validate(manifest)
        return manifest
    }

    private fun validate(m: ReportManifest) {
        fun bad(message: String): Nothing = invalid(InvalidPackageReason.BAD_MANIFEST, message)
        if (!PackagePaths.isValidReportId(m.reportId)) bad("reportId is not a safe name")
        if (m.createdAtMs < 0) bad("createdAtMs < 0")
        val seen = HashSet<String>()
        for (file in m.files) {
            if (file.path == PackagePaths.MANIFEST || !PackagePaths.isAllowed(file.path)) bad("path ${file.path}")
            if (!seen.add(file.path)) bad("duplicate path ${file.path}")
            if (file.size < 0) bad("negative size for ${file.path}")
            if (!SHA256_HEX.matches(file.sha256)) bad("sha256 of ${file.path}")
        }
        // An annotated screenshot is markup over the original, not a replacement:
        // N.annotated.jpg is meaningless without screenshots/N.jpg.
        for (file in m.files) {
            val index = PackagePaths.screenshotIndex(file.path) ?: continue
            if (file.path == PackagePaths.annotatedScreenshot(index) && PackagePaths.screenshot(index) !in seen) {
                bad("annotated screenshot ${file.path} without ${PackagePaths.screenshot(index)}")
            }
        }
        for (annotation in m.annotations) {
            val index = annotation.screenshot
            if (index !in 0 until PackagePaths.MAX_SCREENSHOTS || PackagePaths.screenshot(index) !in seen) {
                bad("annotation points at missing screenshot $index")
            }
            val clip = annotation.voiceClip ?: continue
            if (clip !in 0 until PackagePaths.MAX_VOICE_CLIPS || PackagePaths.voiceClip(clip) !in seen) {
                bad("annotation points at missing voice clip $clip")
            }
        }
    }
}
