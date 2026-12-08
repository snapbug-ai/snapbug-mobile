package io.snapbug.sdk.plugins.dashboard

import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory
import io.snapbug.sdk.Protocol
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.plugins.dashboard.mapper.toJson
import io.snapbug.sdk.plugins.dashboard.model.DashboardCallback
import io.snapbug.sdk.plugins.dashboard.model.DashboardConfig
import io.snapbug.sdk.plugins.dashboard.model.todevice.ToDeviceCheckBoxValueChangedMessage
import io.snapbug.sdk.plugins.dashboard.model.todevice.ToDeviceSubmittedFormMessage
import io.snapbug.sdk.plugins.dashboard.model.todevice.ToDeviceSubmittedTextFieldMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SnapbugDashboardConfig : SnapbugPluginConfig

interface SnapbugDashboardPlugin : SnapbugPlugin {
    fun registerDashboard(dashboardConfig: DashboardConfig)
}

object SnapbugDashboard : SnapbugPluginFactory<SnapbugDashboardConfig, SnapbugDashboardPlugin> {
    override val name: String = "Dashboard"
    override val pluginId: String = Protocol.ToDevice.Dashboard.Plugin
    override fun createConfig(context: SnapbugContext) = SnapbugDashboardConfig()
    override fun install(
        pluginConfig: SnapbugDashboardConfig,
        snapbugConfig: SnapbugConfig
    ): SnapbugDashboardPlugin {
        return SnapbugDashboardPluginImpl(
            sender = snapbugConfig.client as SnapbugMessageSender
        )
    }
}

internal class SnapbugDashboardPluginImpl(
    private val sender: SnapbugMessageSender,
) : SnapbugPlugin, SnapbugDashboardPlugin {
    // Must match the wire plugin name so ToDevice callbacks (onClick, onFormSubmitted, ...) route here.
    override val key: String = Protocol.ToDevice.Dashboard.Plugin

    private val DashboardDispatcher = Dispatchers.Default.limitedParallelism(1)

    private val scope = CoroutineScope(DashboardDispatcher + SupervisorJob())

    private val dashboards = mutableMapOf<String, DashboardConfig>()
    private val callbackMap = mutableMapOf<String, DashboardCallback>()

    override suspend fun onMessageReceived(
        method: String,
        body: String,
    ) {
        scope.launch {
            when (method) {
                Protocol.ToDevice.Dashboard.Method.OnClick -> {
                    val id = body
                    callbackMap[id]?.let { it as? DashboardCallback.ButtonCallback }?.action?.invoke()
                }

                Protocol.ToDevice.Dashboard.Method.OnFormSubmitted -> {
                    ToDeviceSubmittedFormMessage.fromJson(body)?.let {
                        callbackMap[it.id]?.let { it as? DashboardCallback.FormCallback }?.actions?.invoke(
                            it.values
                        )
                    }
                }

                Protocol.ToDevice.Dashboard.Method.OnTextFieldSubmitted -> {
                    ToDeviceSubmittedTextFieldMessage.fromJson(body)?.let {
                        callbackMap[it.id]?.let { it as? DashboardCallback.TextFieldCallback }?.action?.invoke(
                            it.value
                        )
                    }
                }

                Protocol.ToDevice.Dashboard.Method.OnCheckBoxValueChanged -> {
                    ToDeviceCheckBoxValueChangedMessage.fromJson(body)?.let {
                        callbackMap[it.id]?.let { it as? DashboardCallback.CheckBoxCallback }?.action?.invoke(
                            it.value
                        )
                    }
                }
            }
        }
    }

    override suspend fun onConnectedToServer() {
        // on connected, send known dashboards
        dashboards.values.takeIf { it.isNotEmpty() }?.forEach { dashboardConfig ->
            registerDashboardInternal(dashboardConfig)
        }
    }

    override fun registerDashboard(dashboardConfig: DashboardConfig) {
        registerDashboardInternal(dashboardConfig)
    }

    private fun registerDashboardInternal(dashboardConfig: DashboardConfig) {
        scope.launch {
            val dashboardJson = dashboardConfig.toJson(
                registerCallback = { callback ->
                    callbackMap[callback.id] = callback
                },
            )

            dashboards.put(dashboardConfig.id, dashboardConfig)

            try {
                sender.send(
                    plugin = Protocol.FromDevice.Dashboard.Plugin,
                    method = Protocol.FromDevice.Dashboard.Method.Update,
                    body = dashboardJson.toString()
                )
            } catch (t: Throwable) {
                SnapbugLogger.logError("dashboard error", t)
            }
        }
    }
}
