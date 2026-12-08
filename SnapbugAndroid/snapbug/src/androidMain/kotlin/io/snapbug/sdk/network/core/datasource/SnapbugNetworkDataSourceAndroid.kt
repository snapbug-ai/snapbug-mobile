package io.snapbug.sdk.network.core.datasource

import android.content.Context
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.network.core.mapper.parseBadQualityConfig
import io.snapbug.sdk.network.core.mapper.parseMockResponses
import io.snapbug.sdk.network.core.mapper.toJsonString
import io.snapbug.sdk.network.core.mapper.writeMockResponsesToJson
import io.snapbug.sdk.network.core.plugin.SNAPBUG_NETWORK_BAD_CONFIG_JSON
import io.snapbug.sdk.network.core.plugin.SNAPBUG_NETWORK_MOCKS_JSON
import io.snapbug.sdk.network.core.model.BadQualityConfig
import io.snapbug.sdk.network.core.model.MockNetworkResponse
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

internal class SnapbugNetworkDataSourceAndroid(
    private val context: Context
) : SnapbugNetworkDataSource {
    override fun saveMocksToFile(mocks: List<MockNetworkResponse>) {
        try {
            val file = File(context.filesDir, SNAPBUG_NETWORK_MOCKS_JSON)
            val jsonString = writeMockResponsesToJson(mocks = mocks)
            FileOutputStream(file).use {
                it.write(jsonString.toByteArray())
            }
        } catch (t: Throwable) {
            SnapbugLogger.logError("issue in saveMocksToFile", t)
        }
    }

    override fun loadMocksFromFile(): List<MockNetworkResponse> {
        return try {
            val file = File(context.filesDir, SNAPBUG_NETWORK_MOCKS_JSON)
            if (!file.exists()) {
                return emptyList()
            }

            val jsonString = FileInputStream(file).use {
                it.readBytes().toString(Charsets.UTF_8)
            }
            parseMockResponses(jsonString = jsonString)
        } catch (t: Throwable) {
            SnapbugLogger.logError("issue in loadMocksFromFile", t)
            emptyList()
        }
    }

    override fun loadBadNetworkConfig(): BadQualityConfig? {
        return try {
            val file = File(context.filesDir, SNAPBUG_NETWORK_BAD_CONFIG_JSON)
            if (!file.exists()) {
                return null
            }

            val jsonString = FileInputStream(file).use {
                it.readBytes().toString(Charsets.UTF_8)
            }
            parseBadQualityConfig(jsonString = jsonString)
        } catch (t: Throwable) {
            SnapbugLogger.logError("issue in loadBadNetworkConfig", t)
            null
        }
    }

    override fun saveBadNetworkConfig(config: BadQualityConfig?) {
        try {
            val file = File(context.filesDir, SNAPBUG_NETWORK_BAD_CONFIG_JSON)
            if (config == null) {
                file.delete()
            } else {
                val jsonString = config.toJsonString()
                FileOutputStream(file).use {
                    it.write(jsonString.toByteArray())
                }
            }
        } catch (t: Throwable) {
            SnapbugLogger.logError("issue in saveBadNetworkConfig", t)
        }
    }
}