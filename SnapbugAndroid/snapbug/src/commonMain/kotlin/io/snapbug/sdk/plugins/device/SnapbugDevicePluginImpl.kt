package io.snapbug.sdk.plugins.device

import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory
import io.snapbug.sdk.Protocol
import io.snapbug.sdk.core.SnapbugMessageSender
import io.snapbug.sdk.plugins.device.model.fromdevice.RegisterDeviceDataModel

class SnapbugDeviceConfig : SnapbugPluginConfig

interface SnapbugDevicePlugin : SnapbugPlugin {
    suspend fun registerWithSerial(serial: String)
}

object SnapbugDevice : SnapbugPluginFactory<SnapbugDeviceConfig, SnapbugDevicePlugin> {
    override val name: String = "Device"
    override val pluginId: String = Protocol.ToDevice.Device.Plugin
    override fun createConfig(context: SnapbugContext) = SnapbugDeviceConfig()
    override fun install(
        pluginConfig: SnapbugDeviceConfig,
        snapbugConfig: SnapbugConfig
    ): SnapbugDevicePlugin {
        return SnapbugDevicePluginImpl(
            sender = snapbugConfig.client as SnapbugMessageSender,
            context = snapbugConfig.context
        )
    }
}

internal expect fun restartApp(context: SnapbugContext)
internal expect fun getDeviceSerial(): String

internal class SnapbugDevicePluginImpl(
    private var sender: SnapbugMessageSender,
    private val context: SnapbugContext,
) : SnapbugPlugin, SnapbugDevicePlugin {
    override val key: String = "DEVICE"

    override suspend fun registerWithSerial(serial: String) {
        try {
            sender.send(
                plugin = Protocol.FromDevice.Device.Plugin,
                method = Protocol.FromDevice.Device.Method.RegisterDevice,
                body = RegisterDeviceDataModel(serial).toJson().toString(),
            )
        } catch (t: Throwable) {
            SnapbugLogger.logError("Device registration error", t)
        }
    }

    override suspend fun onMessageReceived(
        method: String,
        body: String,
    ) {
        when (method) {
            Protocol.ToDevice.Device.Method.GetAppIcon -> {
                val icon = getAppIconBase64(context)
                if (icon != null) {
                    sender.send(
                        plugin = Protocol.FromDevice.Device.Plugin,
                        method = Protocol.FromDevice.Device.Method.AppIcon,
                        body = icon,
                    )
                }
            }

            Protocol.ToDevice.Device.Method.RestartApp -> {
                restartApp(context)
            }
        }
    }

    override suspend fun onConnectedToServer() {
        try {
            val serial = getDeviceSerial()
            sender.send(
                plugin = Protocol.FromDevice.Device.Plugin,
                method = Protocol.FromDevice.Device.Method.RegisterDevice,
                body = RegisterDeviceDataModel(serial).toJson().toString(),
            )
        } catch (t: Throwable) {
            SnapbugLogger.logError("Device registration error", t)
        }
    }
}