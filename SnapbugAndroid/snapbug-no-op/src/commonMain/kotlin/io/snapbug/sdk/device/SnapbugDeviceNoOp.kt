package io.snapbug.sdk.device

import io.snapbug.sdk.SnapbugConfig
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.SnapbugPluginConfig
import io.snapbug.sdk.SnapbugPluginFactory
import io.snapbug.sdk.Protocol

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
        return SnapbugDeviceNoOpImpl()
    }
}

internal class SnapbugDeviceNoOpImpl : SnapbugPlugin, SnapbugDevicePlugin {
    override val key: String
        get() = Protocol.ToDevice.Device.Plugin

    override suspend fun onMessageReceived(
        method: String,
        body: String,
    ) {
        // no op
    }

    override suspend fun onConnectedToServer() {
        // no op
    }

    override suspend fun registerWithSerial(serial: String) {
        // no op
    }
}
