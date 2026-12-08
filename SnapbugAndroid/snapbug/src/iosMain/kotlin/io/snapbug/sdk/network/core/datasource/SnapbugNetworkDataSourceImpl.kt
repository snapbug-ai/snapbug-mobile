package io.snapbug.sdk.network.core.datasource

import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.network.core.mapper.parseBadQualityConfig
import io.snapbug.sdk.network.core.mapper.parseMockResponses
import io.snapbug.sdk.network.core.mapper.toJsonString
import io.snapbug.sdk.network.core.mapper.writeMockResponsesToJson
import io.snapbug.sdk.network.core.model.BadQualityConfig
import io.snapbug.sdk.network.core.model.MockNetworkResponse
import io.snapbug.sdk.network.core.plugin.SNAPBUG_NETWORK_BAD_CONFIG_JSON
import io.snapbug.sdk.network.core.plugin.SNAPBUG_NETWORK_MOCKS_JSON
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDomainMask
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile

/**
 * Persists network mocks and bad-quality config to the app sandbox, so they
 * survive app restarts — the iOS counterpart of the JVM `~/.snapbug` files.
 * Reuses the shared (commonMain) JSON mappers; only the file I/O is platform-specific.
 */
@OptIn(BetaInteropApi::class, ExperimentalForeignApi::class)
internal class SnapbugNetworkDataSourceImpl : SnapbugNetworkDataSource {

    private val baseDir: String? = resolveBaseDir()

    private fun resolveBaseDir(): String? {
        val documents = NSSearchPathForDirectoriesInDomains(
            NSDocumentDirectory,
            NSUserDomainMask,
            true,
        ).firstOrNull() as? String ?: return null

        val dir = "$documents/.snapbug"
        val fileManager = NSFileManager.defaultManager
        if (!fileManager.fileExistsAtPath(dir)) {
            fileManager.createDirectoryAtPath(dir, true, null, null)
        }
        return dir
    }

    private fun pathFor(fileName: String): String? = baseDir?.let { "$it/$fileName" }

    override fun saveMocksToFile(mocks: List<MockNetworkResponse>) {
        val path = pathFor(SNAPBUG_NETWORK_MOCKS_JSON) ?: return
        try {
            (writeMockResponsesToJson(mocks) as NSString)
                .writeToFile(path, atomically = true, encoding = NSUTF8StringEncoding, error = null)
        } catch (t: Throwable) {
            SnapbugLogger.logError("issue in saveMocksToFile", t)
        }
    }

    override fun loadMocksFromFile(): List<MockNetworkResponse> {
        val path = pathFor(SNAPBUG_NETWORK_MOCKS_JSON) ?: return emptyList()
        return try {
            val json = NSString.stringWithContentsOfFile(path, NSUTF8StringEncoding, null) as? String
                ?: return emptyList()
            parseMockResponses(json)
        } catch (t: Throwable) {
            SnapbugLogger.logError("issue in loadMocksFromFile", t)
            emptyList()
        }
    }

    override fun saveBadNetworkConfig(config: BadQualityConfig?) {
        val path = pathFor(SNAPBUG_NETWORK_BAD_CONFIG_JSON) ?: return
        try {
            if (config == null) {
                NSFileManager.defaultManager.removeItemAtPath(path, null)
            } else {
                (config.toJsonString() as NSString)
                    .writeToFile(path, atomically = true, encoding = NSUTF8StringEncoding, error = null)
            }
        } catch (t: Throwable) {
            SnapbugLogger.logError("issue in saveBadNetworkConfig", t)
        }
    }

    override fun loadBadNetworkConfig(): BadQualityConfig? {
        val path = pathFor(SNAPBUG_NETWORK_BAD_CONFIG_JSON) ?: return null
        return try {
            val json = NSString.stringWithContentsOfFile(path, NSUTF8StringEncoding, null) as? String
                ?: return null
            parseBadQualityConfig(json)
        } catch (t: Throwable) {
            SnapbugLogger.logError("issue in loadBadNetworkConfig", t)
            null
        }
    }
}
