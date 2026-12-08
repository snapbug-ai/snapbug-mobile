package io.snapbug.recorder.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class VersionInfo(
    val latest: String,
    val storeUrl: String = "",
    val changelog: String = "",
)

@Serializable
data class AppVersions(val recorder: VersionInfo? = null)

@Serializable
data class VersionsResponse(val apps: AppVersions? = null)

data class UpdateAvailable(
    val currentVersion: String,
    val latestVersion: String,
    val changelog: String,
    val storeUrl: String,
)

internal expect suspend fun httpGet(url: String): String?

object UpdateChecker {
    private const val VERSIONS_URL = "https://snapbug.ai/api/versions.json"
    private var checked = false
    private var cachedUpdate: UpdateAvailable? = null
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun checkForUpdate(currentVersion: String): UpdateAvailable? {
        if (checked) return cachedUpdate
        checked = true
        return try {
            val response = withContext(Dispatchers.Default) { httpGet(VERSIONS_URL) } ?: return null
            val versions = json.decodeFromString<VersionsResponse>(response)
            val info = versions.apps?.recorder
            cachedUpdate = if (info != null && isNewer(info.latest, currentVersion)) {
                UpdateAvailable(currentVersion, info.latest, info.changelog, info.storeUrl)
            } else {
                null
            }
            cachedUpdate
        } catch (_: Exception) {
            null
        }
    }

    private fun isNewer(latest: String, current: String): Boolean {
        val l = latest.split(".").mapNotNull { it.toIntOrNull() }
        val c = current.split(".").mapNotNull { it.toIntOrNull() }
        for (i in 0 until maxOf(l.size, c.size)) {
            val lv = l.getOrElse(i) { 0 }
            val cv = c.getOrElse(i) { 0 }
            if (lv > cv) return true
            if (lv < cv) return false
        }
        return false
    }
}
