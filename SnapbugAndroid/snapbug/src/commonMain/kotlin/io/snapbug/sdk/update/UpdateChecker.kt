package io.snapbug.sdk.update

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class VersionInfo(
    val latest: String,
    val minSupported: String = "",
    val changelog: String = "",
)

@Serializable
internal data class SdkVersions(
    val android: VersionInfo? = null,
    val ios: VersionInfo? = null,
    val flutter: VersionInfo? = null,
    val reactNative: VersionInfo? = null,
)

@Serializable
internal data class AppVersions(
    val desktop: VersionInfo? = null,
    val recorder: VersionInfo? = null,
    val chrome: VersionInfo? = null,
)

@Serializable
internal data class VersionsResponse(
    val sdk: SdkVersions? = null,
    val apps: AppVersions? = null,
)

data class UpdateAvailable(
    val currentVersion: String,
    val latestVersion: String,
    val changelog: String,
)

internal object UpdateChecker {
    const val VERSIONS_URL = "https://snapbug.ai/api/versions.json"

    private var checked = false
    private var cachedUpdate: UpdateAvailable? = null
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Checks for a newer SDK version. The actual HTTP fetch is provided via
     * [fetchVersionsJson] so that the caller can use whatever HTTP client is
     * available on their platform (OkHttp on Android, Ktor on JVM/iOS, etc.).
     *
     * Returns non-null [UpdateAvailable] when a newer version exists, or
     * `null` when the SDK is up-to-date (or the check has already been
     * performed during this session).
     */
    suspend fun checkForUpdate(
        currentVersion: String,
        platform: String = "android",
        fetchVersionsJson: suspend (url: String) -> String?,
    ): UpdateAvailable? {
        if (checked) return cachedUpdate
        checked = true

        return try {
            val responseBody = fetchVersionsJson(VERSIONS_URL) ?: return null
            val versions = json.decodeFromString<VersionsResponse>(responseBody)
            val versionInfo = when (platform) {
                "android" -> versions.sdk?.android
                "ios" -> versions.sdk?.ios
                "flutter" -> versions.sdk?.flutter
                "reactNative" -> versions.sdk?.reactNative
                else -> null
            }
            cachedUpdate = if (versionInfo != null && isNewer(versionInfo.latest, currentVersion)) {
                UpdateAvailable(currentVersion, versionInfo.latest, versionInfo.changelog)
            } else {
                null
            }
            cachedUpdate
        } catch (e: Exception) {
            io.snapbug.sdk.SnapbugLogger.logError("Update check failed", e)
            null
        }
    }

    /** Resets the check flag so the next call to [checkForUpdate] will fetch again. */
    internal fun reset() {
        checked = false
        cachedUpdate = null
    }

    private fun isNewer(latest: String, current: String): Boolean {
        val latestParts = latest.split(".").mapNotNull { it.toIntOrNull() }
        val currentParts = current.split(".").mapNotNull { it.toIntOrNull() }
        for (i in 0 until maxOf(latestParts.size, currentParts.size)) {
            val l = latestParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (l > c) return true
            if (l < c) return false
        }
        return false
    }
}
