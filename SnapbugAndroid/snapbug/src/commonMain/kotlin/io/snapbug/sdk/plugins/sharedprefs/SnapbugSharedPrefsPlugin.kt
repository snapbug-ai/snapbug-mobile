package io.snapbug.sdk.plugins.sharedprefs

import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory
import io.snapbug.sdk.Protocol
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.plugins.sharedprefs.model.SnapbugSharedPreferenceModel
import io.snapbug.sdk.plugins.sharedprefs.model.fromdevice.PreferenceRowDataModel
import io.snapbug.sdk.plugins.sharedprefs.model.fromdevice.SharedPreferenceValueResultDataModel
import io.snapbug.sdk.plugins.sharedprefs.model.todevice.ToDeviceEditSharedPreferenceValueMessage
import io.snapbug.sdk.plugins.sharedprefs.model.todevice.ToDeviceGetSharedPreferenceValueMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class SnapbugPreferencesConfig : SnapbugPluginConfig

interface SnapbugPreferencesPlugin : SnapbugPlugin {
    fun register(sharedPreference: SnapbugSharedPreferenceModel)
}

object SnapbugPreferences : SnapbugPluginFactory<SnapbugPreferencesConfig, SnapbugPreferencesPlugin> {
    override val name: String = "Preferences"
    override val pluginId: String = Protocol.ToDevice.SharedPreferences.Plugin
    override fun createConfig(context: SnapbugContext) = SnapbugPreferencesConfig()
    override fun install(
        pluginConfig: SnapbugPreferencesConfig,
        snapbugConfig: SnapbugConfig
    ): SnapbugPreferencesPlugin {
        return SnapbugSharedPrefsPluginImpl(
            context = snapbugConfig.context,
            sender = snapbugConfig.client as SnapbugMessageSender
        )
    }
}

internal interface SnapbugSharedPreferenceDataSource {
    fun getSharedPreferences(): List<SnapbugSharedPreferenceModel>
    fun getSharedPreferenceValue(fileName: String, key: String): String?
    fun setSharedPreferenceValue(fileName: String, key: String, value: String)
}

internal expect fun buildSnapbugSharedPreferenceDataSource(context: SnapbugContext): SnapbugSharedPreferenceDataSource

internal class SnapbugSharedPrefsPluginImpl(
    private val context: SnapbugContext,
    private val sender: SnapbugMessageSender,
) : SnapbugPlugin, SnapbugPreferencesPlugin {
    // Must match the wire plugin name so ToDevice requests route here.
    override val key: String = Protocol.ToDevice.SharedPreferences.Plugin

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    private val dataSource = buildSnapbugSharedPreferenceDataSource(context)
    private val preferenceModels = mutableListOf<SnapbugSharedPreferenceModel>()

    override suspend fun onMessageReceived(
        method: String,
        body: String,
    ) {
        when (method) {
            Protocol.ToDevice.SharedPreferences.Method.GetSharedPreferences -> {
                sendSharedPreferences()
            }

            Protocol.ToDevice.SharedPreferences.Method.GetSharedPreferenceValue -> {
                ToDeviceGetSharedPreferenceValueMessage.fromJson(body)?.let { message ->
                    sendSharedPreferenceValues(
                        fileName = message.sharedPreferenceName,
                        requestId = message.requestId,
                    )
                }
            }

            Protocol.ToDevice.SharedPreferences.Method.SetSharedPreferenceValue -> {
                ToDeviceEditSharedPreferenceValueMessage.fromJson(body)?.let { message ->
                    val value = message.stringValue
                        ?: message.intValue?.toString()
                        ?: message.floatValue?.toString()
                        ?: message.booleanValue?.toString()
                        ?: message.longValue?.toString()
                        ?: message.setStringValue?.joinToString(",")
                        ?: return
                    dataSource.setSharedPreferenceValue(
                        fileName = message.sharedPreferenceName,
                        key = message.key,
                        value = value,
                    )
                    sendSharedPreferences()
                }
            }
        }
    }

    override suspend fun onConnectedToServer() {
        sendSharedPreferences()
    }

    override fun register(sharedPreference: SnapbugSharedPreferenceModel) {
        preferenceModels.add(sharedPreference)
        sendSharedPreferences()
    }

    private fun allPreferences(): List<SnapbugSharedPreferenceModel> {
        val fromDisk = dataSource.getSharedPreferences()
        val diskNames = fromDisk.map { it.fileName }.toSet()
        return fromDisk + preferenceModels.filter { it.fileName !in diskNames }
    }

    /**
     * The inspector's SharedPrefs screen is push-based: it renders whatever the device sends
     * and never issues requests itself, so both the file list and per-file values go out here.
     */
    private fun sendSharedPreferences() {
        scope.launch {
            try {
                val allPrefs = allPreferences()
                val fileList = buildJsonArray {
                    allPrefs.forEach { pref ->
                        add(buildJsonObject { put("name", pref.fileName) })
                    }
                }
                sender.send(
                    plugin = Protocol.FromDevice.SharedPreferences.Plugin,
                    method = Protocol.FromDevice.SharedPreferences.Method.GetSharedPreferences,
                    body = fileList.toString(),
                )
                allPrefs.forEach { pref ->
                    sendValues(fileName = pref.fileName, requestId = "", entries = pref.entries)
                }
            } catch (t: Throwable) {
                SnapbugLogger.logError("SharedPreferences send error", t)
            }
        }
    }

    private fun sendSharedPreferenceValues(fileName: String, requestId: String) {
        val entries = allPreferences().firstOrNull { it.fileName == fileName }?.entries ?: return
        scope.launch {
            try {
                sendValues(fileName = fileName, requestId = requestId, entries = entries)
            } catch (t: Throwable) {
                SnapbugLogger.logError("SharedPreferences send error", t)
            }
        }
    }

    private suspend fun sendValues(
        fileName: String,
        requestId: String,
        entries: List<SnapbugSharedPreferenceModel.Entry>,
    ) {
        val result = SharedPreferenceValueResultDataModel(
            requestId = requestId,
            sharedPreferenceName = fileName,
            rows = entries.map { entry ->
                PreferenceRowDataModel(key = entry.key, stringValue = entry.value)
            },
        )
        sender.send(
            plugin = Protocol.FromDevice.SharedPreferences.Plugin,
            method = Protocol.FromDevice.SharedPreferences.Method.GetSharedPreferenceValue,
            body = result.toJson(),
        )
    }
}
